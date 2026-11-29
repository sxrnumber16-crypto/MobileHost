# MobileHost — Gateway Setup

**Status: Phase 4.** This guide is completed when the first gateway
provider is verified end-to-end. Until then it records the design the
implementation must follow.

## Concepts

- Your phone is the origin. The gateway only forwards public traffic
  to it over an outbound connection the phone initiates (this is what
  makes hosting possible behind carrier CGNAT).
- TLS may terminate at the gateway or be passed through, depending on
  the provider. MobileHost always shows which model is in use
  (FR-097).

## Automatic mode (planned)

1. Choose a supported provider in Gateway Manager.
2. Enter the provider credential — stored in Android Keystore-backed
   encrypted storage, never in plain text or source code.
3. MobileHost connects and **verifies** the tunnel before showing
   Connected.
4. Register a route (domain → project), then verify the route from
   the public side before the domain is marked active.

## Manual mode

You run a reverse gateway on a VPS/router you control:

1. Save its endpoint in Gateway Manager (configuration storage exists
   from Phase 1; the connection lands in Phase 4).
2. MobileHost will maintain an outbound tunnel to it with bounded
   exponential-backoff reconnection.
3. Point your domain's DNS at the gateway and follow the
   provider-specific instructions shown in Domain Manager.

## Honesty rules

- A saved configuration is not a connection.
- A domain is never "active" until routing + TLS verification pass.
- Gateway health is reported separately from local server health.
