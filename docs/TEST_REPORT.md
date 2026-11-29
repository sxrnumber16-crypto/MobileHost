# MobileHost — Test Report

**Phase 1 · 2026-11-28**

## Automated

| Test | Where | Result |
|---|---|---|
| Path traversal rejected (resolveInside) | `ValidationTest` (JVM unit) | Pending first Codespaces build |
| ZIP entry traversal / absolute paths rejected | `ValidationTest` | Pending first build |
| Archive shape limits (count, expanded size) | `ValidationTest` | Pending first build |
| Port / hostname / project-name validation | `ValidationTest` | Pending first build |
| Log secret redaction | `ValidationTest` | Pending first build |

This table is updated with actual results after the first build —
results are never pre-filled.

## Acceptance matrix (PRD §11) — phase status

| ID | Test | Phase | Status |
|---|---|---|---|
| AT-001 | Install and launch | 1 | Awaiting APK |
| AT-002 | Create project | 1 | Implemented, awaiting device run |
| AT-003 | Import ZIP safely | 2 (UI in 1) | Import + validation implemented in Phase 1 file manager |
| AT-004 | Static hosting serves a real page | 2 | Not started |
| AT-005 | Multiple projects routed independently | 2 | Not started |
| AT-006 | Private data not web-accessible | 2 | Design in SECURITY_MODEL |
| AT-007 | Background behaviour | 3 | Service lifecycle in Phase 1 |
| AT-008…AT-020 | Gateway, runtimes, backup, security… | 4–8 | Backup create+verify implemented in Phase 1 (restore in Phase 7); rest not started |
