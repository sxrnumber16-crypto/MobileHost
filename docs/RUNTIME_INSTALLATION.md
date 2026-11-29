# MobileHost — Runtime Installation

**Status: the runtime subsystem landed in Phase 5 (PHP, Node.js)
and Phase 6 (Python, on the same subsystem).** It is fully
implemented — package format, installer, process manager,
verification, PHP CGI serving, Node/Python process + proxy serving —
but **no runtime is verified**: no .mhpack packages exist yet, and
there is no real device in the development environment. Every
runtime therefore shows NOT INSTALLED until a package is provided,
and AT-012 / AT-013 / AT-014 remain **NOT VERIFIED**.

## The .mhpack package format

A runtime package is a ZIP file with the extension `.mhpack`,
containing `manifest.json` at its root plus the runtime's files:

```json
{
  "id": "php",
  "name": "PHP",
  "version": "8.3.0",
  "abi": "arm64-v8a",
  "entry": "bin/php",
  "verifyArgs": ["--version"],
  "files": {
    "bin/php": "<sha256 hex of the file>",
    "lib/libphp.so": "<sha256 hex of the file>"
  }
}
```

- `id`: one of `php`, `node`, `python`.
- `abi`: `arm64-v8a`, `armeabi-v7a`, `x86_64`, or `any`. A package
  whose ABI does not match the device is rejected at install.
- `entry`: the main binary, package-relative. Absolute paths and
  `..` traversal are rejected, in the entry and in every `files`
  key.
- `verifyArgs`: arguments for the verification run
  (default `["--version"]`).
- `files`: **every** file in the package except `manifest.json`
  itself, with the SHA-256 of its contents. Installation extracts
  to a staging directory, hashes what actually arrived, and rejects
  the package on any mismatch, any missing file, or any file the
  manifest does not list. Only then does the package replace the
  previous install in `files/runtimes/<id>/`, with its files marked
  executable.

## Install flow (Runtime Manager)

1. **Install Package** — pick a `.mhpack` file. Validation above
   runs; rejection reasons are shown verbatim.
2. The runtime is now **Installed — not verified**. Installation
   alone never claims the runtime works.
3. **Verify** — runs the entry binary with `verifyArgs`, captures
   real stdout/stderr under a 10-second timeout:
   - exit code 0 → **Verified**, with the captured output stored
     and shown;
   - non-zero exit, timeout, or an OS error → **Verification
     failed**, with the real output/error stored and shown.
4. **View Log** — the tail of `files/logs/runtime-<id>.log`, where
   project app processes append their output.
5. **Remove** — deletes the install and its recorded state.

## The Android 10+ execution restriction (read this before packaging)

Android 10+ forbids executing binaries from writable app storage —
which is exactly where .mhpack packages install
(`files/runtimes/<id>/`). A package may therefore install perfectly
and still fail verification with an error like
`Cannot run program "...": error=13, Permission denied`. MobileHost
reports that error as-is; it does not soften it, and the runtime
stays FAILED, never VERIFIED.

The documented future route around the restriction is to bundle
runtime binaries **inside the APK as native libraries**
(`jniLibs/<abi>/lib<runtime>.so`, extracted by the system into
`nativeLibraryDir`, which is executable), located by the same
RuntimeManager. Until such a build ships, treat .mhpack execution
on Android 10+ as expected-to-fail and rely on the verification
result, not on hope.

Other packaging notes:

- **PHP:** the entry binary may be `php` (CLI) or `php-cgi`;
  MobileHost runs it per request with CGI environment variables
  (`SCRIPT_FILENAME`, `REQUEST_METHOD`, `QUERY_STRING`,
  `CONTENT_TYPE`/`CONTENT_LENGTH`, `REDIRECT_STATUS=200`, …) and
  parses the CGI response headers from stdout.
- **Node.js:** official Node binaries target glibc and do not run
  under Android's bionic libc; a package must contain an
  Android-compatible build. The project app is started with `PORT`
  (a private offset port) and `HOST=127.0.0.1` in its environment.
- **Python:** same package mechanism. The project app is
  `main.py` (or `app.py`), started the same way; it must listen on
  the `PORT` it is given.
- Licenses of any packaged runtime remain the packager's
  responsibility; MobileHost bundles no runtime binaries itself.
