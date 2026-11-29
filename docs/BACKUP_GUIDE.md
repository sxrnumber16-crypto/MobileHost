# MobileHost — Backup Guide

## What a backup contains

A ZIP of the project's `public/` (document root) plus its `config/`,
created from Backup Manager. After the archive is written, MobileHost
re-reads it and records its SHA-256 — a backup is only listed as
**VERIFIED** after that check (FR-155).

## Where backups live

`filesDir/projects/<projectId>/config/backups/` on the device.
Backup history (date, status, location, checksum) is in Backup
Manager.

## Important

- A backup stored only on the same phone does **not** protect against
  device loss. Export important backups to external storage or another
  device (SAF export completes in Phase 7).
- Restore shows a preview and requires overwrite confirmation; it
  arrives in Phase 7. MobileHost never silently overwrites a project.
- Encrypted backups are a Phase 7 option; unencrypted ZIPs should be
  treated as readable by anyone who obtains the file.
