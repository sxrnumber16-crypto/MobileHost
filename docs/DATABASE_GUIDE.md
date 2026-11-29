# MobileHost — Database Guide

## SQLite (supported; full management since Phase 6)

- Databases are real SQLite files in `filesDir/databases/`, created
  through Android's SQLite framework.
- Database Manager can create and delete databases, and — since
  Phase 6 — manage them: the **Manage** view lists each table with
  its real row count, shows a table's schema (`PRAGMA table_info`),
  and offers a read-only query box.
- The query box runs a single statement through a strict guard
  (`core/database/ReadOnlyQuery`): after trimming it must start with
  SELECT, WITH, PRAGMA or EXPLAIN; a `;` is allowed only as the
  very last character; and INSERT / UPDATE / DELETE / DROP / ALTER /
  CREATE / ATTACH / VACUUM are rejected wherever they appear as
  whole words. Databases are additionally opened read-only, and at
  most 100 rows are shown. Guard rejections and real SQLite errors
  are reported distinctly — neither is hidden.
- Hosted applications connect to their database file directly; no
  database port is exposed on any network interface.
- MobileHost's own metadata database (`mobilehost-meta.db`, Room) is
  separate from hosted application databases and is never served.

## MySQL / MariaDB — feasibility result (Phase 6): NOT SUPPORTED

The Phase 6 feasibility question — can a MySQL-compatible server
run inside the app? — is answered: **no, on current Android.**

- There is no MySQL/MariaDB server build for Android's bionic libc
  that can run inside an app's sandbox; the available server builds
  target glibc Linux.
- Android 10+ additionally forbids executing binaries from writable
  app storage, so even a hypothetical compatible binary dropped
  into app storage could not be executed (the same restriction the
  runtime packages face — see RUNTIME_INSTALLATION.md).

MobileHost therefore makes **no** MySQL-compatibility claim, and
acceptance test AT-015 is **NOT VERIFIED** for MySQL. SQLite is the
supported local database, and hosted apps are expected to use
SQLite files directly. (A MySQL server on a separate machine or VPS
remains reachable from hosted apps over the network as a client —
that is ordinary networking, not local hosting, and needs no
support claim.)

## Safety

- Deleting a database requires confirmation and deletes the file.
- Restoring a database over an existing one requires confirmation
  (Phase 7 restore flow).
- Database credentials, where a runtime needs them, are stored with
  Keystore-backed protection.
