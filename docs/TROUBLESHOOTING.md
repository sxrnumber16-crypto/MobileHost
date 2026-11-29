# MobileHost — Troubleshooting

## Hosting stopped on its own

Expected causes, in order of likelihood:
1. The app was force-stopped (Android ends all hosting — by design).
2. Manufacturer battery management killed the service. Exclude
   MobileHost from battery optimisation for longer sessions.
3. The device overheated or ran low on memory and Android reclaimed
   the process.
4. The device lost network connectivity (affects gateway reachability,
   reported separately from local hosting state).

## My site is not reachable from the internet

- Local hosting and public access are different things. Check the
  Dashboard: is the hosting service Running?
- Public access requires a connected gateway (Phase 4) — most mobile
  networks are behind CGNAT, so direct inbound connections cannot
  reach the phone.
- Is the domain still PENDING? It becomes active only after routing
  and TLS verification succeed.

## A runtime shows "Not verified"

That is the honest status, not an error: the runtime's Android build
has not passed its acceptance test yet. See
`RUNTIME_COMPATIBILITY.md`.

## ZIP import was rejected

The archive failed validation: absolute paths, `..` traversal,
symlinks, too many entries, or an expanded size over the limit.
Repack the site with relative paths and try again.

## Metrics show "Unavailable"

Android does not expose every metric on every device. MobileHost
shows "Unavailable" instead of inventing a number.
