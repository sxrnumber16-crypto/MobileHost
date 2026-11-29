# MobileHost — Runtime Installation

**Status: adapters land in Phase 5 (PHP, Node.js) and Phase 6
(Python).** Nothing in this document describes a working install until
its phase acceptance test passes on a real device.

## Why runtimes are not "downloads"

Android 10+ forbids executing binaries from writable app storage.
Each runtime therefore arrives in one of two verified forms:

1. **APK-packaged executable** placed in `nativeLibraryDir` at install
   time (the php-cgi / Node route), or
2. **Embedded interpreter** loaded in-process as a native library
   (the Python route).

## Registry

Every runtime package records: name, version, ABI (`arm64-v8a`
primary), source, SHA-256 integrity hash, license, and compatibility
status. Integrity is verified before installation (FR-051), and a
runtime whose acceptance test has not passed is labelled
**Not verified** in Runtime Manager.

## Per-runtime notes

- **PHP (Phase 5):** Android ARM64 build, php-cgi style execution,
  per-project php.ini overrides, stdout/stderr captured with secret
  redaction.
- **Node.js (Phase 5):** Android-targeted build only — glibc binaries
  do not run under bionic. Pure-JS packages are the supported class;
  native npm modules are not promised.
- **Python (Phase 6):** embedded CPython; Flask/FastAPI via
  WSGI/ASGI adapters; pip-style dependency installs are constrained
  to pure-Python wheels unless a wheel matches the Android ABI.
