# MobileHost — Known Limitations

**Date:** 2026-11-28 · Kept synchronized with the implementation.
Anything listed here is stated in-app where a user would meet it.

## Platform limitations (Android itself)

1. Hosting stops if the user force-stops the app, the device powers
   off, Android kills the process under memory/thermal pressure, or
   manufacturer battery management intervenes. MobileHost cannot and
   does not bypass force-stop or Android security restrictions.
2. No guaranteed 24/7 uptime. A phone is not a data center.
3. Binaries cannot be executed from writable app storage
   (Android 10+). Runtimes must be APK-packaged or embedded — see
   RUNTIME_COMPATIBILITY.md.
4. Hosted applications share the app's UID. Process separation is not
   Docker-equivalent isolation.
5. Doze mode and OEM battery savers can defer network/maintenance
   work; the app provides battery-optimization guidance, not bypasses.

## Network limitations

6. Most mobile carriers place devices behind CGNAT — inbound public
   access requires an outbound tunnel/gateway.
7. Throughput and concurrent-visitor capacity depend on the device,
   its thermal state, and the network. No fixed capacity is promised.

## Feature status limits (as of Phase 1)

8. Phase 1 provides the application foundation, dashboard with real
   device metrics, project metadata, and the foreground-service
   lifecycle. Static HTTP serving arrives in Phase 2; gateway in
   Phase 4; PHP/Node in Phase 5; Python/SQLite management in Phase 6.
   Screens for later phases report their honest state
   ("Not configured" / "Not verified") instead of simulating success.
9. MariaDB/MySQL-compatible hosting is an evaluation item only.
10. A backup stored only on the same phone does not protect against
    device loss; export is the user's responsibility (the app
    provides the export path).
