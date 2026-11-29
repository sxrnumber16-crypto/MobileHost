# MobileHost

**Turn your Android phone into a manageable web hosting server.**

MobileHost is a native Android application (Kotlin, Jetpack Compose)
that hosts real websites and applications **on the phone itself**.
Files, databases and processes stay on the device — local-first and
privacy-focused. An external gateway is used only to route public
traffic to the phone, never to silently move hosting to the cloud.

![MobileHost logo](docs/logo.svg)

## Status — 1.0.0 (2026-11-29)

Status key: **Working** = exercised end to end · **Implemented –
pending device test** = built, CI-compiled and unit-tested where the
logic is JVM-testable, but never yet run on a real phone (no device
has been available in the build environment) · **Not verified** =
cannot be claimed at all yet, with the reason stated.

| Capability | Status |
|---|---|
| Native Compose UI, 20 screens, navigation, dark/light theme | Implemented – pending device test |
| Dashboard with **real** device metrics (storage, RAM, CPU, network) | Implemented – pending device test |
| Project management (create / rename / delete, Room metadata) | Implemented – pending device test |
| File manager + code editor + safe ZIP import (traversal-validated) | Implemented – pending device test |
| Static HTTP serving engine (per-project port, docroot-only access) | Implemented – pending device test |
| Hosting lifecycle: foreground service, watchdog supervision, health checks, bounded auto-recovery (3 restarts, 2s/5s/15s backoff) | Implemented – pending device test |
| Public gateway: tunnel client + self-hosted reference gateway server, domain → route mapping | Implemented – pending device test (end-to-end: **Not verified**, see below) |
| Gateway end-to-end (site reachable from an independent network, AT-008/009/011) | **Not verified** — needs a real device + a real gateway server on a public VPS |
| PHP / Node.js / Python runtimes (`.mhpack` packages, installer, verification, serving) | **Not verified** — the subsystem is implemented, but no runtime package exists yet, so no runtime binary has ever executed (AT-012/013/014) |
| SQLite database manager (tables, schema, read-only query box) | Implemented – pending device test |
| MySQL / MariaDB hosting | **Not supported** — feasibility concluded: no bionic-compatible server build; Android 10+ forbids executing binaries from app storage |
| Backups: create + SHA-256 verify, restore (files-only, checksum re-verified, never overwrites the original) | Implemented – pending device test |
| Per-project environment variables (masked in UI, injected into runtime processes) | Implemented – pending device test |
| Deploy from archive URL (GitHub repo `main` archive or direct HTTPS .zip) | Implemented – pending device test |
| Security center, audit trail, server logs with secret redaction | Implemented – pending device test (redaction + path containment are JVM-unit-tested) |
| Analytics from real access-log counts (no simulated numbers) | Implemented – pending device test |

Nothing is marked Working before it has actually run on a device.
See `docs/KNOWN_LIMITATIONS.md` for the honest limits of phone
hosting and `docs/TEST_REPORT.md` for the full acceptance matrix.

## Build

Requirements: JDK 17 and the Android SDK (`platforms;android-34`,
`build-tools;34.0.0`). In GitHub Codespaces the devcontainer provides
both.

```bash
./gradlew testDebugUnitTest   # JVM unit tests
./gradlew assembleDebug       # debug APK
./gradlew assembleRelease     # release APK (debug-signed, minify off — see below)
./gradlew bundleRelease       # release AAB
```

APK outputs: `app/build/outputs/apk/debug/app-debug.apk`,
`app/build/outputs/apk/release/app-release.apk`;
AAB: `app/build/outputs/bundle/release/app-release.aab`.

A GitHub Actions workflow (`.github/workflows/build.yml`) runs the
unit tests and builds the debug APK, release APK and AAB on every
push, uploading all three as artifacts.

**Release signing note:** the release build is signed with the debug
key so it is installable — this is a personal project with no
production keystore yet, and R8 minification is deliberately off
(untested on this codebase). Both are documented in
`docs/KNOWN_LIMITATIONS.md`, not hidden.

## Public gateway

`gateway-server/` contains the reference gateway server (Python 3,
standard library only) that runs on a VPS you control: the phone
opens one outbound tunnel to it, and public traffic is routed back
down the tunnel by route name. TLS terminates at the VPS (Caddy or
nginx + Let's Encrypt). Setup, protocol and domain workflow:
`gateway-server/README.md` and `docs/GATEWAY_SETUP.md`.

## Architecture

Clean Architecture + MVVM, Hilt DI, Room metadata, typed states for
hosting/runtime/gateway. Full documentation in `docs/`:

- `ARCHITECTURE.md` · `TECHNICAL_SPECIFICATION.md` · `SECURITY_MODEL.md`
- `RUNTIME_COMPATIBILITY.md` — why PHP/Node/Python on Android is a
  packaging problem, not a download problem
- `RUNTIME_INSTALLATION.md` — the `.mhpack` runtime package format
- `GATEWAY_SETUP.md` · `DATABASE_GUIDE.md` · `BACKUP_GUIDE.md`
- `DEVELOPMENT_ROADMAP.md` · `KNOWN_LIMITATIONS.md` · `TEST_REPORT.md`
- `TROUBLESHOOTING.md`

## License

Open-source project by Salman Rahman. Third-party library and
runtime licenses are recorded in the docs as those components are
integrated; the reference gateway server is Python-3-stdlib only and
carries no third-party dependencies.
