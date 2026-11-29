# MobileHost — Test Report

**Phase 1 · 2026-11-28** (build verified 2026-11-29)
**Phase 2 · 2026-11-29** (static hosting engine) — GitHub Actions run #7, commit `1dd6022`: **SUCCESS** (4m 10s), unit tests pass; APK published as Release v0.2.0-phase2 (57.8 MB). Live serving on a real phone still pending Salman's install test.
**Phase 3 · 2026-11-29** (hosting lifecycle: supervision, health checks, network monitoring, bounded recovery) — **verification pending CI**. RestartPolicy unit tests written (delay sequence, exhaustion, reset); watchdog supervision, network callback and uptime/request stats implemented. NOT tested: the Phase 3 exit criteria about behaviour with the app minimised and the screen off on real devices — no real device is available in this environment, so those remain unverified until an on-device run.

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

## Acceptance matrix (PRD §11) — phase status

| ID | Test | Phase | Status |
|---|---|---|---|
| AT-001 | Install and launch | 1 | APK built + released (v0.1.0-phase1); device install not yet run |
| AT-002 | Create project | 1 | Implemented, awaiting device run |
| AT-003 | Import ZIP safely | 2 (UI in 1) | Import + validation implemented in Phase 1 file manager |
| AT-004 | Static hosting serves a real page | 2 | Implemented (StaticFileServer); path/MIME layer unit-tested, device run pending |
| AT-005 | Multiple projects routed independently | 2 | Implemented (one server per project port); device run pending |
| AT-006 | Private data not web-accessible | 2 | Enforced by RequestPath containment; traversal tests pass; device run pending |
| AT-007 | Background behaviour | 3 | Service lifecycle in Phase 1 |
| AT-008…AT-020 | Gateway, runtimes, backup, security… | 4–8 | Backup create+verify implemented in Phase 1 (restore in Phase 7); rest not started |
