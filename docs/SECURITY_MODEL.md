# MobileHost — Security Model

**Date:** 2026-11-28 · Phase 0 baseline

## Defaults

1. Management functions exist only inside the app UI (optionally
   PIN/biometric-gated). No management interface is exposed on any
   network interface by default — and none is planned; internal
   communication is in-process (PRD §7).
2. Hosted sites are served only from their own project document root.
   Canonical-path validation on every file operation and HTTP request.
   MobileHost config, credentials, backups and logs live outside every
   document root and are never web-accessible (AT-006).
3. Database ports are never exposed publicly by default.
4. Gateway and provider credentials are stored with Android
   Keystore-backed encryption, never in plaintext, never in source
   code, never in logs (structured log redaction for secret-shaped
   values).

## Input & file safety

- ZIP import: reject absolute paths, `..` traversal, entry count and
  expanded-size bombs; validate before extracting anything, and
  containment-check every extracted file (entry bytes are always written
  as regular files, so symlink entries cannot create links).
- All user-controlled paths, ports, hostnames and config values are
  validated at the domain layer.
- Upload size and request rate limits are enforced in the server.

## Code execution honesty

- Imported PHP/Node/Python code runs only after an explicit user
  trust acknowledgement.
- Hosted processes share the app UID. This is process separation,
  **not** sandbox/container isolation, and the app says so.
- Android security features are never disabled to make a feature
  appear to work.

## Audit

Security-relevant actions (project delete, gateway credential change,
runtime install, backup restore, auth changes) append an AuditEvent
with action, target, timestamp and result. Audit log is viewable and
exportable in Security Center (Phase 7), stored from Phase 1.

## Reporting rule

An unsuccessful operation is never reported as successful — in the
UI, in logs, or in project documentation.
