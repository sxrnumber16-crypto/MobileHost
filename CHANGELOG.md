# MobileHost — Changelog

## 1.1.0 — 2026-11-29

UI/UX polish release — a visual pass only; no behaviour, logic or
navigation changes.

- **Design system**: one token layer for the whole app (ui-ux-pro-max
  Dark Mode OLED direction) — background #0F172A, card surface
  #1B2336, brand teal #2DD4BF, semantic status colours (green only
  for RUNNING/VERIFIED, amber for STARTING/PENDING, red for
  errors/destructive), primary text #F8FAFC, muted text #94A3B8,
  border #2B3852; a single type scale (platform sans; monospace for
  URLs, IPs, ports, logs, code and hashes) and a 4/8/12/16/20/24/32dp
  spacing scale with 16dp screen padding everywhere.
- **Shared components**: MHCard (16dp radius, 16dp padding, 1dp
  border, flat), MHSectionHeader, MHPrimaryButton /
  MHSecondaryButton / MHDangerButton (12dp radius, ≥48dp tall),
  MHStatusChip (status → colour mapping used app-wide), MHListRow
  and MHEmptyState; every screen refactored onto them — consistent
  app bars, aligned rows, equal button heights, empty states where
  lists can be empty.
- **New app icon**: artwork made with ChatGPT (phone + server +
  signal mark on deep navy), shipped as legacy launcher PNGs at all
  densities plus an adaptive icon (navy background, foreground inset
  into the safe zone).
- **Splash screen**: Android 12+ splash via a dedicated theme —
  navy background with the new icon artwork, handing over to the
  main theme with no colour flash; older Android versions launch
  straight into the same navy window background.

## 1.0.0 — 2026-11-29

First complete release: a native Android app (Kotlin, Jetpack
Compose, Clean Architecture + MVVM, Hilt, Room) that turns the
phone into a local-first web hosting server, built phase by phase
(the phase sections below are the detailed history).

- **Hosting**: a dependency-free HTTP/1.1 static server per project
  on its own port, serving only the project's document root —
  percent-decoding, canonical-path containment, no directory
  listings — inside a user-started foreground service with watchdog
  supervision, health checks, network monitoring and bounded
  auto-recovery (3 restarts, 2s/5s/15s backoff, then ERROR).
- **Projects & files**: create/rename/delete, file manager with
  code editor, traversal-validated ZIP import, deploy from an
  archive URL (GitHub `main` archive or direct HTTPS .zip),
  per-project environment variables, backups with SHA-256
  verification and files-only restore that never overwrites the
  original.
- **Public gateway**: a length-prefixed tunnel protocol and client
  (CONNECTED only after a real handshake; a route is VERIFIED only
  after a real health-check round-trip), a self-hosted reference
  gateway server for a VPS (Python 3 stdlib, TLS terminated there),
  and domain → route mapping whose status is computed live from
  the gateway client.
- **Runtimes**: a `.mhpack` package subsystem for PHP, Node.js and
  Python — installer with per-file SHA-256 verification, process
  management, and verification that records the real outcome —
  plus PHP CGI serving, Node/Python reverse-proxy serving, and an
  SQLite manager with a read-only query guard. MySQL/MariaDB
  feasibility concluded NOT SUPPORTED.
- **Honesty as a feature**: real device metrics on the dashboard,
  analytics counted from the actual access log, logs with secret
  redaction, and no simulated status anywhere — unverified things
  say so in-app.
- **Hardening & release (Phase 8)**: SecurityHardeningTest
  (traversal variants, log redaction), docs final pass, CI builds
  release APK + AAB alongside the debug APK.
- **Honest status of 1.0.0**: nothing has run on a real device
  yet. PHP/Node/Python are NOT VERIFIED (no .mhpack packages exist
  — no runtime binary has executed), gateway end-to-end (public
  access from an independent network) is NOT VERIFIED (needs a
  real device + a real VPS gateway), the release APK is signed
  with the debug key, and R8 minification is off. See
  `docs/KNOWN_LIMITATIONS.md` and `docs/TEST_REPORT.md`.

## Phase 7 — Advanced features

- Backup restore (Backup Manager): each backup gains a Restore
  action. The archive's SHA-256 is re-computed and compared with
  the recorded checksum first — a mismatch aborts with both hashes
  shown. The restore creates a NEW project named
  "<original> (restored)" (the original is never overwritten),
  extracts with the same ZIP validation as import, and falls back
  to the next free port when the original port is taken (the
  result message says so). A failed extraction deletes the
  half-created project. Honest scope: backups contain the
  project's public/ files only — no hosted database file is part
  of the archive — so restore brings back files only.
- Per-project environment variables: stored as a JSON map in
  app_settings under `project.env.<projectId>` (the
  GatewaySettings/RuntimeSettings pattern — no Room schema
  change). Edited on the project page; names validated as
  [A-Za-z_][A-Za-z0-9_]*; values are masked in the list and shown
  only while editing that row. Wiring: ServerManager merges the
  map into Node/Python app-process environments (alongside
  PORT/HOST, which keep precedence) and into the PHP CGI
  environment via PhpCgiHandler's new extraEnv.
- Deploy from archive URL (Git deployment, archive-based): on the
  project page, paste a GitHub repository URL (deploys the
  `main`-branch archive — the UI says so) or a direct HTTPS .zip
  link. HTTPS download with a 50 MB cap, then the same ZIP safety
  validation as import, extracting into the document root with a
  single shared top-level folder stripped (GitHub's
  `<repo>-<branch>/` wrapper). Deploys are logged (source host +
  file count) and the real result/error is shown.
- Analytics reality check: the Website traffic card now shows
  real per-site request counts (and an all-sites total) counted
  from the actual access-log entries in the Server Logs buffer
  (tag HTTP/<site>), labelled with the buffer's real limit — the
  most recent 500 entries of the current session. No estimated or
  simulated numbers anywhere on the screen.
- Unit tests (`Phase7LogicTest`): GitHub/direct-.zip URL
  resolution and rejections, env-name validation, env JSON
  round-trip.

## Phase 5 — PHP and Node.js

- Runtime package format `.mhpack` (`runtime/RuntimePackage`): a
  ZIP with `manifest.json` — id (php/node/python), name, version,
  abi, entry binary, verifyArgs, and a `files` map of SHA-256
  hashes covering every packaged file. Pure Kotlin/JVM, unit-tested
  (manifest parse, checksum mismatch / missing / unlisted file
  rejection, traversal entry rejection).
- Installer (`runtime/RuntimeInstaller`): ABI check against the
  device, archive-shape and per-entry path validation, staged
  extraction with per-file SHA-256 verification against the
  manifest, executable bits set, install state persisted in
  `app_settings` (the GatewaySettings pattern — no Room schema
  change).
- Process manager + verification (`runtime/RuntimeManager`):
  per-runtime process lifecycle with output appended to
  `files/logs/runtime-<id>.log`; verification runs the entry binary
  with its verifyArgs under a 10 s timeout and records the real
  outcome — VERIFIED only on a real exit 0, FAILED with the actual
  output/error (including Android's exec "Permission denied").
- Runtime Manager screen: real per-runtime status (not installed /
  installed-unverified / verified / failed), Install Package
  (.mhpack file picker), Verify with captured output, View Log,
  Remove. No fake downloads, no simulated status.
- PHP serving: `StaticFileServer` gained an optional dynamic
  handler hook (default off — static behaviour unchanged). When
  the PHP runtime is VERIFIED and a static/PHP project's files
  contain .php, .php requests run through `core/server/PhpCgiHandler`
  (one process per request, CGI environment, request body on stdin,
  CGI `Status:`/`Content-Type:` parsing). Without a verified PHP
  runtime, .php files are served as plain text, as before, and the
  project page says so.
- Node.js serving: a NODE project's app process is started by
  RuntimeManager (package.json `main` or index.js; `PORT`/`HOST`
  env) on a private offset port, and the project's own port is a
  reverse proxy (`core/server/ProxyHandler` — chunked/length/EOF
  response bodies, truthful 502s). Starting a NODE project without
  a VERIFIED runtime fails honestly: project ERROR + the reason in
  the log. The Phase 3 watchdog also notices app-process death, not
  just proxy-socket death.
- Docs: `docs/RUNTIME_INSTALLATION.md` now specifies the .mhpack
  format, the verification flow, and the Android 10+ exec
  restriction honestly (a package may install cleanly yet fail
  verification with Permission denied; APK-bundled native libraries
  are the documented future route).
- Honest status: AT-012 (PHP) and AT-013 (Node.js) are NOT VERIFIED
  — no .mhpack packages exist yet and there is no real device in
  this environment, so no runtime has executed.

## Phase 6 — Database and Python

- Python adapter: Python joins the same runtime subsystem —
  `.mhpack` packages with id `python`, the same installer,
  verification and process management. A PYTHON project starts
  `main.py` (or `app.py`) behind the same reverse proxy as Node,
  with the same honest failure when the runtime is not VERIFIED.
- SQLite manager (Database Manager → Manage): tables with real row
  counts, per-table schema via `PRAGMA table_info`, and a read-only
  query box. The guard is pure logic in `core/database/ReadOnlyQuery`
  (unit-tested): single statement, must start with SELECT / WITH /
  PRAGMA / EXPLAIN, and INSERT/UPDATE/DELETE/DROP/ALTER/CREATE/
  ATTACH/VACUUM are rejected as whole words; databases are also
  opened read-only, results are capped at 100 rows, and real SQLite
  errors are shown as-is.
- MySQL/MariaDB feasibility — concluded NOT SUPPORTED: no
  bionic-compatible server build exists for the app sandbox, and
  Android 10+ forbids executing binaries from app storage. The
  verdict is stated on the Databases screen and in
  `docs/DATABASE_GUIDE.md`; SQLite is the supported local database.
- Honest status: AT-014 (Python) is NOT VERIFIED (same reason as
  AT-012/013), and AT-015 (database) is NOT VERIFIED for a hosted
  test application — the SQLite manager is implemented, but no
  hosted app has connected to a database on a real device.

## Phase 4 — Public gateway

- Tunnel protocol (`core/gateway/TunnelProtocol`): length-prefixed
  frames (4-byte big-endian length + UTF-8 JSON) with hello /
  hello_ack / register / register_ack / request / response / ping /
  pong messages, a self-contained minimal JSON codec, an incremental
  `FrameDecoder`, and a 16 MB frame cap — pure Kotlin, JVM-unit-tested
  (round-trips, split/chunked feeding, oversized and truncated frame
  rejection).
- Gateway client (`gateway/GatewayClient`): one outbound TCP tunnel
  to a self-hosted gateway. CONNECTED only after a real `hello_ack`;
  routes registered from the domain mappings; public requests
  forwarded over real HTTP to the project's `127.0.0.1` port (a
  stopped site answers a truthful 502); bounded reconnect under the
  Phase 3 RestartPolicy (3 attempts, 2s/5s/15s), then ERROR.
  A route is VERIFIED only when the gateway's health-check request
  (`/<route>/__mobilehost_health`) has round-tripped and been
  answered — never by timer or assumption.
- Reference gateway server (`gateway-server/gateway.py`, Python 3
  stdlib only, smoke-tested end to end): token-validated tunnel
  listener + public HTTP port routed by first path segment, with
  per-route health-check injection; `gateway-server/README.md`
  covers VPS setup, the protocol, domain mapping and the TLS
  workflow (TLS terminates at the VPS via Caddy/nginx + Let's
  Encrypt).
- Gateway Manager screen: real host/port/token/client-name form,
  Connect/Disconnect, live client state, per-route public URLs and
  verified flags. The token is stored only as Android
  Keystore-backed ciphertext (`gateway/GatewaySettings` +
  `SecureTokenStore`); the rest of the gateway config and the
  domain → route-name mappings live in the existing `app_settings`
  table via a new `SettingsDao` — no Room schema change, no
  migration.
- Domain Manager: domains now map to a project **and** a route name
  (validated, unique); the displayed status is computed live from
  the gateway client — PENDING until the gateway is connected and
  the route is verified, then VERIFIED with its public URL.
  Dashboard gateway line shows the real client state too.
- Docs: `docs/GATEWAY_SETUP.md` rewritten for the real system,
  including honest limitations (the site is offline whenever the
  tunnel is down; TLS is the VPS's, so in-app TLS status stays
  UNKNOWN).

## 0.3.0-phase3 — 2026-11-29

- Phase 3: hosting lifecycle — supervision, health checks, network
  monitoring, bounded recovery.
  - `core/server/RestartPolicy`: pure, deterministic bounded-recovery
    policy — at most 3 automatic restarts per project with 2s / 5s /
    15s backoff; exhausted after the third; a manual start resets it.
  - `StaticFileServer` now reports real liveness (`isAlive()`: socket
    open AND accept thread alive), `startedAtMillis` and a running
    `requestCount`.
  - `ServerManager` runs a watchdog while any server is up (checks
    every ~15s): a dead server is restarted under the RestartPolicy
    with every event logged (death detected, restart attempt n,
    success, policy exhausted). On exhaustion the project is marked
    ERROR via HostingService, mirroring a failed manual start. Manual
    start/stop resets/removes supervision for that project; the
    watchdog stops when nothing remains.
  - `HostingService` registers a `ConnectivityManager` network
    callback while running and logs onAvailable/onLost (servers bind
    the wildcard address, so they survive network changes; only the
    LAN address can change).
  - Project page Hosting card shows live uptime and requests served
    while running, plus "Auto-restarts: n" when restarts happened.
  - Unit tests for the restart policy (delay sequence, exhaustion,
    reset on manual start).

## 0.2.0-phase2 — 2026-11-29

- Phase 2: static hosting engine.
  - Dependency-free Kotlin HTTP/1.1 static file server
    (`core/server/StaticFileServer`): GET/HEAD, MIME map, Last-Modified,
    one server per project on the project's own port.
  - Request routing (`RequestPath`) with percent-decoding and
    canonical-path containment: only the project's document root is
    web-accessible; traversal (raw or encoded) is refused, directories
    without index.html return 403 — no listings, ever (AT-004/005/006).
  - `ServerManager` supervises live servers; a project is RUNNING only
    after a real socket bind, ERROR when the start fails.
  - HostingService actions: start all static sites, start/stop a single
    site; project status in Room stays in sync with reality.
  - Project page gains a Hosting card: real status, this-device and
    same-Wi-Fi URLs, Start/Stop. Every request is written to Server
    Logs (tag HTTP/<site>) with path, status and size.
  - Unit tests for MIME lookup, percent-decoding and path resolution
    (index serving, 404, traversal, no-listing).

## 0.1.0-phase1 — 2026-11-28

- Phase 0: repository inspection, architecture and security docs,
  runtime compatibility research, known limitations.
- Phase 1 foundation:
  - Kotlin + Jetpack Compose (Material 3) app, Clean Architecture + MVVM.
  - Hilt DI, Room metadata database (10 entities, DAOs, converters).
  - Navigation with bottom bar: Dashboard, Websites, Analytics, More.
  - All 20 PRD screens present with real behaviour or honest state:
    onboarding with a real device compatibility report; dashboard with
    live device metrics and real foreground-service controls; project
    create/rename/delete; file manager with code editor and validated
    ZIP import; SQLite database creation; domain mapping (PENDING
    verification state); gateway configuration storage; security center
    with audit trail; logs with secret redaction; verified backups
    (SHA-256 recorded after re-reading the archive); settings;
    diagnostics.
  - Hosting foreground service (`specialUse`) with persistent
    notification and typed state flow.
  - GatewayProvider and RuntimeAdapter interfaces — no fake
    implementations; unverified runtimes are labelled unverified.
  - Unit tests for path/ZIP/input validation and log redaction.
  - Devcontainer for GitHub Codespaces builds + GitHub Actions workflow.
