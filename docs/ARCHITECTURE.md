# MobileHost — Architecture

**Version:** 1.0 (Phase 0) · **Date:** 2026-11-28 · **Status:** Baseline

## 1. Governing rule

The Android device is the origin host. Website files, application
processes and primary data live on the device. External infrastructure
(gateways) may only route public traffic, terminate TLS, or provide
DNS/tunnelling. Hosting execution or primary storage must never be
silently moved to a cloud server.

## 2. Module structure

```
app/            Android application module: UI (Compose), navigation, DI wiring
core/           (planned Gradle modules, introduced as they earn their place)
  common/       Result types, dispatchers, validation, ZIP security
  database/     Room metadata database (MobileHost's own data only)
  security/     Keystore-backed secret storage, log redaction, audit
  logging/      Structured in-app log buffer
feature/        One package per screen area (dashboard, projects, files,
                runtimes, databases, gateway, domains, security,
                analytics, backups, settings, diagnostics)
hosting/        Hosting engine: HTTP server, routing, supervisor,
                foreground service, health + resource monitoring
runtime/        Runtime adapters: static, php, node, python, database —
                each behind a typed adapter interface
gateway/        GatewayProvider interface + provider implementations
                (automatic tunnel, manual self-hosted reverse gateway)
backup/         Backup creation, verification, restore
docs/           This documentation set
```

Phase 1 ships as a single `app` module with these boundaries as
packages. Gradle multi-module split happens when a boundary needs
enforcement (Phase 2/3), not before — premature modules slow iteration
without adding correctness.

## 3. Layering (Clean Architecture + MVVM)

- **UI layer:** Compose screens observe `StateFlow` from ViewModels.
  Screens never touch processes, files, or sockets directly.
- **Domain layer:** Use-cases / repository interfaces with typed states
  (`HostingState`, `RuntimeState`, `GatewayState`).
- **Data layer:** Room (metadata), app-private file storage (projects),
  Android Keystore (secrets), DataStore (settings).

## 4. Hosting lifecycle

`HostingService` (foreground service, `specialUse` type) owns the
hosting supervisor. The supervisor owns the HTTP server instance and
managed runtime processes. UI start/stop actions send intents to the
service; the service publishes state via a shared `StateFlow`. Force-stop,
device shutdown, or OS killing the process ends hosting — this is an
Android platform fact and is documented, not hidden.

## 5. Project isolation

Each project gets `filesDir/projects/<projectId>/` with `public/`
(document root), `config/`, and `logs/`. All file operations validate
canonical paths stay inside the owning project directory. Process
separation is **not** container isolation: hosted runtimes share the
app UID. This limit is stated in SECURITY_MODEL.md and in-app.

## 6. Internal communication

In-process interfaces only. No management HTTP API is exposed. If a
loopback interface is ever added it must be loopback-only,
authenticated, and input-validated (PRD §7).
