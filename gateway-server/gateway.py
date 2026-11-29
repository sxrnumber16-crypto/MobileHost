#!/usr/bin/env python3
"""MobileHost reference gateway server.

A small, dependency-free (Python 3 standard library only) gateway
that pairs with the MobileHost Android app:

- It listens on a *tunnel port* (default 7777) for the app's single
  outbound TCP connection. The app authenticates with a shared token
  ("hello"), then registers one or more named routes.
- It listens on a *public HTTP port* (default 8080). A public request
  for /<route>/... is forwarded through the tunnel to the phone,
  which serves it from the matching local project and returns the
  response. This is what makes the site reachable despite carrier
  CGNAT: every connection is initiated by the phone.
- After each route registration the gateway injects a health-check
  request (/<route>/__mobilehost_health) through the tunnel; only
  when that round-trips with a 200 does anyone call the route
  verified.

Wire protocol: 4-byte big-endian length + UTF-8 JSON frame. See
README.md in this directory for the full summary and the TLS/domain
workflow.

Usage:
    python3 gateway.py --token <shared-secret> \
        [--tunnel-port 7777] [--public-port 8080] \
        [--public-base https://gw.example.com]
"""

import argparse
import base64
import json
import socket
import struct
import sys
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MAX_FRAME_BYTES = 16 * 1024 * 1024
HEALTH_SUFFIX = "__mobilehost_health"
REQUEST_TIMEOUT_SECONDS = 30

HOP_BY_HOP = {
    "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
    "te", "trailer", "transfer-encoding", "upgrade",
}


def log(message):
    print(f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {message}",
          file=sys.stderr, flush=True)


# ---------------------------------------------------------------- frames

def encode_frame(obj):
    payload = json.dumps(obj).encode("utf-8")
    if len(payload) > MAX_FRAME_BYTES:
        raise ValueError("frame too large")
    return struct.pack(">I", len(payload)) + payload


def read_exact(conn, count):
    chunks = []
    remaining = count
    while remaining > 0:
        chunk = conn.recv(remaining)
        if not chunk:
            return None
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def read_frame(conn):
    """Returns the decoded JSON object, or None on a clean close."""
    header = read_exact(conn, 4)
    if header is None:
        return None
    (length,) = struct.unpack(">I", header)
    if length > MAX_FRAME_BYTES:
        raise ValueError(f"frame length {length} exceeds cap")
    payload = read_exact(conn, length)
    if payload is None:
        raise ConnectionError("connection closed mid-frame")
    return json.loads(payload.decode("utf-8"))


# ---------------------------------------------------------------- tunnel

class TunnelClient:
    """One connected MobileHost app and its pending public requests."""

    def __init__(self, conn, address):
        self.conn = conn
        self.address = address
        self.routes = {}          # route name -> public URL
        self._write_lock = threading.Lock()
        self._pending = {}        # request id -> (Event, holder dict)
        self._pending_lock = threading.Lock()
        self.alive = True

    def send(self, obj):
        with self._write_lock:
            self.conn.sendall(encode_frame(obj))

    def request(self, method, path, headers, body, timeout=REQUEST_TIMEOUT_SECONDS):
        """Sends one public request through the tunnel and waits."""
        request_id = uuid.uuid4().hex
        event = threading.Event()
        holder = {}
        with self._pending_lock:
            self._pending[request_id] = (event, holder)
        try:
            self.send({
                "type": "request",
                "id": request_id,
                "method": method,
                "path": path,
                "headers": headers,
                "body": base64.b64encode(body).decode("ascii"),
            })
            if not event.wait(timeout):
                raise TimeoutError(f"phone did not answer within {timeout}s")
            if "error" in holder:
                raise ConnectionError(holder["error"])
            return holder["response"]
        finally:
            with self._pending_lock:
                self._pending.pop(request_id, None)

    def resolve(self, message):
        with self._pending_lock:
            entry = self._pending.get(message.get("id"))
        if entry is None:
            log(f"response for unknown request id {message.get('id')}; ignoring")
            return
        event, holder = entry
        holder["response"] = message
        event.set()

    def fail_all(self, reason):
        with self._pending_lock:
            entries = list(self._pending.values())
        for event, holder in entries:
            holder["error"] = reason
            event.set()


class Gateway:
    def __init__(self, token, public_base):
        self.token = token
        self.public_base = public_base.rstrip("/")
        self._client = None
        self._client_lock = threading.Lock()

    def set_client(self, client):
        with self._client_lock:
            old = self._client
            self._client = client
        if old is not None and old is not client:
            log("a new app connection replaced the previous one")
            old.fail_all("replaced by a newer connection")
            try:
                old.conn.close()
            except OSError:
                pass

    def client(self):
        with self._client_lock:
            return self._client

    def clear_client(self, client):
        with self._client_lock:
            if self._client is client:
                self._client = None


def check_route_health(gateway, client, route):
    """Injects the health-check request; verification is the round-trip."""
    try:
        response = client.request(
            "GET", f"/{route}/{HEALTH_SUFFIX}", {}, b"", timeout=15)
        if response.get("status") == 200:
            log(f"route '{route}' VERIFIED — health check round-tripped")
        else:
            log(f"route '{route}' health check answered "
                f"{response.get('status')}; not verified")
    except Exception as exc:  # timeout / disconnect — reported, not hidden
        log(f"route '{route}' health check failed: {exc}; not verified")


def client_reader(gateway, client):
    try:
        while True:
            message = read_frame(client.conn)
            if message is None:
                break
            msg_type = message.get("type")
            if msg_type == "register":
                route = message.get("route", "")
                public_url = f"{gateway.public_base}/{route}/"
                client.routes[route] = public_url
                client.send({
                    "type": "register_ack",
                    "route": route,
                    "publicUrl": public_url,
                })
                log(f"route '{route}' registered → {public_url} "
                    f"(project {message.get('projectId')})")
                threading.Thread(
                    target=check_route_health,
                    args=(gateway, client, route),
                    daemon=True,
                ).start()
            elif msg_type == "response":
                client.resolve(message)
            elif msg_type == "ping":
                client.send({"type": "pong"})
            elif msg_type == "pong":
                pass
            else:
                log(f"ignoring unexpected tunnel message: {msg_type!r}")
    except Exception as exc:
        log(f"tunnel connection from {client.address} ended: {exc}")
    finally:
        client.alive = False
        client.fail_all("tunnel connection closed")
        gateway.clear_client(client)
        try:
            client.conn.close()
        except OSError:
            pass
        log(f"app from {client.address} disconnected")


def tunnel_accept_loop(gateway, tunnel_port):
    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind(("0.0.0.0", tunnel_port))
    server.listen(5)
    log(f"tunnel listening on 0.0.0.0:{tunnel_port}")
    while True:
        conn, address = server.accept()
        try:
            conn.settimeout(15)
            hello = read_frame(conn)
            if hello is None or hello.get("type") != "hello":
                log(f"rejected connection from {address}: no hello frame")
                conn.close()
                continue
            if hello.get("token") != gateway.token:
                log(f"rejected connection from {address}: bad token")
                conn.close()
                continue
            client = TunnelClient(conn, address)
            client.send({"type": "hello_ack"})
            conn.settimeout(None)
            gateway.set_client(client)
            log(f"app '{hello.get('client', '?')}' connected from {address}")
            threading.Thread(
                target=client_reader, args=(gateway, client), daemon=True
            ).start()
        except Exception as exc:
            log(f"failed handshake from {address}: {exc}")
            try:
                conn.close()
            except OSError:
                pass


# ---------------------------------------------------------------- public

def make_public_handler(gateway):
    class PublicHandler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, fmt, *args):  # keep stderr tidy
            log(f"public {self.address_string()} {fmt % args}")

        def _handle(self):
            path = self.path  # full path incl. query and route prefix
            route = path.lstrip("/").split("/")[0].split("?")[0]
            client = gateway.client()
            if client is None or route not in client.routes:
                self._plain(502, "This site is not reachable right now.")
                return
            length = int(self.headers.get("Content-Length") or 0)
            body = self.rfile.read(length) if length > 0 else b""
            headers = {
                k: v for k, v in self.headers.items()
                if k.lower() not in HOP_BY_HOP and k.lower() != "host"
            }
            try:
                response = client.request(self.command, path, headers, body)
            except TimeoutError:
                self._plain(504, "The site did not answer in time.")
                return
            except ConnectionError as exc:
                self._plain(502, f"The site connection was lost: {exc}")
                return
            payload = base64.b64decode(response.get("body") or "")
            self.send_response(response.get("status", 502))
            for name, value in (response.get("headers") or {}).items():
                if name.lower() in HOP_BY_HOP or name.lower() == "content-length":
                    continue
                self.send_header(name, value)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(payload)

        def _plain(self, status, text):
            payload = text.encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "text/plain")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(payload)

        do_GET = _handle
        do_HEAD = _handle
        do_POST = _handle
        do_PUT = _handle
        do_PATCH = _handle
        do_DELETE = _handle
        do_OPTIONS = _handle

    return PublicHandler


def main():
    parser = argparse.ArgumentParser(description="MobileHost reference gateway")
    parser.add_argument("--token", required=True,
                        help="shared secret the app must present in its hello frame")
    parser.add_argument("--tunnel-port", type=int, default=7777,
                        help="port the app connects to (default 7777)")
    parser.add_argument("--public-port", type=int, default=8080,
                        help="public HTTP port (default 8080)")
    parser.add_argument("--public-base", default=None,
                        help="public base URL used in register_ack, e.g. "
                             "https://gw.example.com (default http://127.0.0.1:<public-port>)")
    args = parser.parse_args()

    public_base = args.public_base or f"http://127.0.0.1:{args.public_port}"
    gateway = Gateway(args.token, public_base)

    threading.Thread(
        target=tunnel_accept_loop, args=(gateway, args.tunnel_port),
        daemon=True,
    ).start()

    server = ThreadingHTTPServer(("0.0.0.0", args.public_port),
                                 make_public_handler(gateway))
    log(f"public HTTP listening on 0.0.0.0:{args.public_port} "
        f"(public base {public_base})")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        log("shutting down")


if __name__ == "__main__":
    main()
