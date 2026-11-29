# MobileHost

**Turn your Android phone into a manageable web hosting server.**

MobileHost is a native Android application (Kotlin, Jetpack Compose)
that hosts real websites and applications **on the phone itself**.
Files, databases and processes stay on the device — local-first and
privacy-focused. External gateways are used only to route public
traffic to the phone, never to silently move hosting to the cloud.

![MobileHost logo](docs/logo.svg)

## Status — Phase 1 (foundation)

| Capability | Status |
|---|---|
| Native Compose UI, 20 screens, navigation, dark/light theme | ✅ Phase 1 |
| Dashboard with **real** device metrics (storage, RAM, CPU, network) | ✅ Phase 1 |
| Project management (create / rename / delete, Room metadata) | ✅ Phase 1 |
| File manager + code editor + safe ZIP import | ✅ Phase 1 |
| SQLite database creation/management | ✅ Phase 1 |
| Hosting foreground service (user-started, persistent notification) | ✅ Phase 1 lifecycle |
| Static HTTP serving engine | ⏳ Phase 2 |
| Public gateway + custom domains verification | ⏳ Phase 4 |
| PHP / Node.js runtimes | ⏳ Phase 5 — not verified on Android yet |
| Python runtime / MariaDB evaluation | ⏳ Phase 6 |

Nothing above is marked done before its acceptance test passes.
See `docs/KNOWN_LIMITATIONS.md` for the honest limits of phone hosting.

## Build (GitHub Codespaces)

1. Open this repository in Codespaces — the devcontainer provides
   JDK 17 and installs the Android SDK (`platforms;android-34`,
   `build-tools;34.0.0`).
2. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
   APK output: `app/build/outputs/apk/debug/app-debug.apk`
3. Run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```

A GitHub Actions workflow (`.github/workflows/build.yml`) also builds
the APK on every push.

## Architecture

Clean Architecture + MVVM, Hilt DI, Room metadata, typed states for
hosting/runtime/gateway. Full documentation in `docs/`:

- `ARCHITECTURE.md` · `TECHNICAL_SPECIFICATION.md` · `SECURITY_MODEL.md`
- `RUNTIME_COMPATIBILITY.md` — why PHP/Node/Python on Android is a
  packaging problem, not a download problem
- `DEVELOPMENT_ROADMAP.md` · `KNOWN_LIMITATIONS.md` · `TEST_REPORT.md`

## License

Open-source project by Salman Rahman. Third-party runtime and library
licenses are recorded in the docs as those components are integrated.
