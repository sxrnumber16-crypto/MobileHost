# MobileHost — Gateway Setup

**Status: Phase 4 implemented.** The manual gateway described here
is real and implemented end to end in code: a native tunnel client
in the app (`gateway/GatewayClient.kt`), an open wire protocol
(`core/gateway/TunnelProtocol.kt`), and a dependency-free reference
gateway server you run yourself (`gateway-server/gateway.py`).

**Not yet verified:** a live run with a real phone and a real VPS
(AT-008/009/011). Nothing in the app claims otherwise — see
"Honesty rules" below for exactly how verification is earned.

## Concepts

- Your phone is the origin. The gateway only forwards public traffic
  to it over an outbound connection the phone initiates (this is what
  makes hosting possible behind carrier CGNAT).
- TLS terminates at the gateway VPS (Caddy or nginx + Let's Encrypt).
  The phone ↔ gateway leg is a token-authenticated TCP tunnel
  carrying the decrypted HTTP traffic. The app always reports this
  model honestly: a domain's TLS status stays UNKNOWN in the app,
  because the certificate lives on the VPS and the app cannot verify
  what it cannot see.

## The tunnel protocol

One TCP connection, initiated by the phone. Every message is a
frame: a 4-byte big-endian length followed by that many bytes of
UTF-8 JSON. The JSON object always carries a `type` field:

| Type           | Direction       | Fields |
|----------------|-----------------|--------|
| `hello`        | app → gateway   | `token`, `client` |
| `hello_ack`    | gateway → app   | — |
| `register`     | app → gateway   | `route`, `projectId` |
| `register_ack` | gateway → app   | `route`, `publicUrl` |
| `request`      | gateway → app   | `id`, `method`, `path` (full public path, `/<route>/…`), `headers`, `body` (base64) |
| `response`     | app → gateway   | `id`, `status`, `headers`, `body` (base64) |
| `ping`/`pong`  | either          | — |

Public requests are routed by the first path segment:
`https://gw.example.com/blog/hello.html` reaches the phone's `blog`
route; the phone strips the route segment and serves `/hello.html`
from that project on `127.0.0.1:<project port>`. If the site is not
running locally, the visitor gets a truthful 502.

Limits: one frame ≤ 16 MB, request bodies ≤ 8 MB through the tunnel,
30 s request timeout at the gateway.

## Manual mode (the supported Phase 4 route)

You run the reference gateway on a VPS you control:

1. Start it: `python3 gateway.py --token <long-random-secret>
   --public-base https://gw.example.com` (full instructions,
   including a systemd unit, in `gateway-server/README.md`).
2. In **Gateway Manager**, enter the VPS host, tunnel port (default
   7777), the same token, and a client name, then press **Connect**.
   Host/port/name are saved in the app settings; the token is stored
   only as Android Keystore-backed ciphertext — never in plain text.
3. The app shows CONNECTED only after the gateway's `hello_ack`
   really arrives. If the tunnel drops, it retries 3 times with
   2s/5s/15s backoff and then reports an error.
4. Routes come from **Domain Manager**: each domain you add maps to
   a project and a route name, and routes are registered when you
   connect — reconnect after adding a domain.

## Domain mapping and verification

1. Add the domain in **Domain Manager**, choose its website, and set
   its route name (default suggestion: the domain's first label).
2. Point the domain's DNS **A record** at the VPS, and terminate TLS
   for it on the VPS proxy, proxying to the gateway's public port.
   With Caddy (automatic Let's Encrypt):

   ```
   gw.example.com {
       reverse_proxy 127.0.0.1:8080
   }
   ```

3. Connect the tunnel. After each route registers, the gateway
   injects a health-check request for `/<route>/__mobilehost_health`
   through the tunnel. The app answers it itself — the round-trip is
   the proof — and only then do the Gateway screen, the Domain
   Manager and the gateway log call the route **VERIFIED**, with the
   public URL the gateway reported.

Note the shape: with one gateway domain, each site lives under its
route path (`gw.example.com/blog/…`). Serving a site at the bare
root of its own domain needs a per-domain rewrite on the VPS proxy
(e.g. Caddy `handle_path`) — a VPS-side choice, not something the
app fakes.

## Automatic mode

Guided tunnel providers are not bundled. Official tunnel binaries
target glibc Linux and cannot simply be dropped into Android, so
MobileHost integrates the open protocol above with a native client
instead of pretending a provider works.

## Honest limitations

- CGNAT is bypassed **only while the tunnel is connected**. If the
  phone sleeps through its connection, is force-stopped, powered
  off, or loses its network, the site is offline — the app shows
  that state rather than a cached "online".
- The gateway sees the traffic it forwards (it terminates TLS).
  Run it on infrastructure you control, and treat the token like a
  password.
- The reference server is deliberately small: one connected phone,
  no per-route rate limiting. It is a working starting point, not a
  hardened public service.

## Honesty rules

- A saved configuration is not a connection.
- A domain is never "active" until routing verification passes —
  in this implementation, until its health check has round-tripped.
- Gateway health is reported separately from local server health.
