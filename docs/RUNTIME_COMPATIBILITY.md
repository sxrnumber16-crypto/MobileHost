# MobileHost — Runtime Compatibility Report (Phase 0)

**Date:** 2026-11-28 · **Status:** Research baseline — nothing here is
"supported" until its phase acceptance test passes on a real device.

## The platform fact that shapes everything

Since Android 10, an app **cannot execute binaries placed in its
writable storage** (W^X / SELinux: `exec` of files in app data dirs is
denied). Executables may only run from the app's
`nativeLibraryDir` — i.e. binaries must be **packaged inside the APK/AAB
as native libraries** (named `lib*.so`, actually executables) — or be
interpreters embedded as real native libraries loaded in-process.
"Download a Linux ARM64 binary and run it" does **not** work on modern
unrooted Android. Every runtime below is judged against this.

Primary ABI: `arm64-v8a`. Min SDK target: Android 10 (API 29) floor for
the exec model above; final min SDK confirmed in Phase 1 testing.

## Static hosting (Phase 2 — first real capability)

Pure Kotlin/JVM HTTP server inside the app process: no native binary
needed, no exec restriction. Options assessed:
- **Custom socket server (Kotlin coroutines)** — full control of
  routing/MIME/range requests; most code to get right.
- **NanoHTTPD** — mature, tiny, embeddable; static serving is its home
  turf. License: BSD. **Recommended starting point.**
- **Ktor server (CIO)** — modern, coroutine-native, WebSocket support
  helps later phases; heavier. Candidate when WebSocket proxying lands.
Verdict: feasible, no blocker. Decision recorded at Phase 2 start.

## PHP (Phase 5 — P1, NOT verified)

PHP must ship as an APK-packaged ARM64 build executed from
`nativeLibraryDir` (php-cgi / PHP built-in server style), the approach
used by existing Android server apps. Risks: bionic libc differences,
extension set, build reproducibility, license (PHP License — OK).
Verdict: **plausible, unverified.** Adapter interface ships first; the
runtime is labelled "Not verified" in-app until AT-012 passes.

## Node.js (Phase 5 — P1, NOT verified)

Node ships official ARM64 Linux binaries, but those target glibc;
Android uses bionic. Working routes are community Android builds or
Node compiled for Android, packaged per the exec rule above. Native
npm modules compiled for glibc will not load. Verdict: **plausible for
pure-JS apps, unverified.** No universal package compatibility is
claimed (PRD Part 4F).

## Python (Phase 6 — P2, NOT verified)

Best-supported embedding route: Chaquopy-style or python-for-android
builds run CPython **in-process** as a native library — this sidesteps
the exec restriction entirely and is proven technology. Flask/FastAPI
via WSGI/ASGI adapters in-process. Verdict: **most credible dynamic
runtime route; still unverified until AT-014 passes.**

## Databases

- **SQLite:** built into Android. Management features (create, list,
  import/export, backup) are straightforward and honest. Phase 6.
- **MariaDB/MySQL-compatible:** a full MariaDB server on unrooted
  Android faces the same exec/packaging problem plus datadir and
  memory pressure. Verdict: **evaluation only (P2)** — no MySQL
  compatibility is claimed unless a packaged build demonstrably runs
  and passes AT-015.

## Gateway binaries

Official `cloudflared` is a glibc Linux binary — same Android problem.
Gateway support therefore goes through the provider-independent
`GatewayProvider` interface: (a) providers with an HTTPS/WebSocket API
a Kotlin client can speak natively, or (b) a manual self-hosted
gateway the user runs on a VPS/router, which MobileHost connects out
to. No third-party binary is bundled without license + compatibility
verification (PRD Part 2).
