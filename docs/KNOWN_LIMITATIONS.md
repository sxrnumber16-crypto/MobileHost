# MobileHost — Known Limitations

**Version:** 1.0.0 · **Date:** 2026-11-29 · Kept synchronized with the
implementation. Anything listed here is stated in-app where a user
would meet it.

## Verification limits (read this first)

1. **No real-device testing has happened yet.** Every feature in
   1.0.0 is verified only by CI compilation, JVM unit tests, and a
   desktop smoke test of the reference gateway server. Nothing has
   been installed or run on a physical Android phone, so on-device
   behaviour (install, UI flows, serving, background behaviour) is
   unproven until a device run happens.
2. **PHP / Node.js / Python are NOT VERIFIED.** The runtime
   subsystem (`.mhpack` packages, installer, verification, serving)
   is implemented, but no runtime packages exist yet, so no runtime
   binary has ever executed. Android 10+ forbids executing binaries
   from writable app storage, so an installed package may fail
   verification with "Permission denied" — the app reports that real
   error and marks the runtime FAILED; it never pretends a runtime
   works.
3. **Gateway end-to-end is NOT VERIFIED.** The tunnel protocol and
   client are implemented and the reference gateway server was
   smoke-tested on a desktop machine, but a real site has not yet
   been reached from an independent network through a real gateway
   on a public VPS from a real phone. A route shows VERIFIED in-app
   only after a real health-check round-trip on-device.

## Release limits

4. The release APK is **signed with the debug key** so it is
   installable. This is a personal project with no production
   keystore yet; creating one is a future step before any public
   distribution.
5. **R8 / minification is off** in the release build. It has never
   been run against this codebase (Hilt/Room/Compose reflection),
   and enabling it without a full on-device pass risks silent
   runtime breakage.

## Platform limitations (Android itself)

6. Hosting runs only inside the **user-started foreground service**
   and stops if the user force-stops the app, the device powers
   off, Android kills the process under memory/thermal pressure, or
   manufacturer battery management intervenes. MobileHost cannot and
   does not bypass force-stop or Android security restrictions.
7. No guaranteed 24/7 uptime. A phone is not a data center.
8. Binaries cannot be executed from writable app storage
   (Android 10+). Runtimes must be APK-packaged or embedded — see
   RUNTIME_COMPATIBILITY.md.
9. Hosted applications share the app's UID. Process separation is
   not Docker-equivalent isolation.
10. Doze mode and OEM battery savers can defer network/maintenance
    work; the app provides battery-optimization guidance, not
    bypasses.

## Network limitations

11. Most mobile carriers place devices behind CGNAT — inbound
    public access requires the outbound tunnel/gateway.
12. Throughput and concurrent-visitor capacity depend on the
    device, its thermal state, and the network. No fixed capacity
    is promised.

## Feature limits

13. MySQL/MariaDB-compatible hosting is **not supported**:
    feasibility concluded there is no bionic-compatible server
    build for the app sandbox, on top of the Android 10+ exec
    restrictions (item 8). SQLite is the supported local database.
14. Backups contain a project's `public/` files only — no hosted
    database file — so restore is files-only. A backup stored only
    on the same phone does not protect against device loss; export
    is the user's responsibility (the app provides the export path).
15. TLS terminates at the gateway VPS (Caddy/nginx + Let's
    Encrypt); the phone side of the tunnel is plain HTTP over the
    tunnel connection, so the in-app TLS status for a route stays
    UNKNOWN by design.
