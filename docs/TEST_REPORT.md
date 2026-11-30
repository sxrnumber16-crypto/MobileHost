# MobileHost — Test Report

**1.1.0 · 2026-11-29 — verification pending CI.** UI/UX polish
release (design-token layer, shared MH* components, all screens
refactored onto them, new ChatGPT-made app icon as legacy +
adaptive assets, API 31+ splash theme). Visual/layout changes
only — no behaviour, logic or navigation changes, and no new
tests; the existing JVM unit-test suite is the regression check
for this release, and its result will come from the 1.1.0 CI run.

**1.0.0 · 2026-11-29 — verification pending final CI.** This is the
final report for the 1.0.0 release. The only PASS results recorded
below are the ones earlier CI runs actually produced (GitHub Actions
runs #5 and #7); everything else is stated as Implemented,
Implemented–device test pending, or NOT VERIFIED with the reason.
No real device has been available at any point, so no on-device
result exists for any acceptance test.

**Phase 1 · 2026-11-28** (build verified 2026-11-29)
**Phase 2 · 2026-11-29** (static hosting engine) — GitHub Actions run #7, commit `1dd6022`: **SUCCESS** (4m 10s), unit tests pass; APK published as Release v0.2.0-phase2 (57.8 MB). Live serving on a real phone still pending Salman's install test.
**Phase 3 · 2026-11-29** (hosting lifecycle: supervision, health checks, network monitoring, bounded recovery) — **verification pending CI**. RestartPolicy unit tests written (delay sequence, exhaustion, reset); watchdog supervision, network callback and uptime/request stats implemented. NOT tested: the Phase 3 exit criteria about behaviour with the app minimised and the screen off on real devices — no real device is available in this environment, so those remain unverified until an on-device run.
**Phase 4 · 2026-11-29** (public gateway: tunnel protocol + client, reference gateway server, domain mapping) — **verification pending CI**. TunnelProtocol unit tests written (frame/message round-trips, oversized and truncated frame rejection); the reference gateway server was smoke-tested end to end on this machine with a scripted tunnel client (handshake, register_ack, health-check round-trip → VERIFIED, a real public request served through the tunnel). NOT verified: end-to-end gateway access AT-008 (gateway connection), AT-009 (external access from an independent network) and AT-011 (HTTPS) — these need a real Android device plus a real gateway server on a public VPS, neither of which is available in this environment. The app therefore cannot and does not show any route as VERIFIED until a real health check round-trips on-device.
**Phase 5 · 2026-11-29** (PHP and Node.js runtimes: .mhpack packages, installer, verification, PHP CGI serving, Node process + proxy serving) — **verification pending CI**. RuntimePackage unit tests written (manifest parse, checksum mismatch/missing/unlisted rejection, traversal entry rejection). NOT VERIFIED: AT-012 (PHP runtime) and AT-013 (Node.js runtime) — no .mhpack runtime packages exist yet and there is no real device in this environment, so no runtime binary has executed; every runtime honestly shows NOT INSTALLED until a package is installed and a real verification run exits 0.
**Phase 7 · 2026-11-29** (Advanced features: backup restore, per-project environment variables, deploy from archive URL, analytics real counts) — **verification pending CI**. Phase7LogicTest unit tests written (deploy-URL resolution + rejections, env-name validation, env JSON round-trip). AT-019 (restore): implemented — SHA-256 re-verified before extraction, restore creates a new "(restored)" project and never overwrites the original; backups contain public/ files only, so restore is files-only. Device run pending — no real device in this environment, so the restore flow has not been executed on-device.
**Phase 6 · 2026-11-29** (Database and Python: Python adapter on the Phase 5 subsystem, SQLite manager, MySQL feasibility) — **verification pending CI**. ReadOnlyQuery unit tests written (accept SELECT/WITH/PRAGMA/EXPLAIN; reject writes, multi-statement input, embedded forbidden keywords, empty input). MySQL/MariaDB feasibility concluded NOT SUPPORTED (no bionic-compatible server build; Android 10+ exec restrictions). NOT VERIFIED: AT-014 (Python runtime — same reason as AT-012/013) and AT-015 (database — the SQLite manager is implemented, but no hosted test application has connected to a database on a real device).
**Phase 8 · 2026-11-29** (Hardening and release) — **verification pending final CI**. SecurityHardeningTest written: traversal variants against RequestPath/PathSecurity (raw `../`, backslash, `%2e%2e%2f`, double-encoded `%252e%252e`, absolute `/etc/passwd`, plus inside-path acceptance, with a real secret file planted outside the document root) and log-redaction tests against AppLogger.redact (token / password / secret / api-key / authorization values and the Bearer interplay — `token` values were already redacted by the existing patterns, confirmed by these tests; no pattern change was needed). Release build type finalised for 1.0.0 (versionCode 10): minification deliberately OFF (R8 untested on this codebase) and signing = the debug signing config so the release APK is installable — documented in KNOWN_LIMITATIONS.md, not hidden. CI now also builds and uploads the release APK and AAB artifacts.

## Automated

| Test | Where | Result |
|---|---|---|
| Path traversal rejected (resolveInside) | `ValidationTest` (JVM unit) | PASS - CI run #5, 2026-11-29 |
| ZIP entry traversal / absolute paths rejected | `ValidationTest` | PASS - CI run #5, 2026-11-29 |
| Archive shape limits (count, expanded size) | `ValidationTest` | PASS - CI run #5, 2026-11-29 |
| Port / hostname / project-name validation | `ValidationTest` | PASS - CI run #5, 2026-11-29 |
| Log secret redaction | `ValidationTest` | PASS - CI run #5, 2026-11-29 |

Updated with actual results from GitHub Actions run #5 (commit 5307285,
2026-11-29): compile clean, 7/7 unit tests passed, debug APK built and
released as v0.1.0-phase1.

## Acceptance matrix (PRD §11) — final status for 1.0.0

| ID | Test | Phase | Status |
|---|---|---|---|
| AT-001 | Install and launch | 1 | Implemented–device test pending — APKs built and released since v0.1.0-phase1, but no install has ever run on a real device |
| AT-002 | Create project | 1 | Implemented–device test pending |
| AT-003 | Import ZIP safely | 2 (UI in 1) | Implemented–device test pending — ZIP validation JVM-unit-tested, PASS in CI run #5 |
| AT-004 | Static hosting serves a real page | 2 | Implemented–device test pending — path/MIME layer JVM-unit-tested (CI run #7) |
| AT-005 | Multiple projects routed independently | 2 | Implemented–device test pending — one server per project port |
| AT-006 | Private data not web-accessible | 2 | Implemented–device test pending — RequestPath containment; traversal unit tests PASS (CI runs #5/#7), extended variants covered by SecurityHardeningTest (pending final CI) |
| AT-007 | Background behaviour | 3 | Implemented–device test pending — foreground service + watchdog supervision implemented; minimised-app / screen-off behaviour NOT tested (no real device) |
| AT-008 | Gateway connection | 4 | NOT VERIFIED — tunnel client + reference server implemented and the server smoke-tested on a desktop, but no connection from a real device to a real gateway on a public VPS has run |
| AT-009 | External access from an independent network | 4 | NOT VERIFIED — same reason as AT-008 |
| AT-010 | Domain routing | 4 | NOT VERIFIED — domain → route mapping is implemented, but routing to the intended project can only be proven by the AT-008/AT-009 end-to-end test, which has not run |
| AT-011 | HTTPS | 4 | NOT VERIFIED — TLS terminates at the gateway VPS by design (in-app TLS status stays UNKNOWN); no real VPS + certificate test has run |
| AT-012 | PHP runtime | 5 | NOT VERIFIED — subsystem implemented, but no .mhpack package exists and there is no real device, so no PHP binary has executed |
| AT-013 | Node.js runtime | 5 | NOT VERIFIED — same reason as AT-012 |
| AT-014 | Python runtime | 6 | NOT VERIFIED — same reason as AT-012 |
| AT-015 | Database reachable by a hosted app | 6 | NOT VERIFIED — the SQLite manager is implemented (read-only query guard JVM-unit-tested), but no hosted test application has connected to a database on a real device. MySQL/MariaDB: NOT SUPPORTED (feasibility concluded) |
| AT-016 | Runtime crash → bounded recovery | 3/5 | Implemented–device test pending — RestartPolicy JVM-unit-tested and the watchdog is implemented; the runtime-crash path itself cannot trigger until a runtime exists (see AT-012) |
| AT-017 | Network switch | 3/4 | Implemented–device test pending — network changes are monitored/logged and gateway reconnect is bounded by RestartPolicy; never exercised on a real device |
| AT-018 | Backup integrity verifies | 1 | Implemented–device test pending — create + SHA-256 re-read verification implemented in Phase 1 |
| AT-019 | Restore | 7 | Implemented–device test pending — SHA-256 re-verified before extraction; restore creates a new "(restored)" project and never overwrites the original; backups contain public/ files only, so restore is files-only |
| AT-020 | Security — unauthorized management access blocked | 1/8 | Implemented–device test pending — there is no network management interface: the web server serves only the document root, and log redaction + path containment are JVM-unit-tested (redaction PASS in CI run #5); no on-device security test has run |
