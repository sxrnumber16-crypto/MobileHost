# MobileHost — Changelog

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
