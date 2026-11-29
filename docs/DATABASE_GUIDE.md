# MobileHost — Database Guide

## SQLite (supported from Phase 1 basics, full management Phase 6)

- Databases are real SQLite files in `filesDir/databases/`, created
  through Android's SQLite framework.
- Database Manager can create and delete databases today; table
  browsing, import/export and per-project assignment complete in
  Phase 6.
- Hosted applications connect to their database file directly; no
  database port is exposed on any network interface.
- MobileHost's own metadata database (`mobilehost-meta.db`, Room) is
  separate from hosted application databases and is never served.

## MariaDB / MySQL-compatible (evaluation only)

A MariaDB server on unrooted Android is unproven: packaging, datadir
and memory constraints are evaluated in Phase 6. MobileHost makes
**no** MySQL-compatibility claim unless a packaged build demonstrably
runs and passes acceptance test AT-015.

## Safety

- Deleting a database requires confirmation and deletes the file.
- Restoring a database over an existing one requires confirmation
  (Phase 7 restore flow).
- Database credentials, where a runtime needs them, are stored with
  Keystore-backed protection.
