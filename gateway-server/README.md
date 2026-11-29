# MobileHost reference gateway server

A tiny self-hosted gateway that makes sites hosted on your phone
reachable from the public internet — despite carrier CGNAT — using
nothing but the Python 3 standard library.

Your phone is always the origin. The gateway never hosts your site;
it only forwards public traffic to the phone over an outbound tunnel
the phone initiates.

## Run it on a VPS

Requirements: any Linux VPS with a public IP, Python 3.9+, and two
open ports (tunnel 7777, public 8080 — or put a TLS proxy in front,
see below).

```bash
python3 gateway.py --token 'choose-a-long-random-secret' \
    --tunnel-port 7777 \
    --public-port 8080 \
    --public-base https://gw.example.com
```

Then in the MobileHost app, open **Gateway Manager → Manual mode**
and enter:

- **Host:** your VPS address (e.g. `gw.example.com` or its IP)
- **Tunnel port:** `7777`
- **Token:** the same secret (stored in the app only as Android
  Keystore-backed ciphertext)
- **Client name:** anything recognisable, e.g. `MobileHost`

Press **Connect**. The app shows CONNECTED only after the gateway
answers its handshake; each registered route then shows its public
URL, and flips to **VERIFIED** only after the gateway's health check
for that route has round-tripped through the tunnel.

Run it under systemd or tmux so it survives your SSH session, e.g.:

```ini
# /etc/systemd/system/mobilehost-gateway.service
[Unit]
Description=MobileHost reference gateway
After=network.target

[Service]
ExecStart=/usr/bin/python3 /opt/mobilehost/gateway.py --token CHANGE_ME --public-base https://gw.example.com
Restart=on-failure
User=nobody

[Install]
WantedBy=multi-user.target
```

## Protocol summary

One TCP connection, initiated by the phone. Every message is a
frame: a 4-byte big-endian length followed by that many bytes of
UTF-8 JSON. The JSON object always has a `type` field:

| Type           | Direction       | Fields |
|----------------|-----------------|--------|
| `hello`        | app → gateway   | `token`, `client` |
| `hello_ack`    | gateway → app   | — |
| `register`     | app → gateway   | `route`, `projectId` |
| `register_ack` | gateway → app   | `route`, `publicUrl` |
| `request`      | gateway → app   | `id`, `method`, `path` (full public path, `/<route>/…`), `headers` (object), `body` (base64, `""` if empty) |
| `response`     | app → gateway   | `id`, `status`, `headers`, `body` (base64) |
| `ping`/`pong`  | either          | — |

Public requests are routed by the **first path segment**:
`https://gw.example.com/blog/hello.html` goes to the phone's `blog`
route with the path `/blog/hello.html`; the phone strips the route
segment and serves `/hello.html` from that project on
`127.0.0.1:<project port>`.

After each `register`, the gateway injects a `request` for
`/<route>/__mobilehost_health`. The app answers it itself (the
round-trip through the tunnel is the proof) and only then marks the
route verified — in its own UI and in the gateway log.

Limits: one frame ≤ 16 MB, request bodies ≤ 8 MB through the tunnel,
30 s request timeout. One app connection at a time; a new connection
replaces the old one.

## TLS workflow

TLS terminates **at the VPS**, never on the phone:

1. Point your domain's DNS **A record** at the VPS's public IP.
2. Run a TLS reverse proxy on the VPS in front of the public port.
   With [Caddy](https://caddyserver.com) (automatic Let's Encrypt
   certificates) it is two lines:

   ```
   gw.example.com {
       reverse_proxy 127.0.0.1:8080
   }
   ```

   With nginx + certbot the equivalent is a `proxy_pass
   http://127.0.0.1:8080;` server block for the domain.
3. Start the gateway with `--public-base https://gw.example.com`
   so the public URLs it reports are the HTTPS ones.
4. The phone ↔ gateway leg is a token-authenticated raw TCP tunnel;
   it carries the already-decrypted HTTP traffic from the proxy.
   Treat the token like a password: anyone with it can register
   routes on your gateway.

The app deliberately shows a domain's TLS status as UNKNOWN: the
certificate lives on your VPS proxy, and the app does not claim to
have verified what it cannot see. Check it from any browser at the
public URL.

## Domain mapping

1. In the app's **Domain Manager**, add your domain, choose the
   website it belongs to, and set its **route name** (the first URL
   path segment, e.g. `blog`). Keep the default suggestion — the
   domain's first label — unless you have a reason to differ.
2. Point the domain's DNS A record at the VPS (above), and terminate
   TLS for it on the VPS proxy, proxying to the gateway's public
   port.
3. Connect the tunnel from **Gateway Manager**. Routes are
   registered at connect time — if you add a domain later,
   disconnect and reconnect so it registers.
4. The domain shows **PENDING** until the gateway is connected and
   that route's health check has round-tripped; then it shows
   **VERIFIED**, with the public URL from the gateway.

Note the shape of this: with one gateway domain, each site lives
under its route path (`gw.example.com/blog/…`). Serving a site at
the bare root of its own domain would need the proxy to rewrite the
route prefix in — possible with Caddy `handle_path` blocks per
domain, but it is a VPS-side choice, not something the app fakes.

## Honest limitations

- The site is online **only while the tunnel is connected**: app
  force-stopped, phone off, or tunnel down = site offline. The app
  retries a dropped tunnel 3 times with backoff, then reports an
  error rather than pretending.
- The gateway sees the traffic it forwards (it terminates TLS).
  Run it on infrastructure you control.
- This reference server is deliberately small: one connected phone,
  no per-route rate limiting, no request logging beyond stderr.
  It is a working starting point, not a hardened public service.
