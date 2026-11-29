# MobileHost — Technical Specification

**Version:** 1.0 (Phase 0) · **Date:** 2026-11-28

## Stack

| Layer | Choice |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose (Material 3), Navigation Compose |
| Architecture | Clean Architecture + MVVM, repository pattern |
| DI | Hilt |
| Metadata DB | Room / SQLite (MobileHost's own data only) |
| Async | Kotlin Coroutines + Flow |
| Secrets | Android Keystore (EncryptedFile / Keystore-wrapped keys) |
| Background | Foreground Service (`specialUse`, user-started only) |
| Files | App-private storage + Storage Access Framework for import/export |
| Min SDK | 29 (Android 10) — exec-model floor; compile/target SDK per current Play requirements at release |

## Data model (Room entities, PRD §8)

Project, Domain, RuntimeInstall, ManagedProcess, DatabaseRecord,
GatewayConnection, SslRecord, BackupRecord, ResourceMetric, AuditEvent,
AppSetting. Foreign keys where relationships exist, indexes on
projectId/hostname/timestamp, explicit migrations, no raw secrets in
Room columns.

## Typed states

- `HostingState`: Stopped, Starting, Running, Degraded, Error(reason)
- `RuntimeState`: NotInstalled, Installing, Installed(version),
  Incompatible(reason), Running(pid), Stopped, Crashed(exitCode)
- `GatewayState`: NotConfigured, Connecting, Connected(endpoint),
  Reconnecting(attempt), Error(reason)
- `DomainState`: PendingVerification, Verified, Failed(reason),
  TlsStatus separate field — a domain is never "active" before
  verification succeeds.

## Metrics (real sources only)

- Storage: `StatFs` on the app data volume.
- Memory: `ActivityManager.MemoryInfo` + app PSS where available.
- CPU: `/proc/stat` deltas where readable; if a metric is not
  reliably exposed by Android it is shown as "Unavailable", never 0
  and never fabricated.
- Network: `TrafficStats` (app UID) + per-request counters in the
  HTTP server once Phase 2 lands.
- Sampling is bounded (default 5 s while dashboard visible, slower in
  background) with capped metric retention (ResourceMetric table
  pruned to a rolling window).

## HTTP hosting engine (Phase 2 decision point)

Embedded Kotlin HTTP server (see RUNTIME_COMPATIBILITY.md). Must
support: virtual routing by project, configurable document root and
index files, correct MIME types, HEAD/GET, range requests for large
assets, 404/405 handling, request size limits, and a hard guarantee
that paths outside the project document root are never served
(canonical-path check per request).

## Gateway (Phase 4)

`GatewayProvider` interface: connect, disconnect, reconnect, status,
configure, registerRoute, removeRoute, verifyRoute, errors as typed
results. Automatic mode = a provider whose protocol a native Kotlin
client can implement; manual mode = user-run reverse gateway with
endpoint + auth stored in Keystore. Reconnect uses bounded
exponential backoff. Gateway health is reported separately from local
server health at all times.

## Testing

JUnit unit tests (validation, ZIP security, routing), AndroidX Test
instrumented tests (Room, service lifecycle), and the PRD acceptance
matrix AT-001…AT-020 tracked in TEST_REPORT.md per phase.
