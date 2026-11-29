# MobileHost — Development Roadmap

**Date:** 2026-11-28 · Follows PRD §10. A phase starts only after the
previous phase's exit criteria pass. After each phase: implementation
report (built / files / deps / build result / test result / issues /
limitations / next phase).

| Phase | Deliverable | Exit criteria |
|---|---|---|
| 0 | Inspection, architecture, this docs set, repo | Docs reviewed; build route (Codespaces) confirmed |
| 1 | Kotlin/Compose foundation: navigation, Hilt, Room, theme, logging, dashboard with real device metrics, foreground-service lifecycle | Project compiles in Codespaces; APK produced; app launches |
| 2 | Static hosting MVP: embedded HTTP server, project storage, ZIP import (safe), file manager, multi-project routing | Two real sites served locally and independently; private data not exposed (AT-003…AT-006) |
| 3 | Hosting lifecycle hardening: supervisor, health checks, network monitoring, bounded recovery | Minimized/screen-off behavior verified on device; limits documented |
| 4 | Public gateway: adapter, one verified automatic path, manual gateway, domain mapping, TLS status | Real site reachable from an independent network (AT-008…AT-011) |
| 5 | PHP + Node.js runtimes (packaged/embedded per compatibility report) | Real PHP app and Node API execute on device (AT-012, AT-013) |
| 6 | SQLite management, Python runtime, MariaDB feasibility verdict | Test apps reach their databases; Python test runs (AT-014, AT-015) |
| 7 | Advanced: domains UI, analytics, security center, backup/restore, env vars | Backup verifies + restores (AT-018, AT-019) |
| 8 | Hardening + release: crash/network/thermal/storage/security testing, release APK/AAB, user guide | Critical acceptance tests pass; limitations documented |

**Build & distribution pipeline (per project owner's workflow):**
source in this GitHub repository → build in GitHub Codespaces
(devcontainer provides JDK + Android SDK) → verified APK → delivered
to the owner via MediaFire download link.
