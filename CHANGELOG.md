# MobileHost — Changelog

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
