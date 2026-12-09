# 4. Two sign-in paths lead to one profile

> **Status:** accepted · **In force since:** migrations V3 and V49 · **Recorded:** 9 December 2026

## Context

Dota players have Steam accounts, and a Steam id is what links a person to their games. Organizers may not play at
all and expect an ordinary email login. Supabase Auth offers email sign-in but has no Steam provider, because
Steam uses the older OpenID 2.0 protocol.

## Decision

Both paths exist, and both end at one row of `profiles`.

- **Email:** Supabase Auth issues a token; the backend verifies it.
- **Steam:** the backend runs the OpenID flow itself and issues its own signed session cookie.

Application code never asks how the user signed in. It asks for the profile.

## Alternatives

| Option | Why not |
| --- | --- |
| Email only, Steam linked later | Players would need a password for a site whose data comes from their Steam account |
| Steam only | Organizers and admins without Steam could not sign in |
| A custom token for Steam users that Supabase accepts | The backend would need Supabase's signing secret and would mint tokens on its behalf |

## Consequences

- The authentication filter has two branches, and both must be kept equally strict.
- The Steam cookie needs protections that a bearer token does not: an origin check on writes, and revocation on
  sign-out.
- A person who uses both paths must link them, or they have two separate profiles. Linking Steam to an existing
  profile is a separate flow.

## Evidence

| What | Where |
| --- | --- |
| Description | [Authentication](../architecture/authentication.md) |
| Code | `auth/web/SupabaseJwtAuthenticationFilter.java`, `auth/steam/` |
| Tests | `SteamSessionSecurityIntegrationTest`, `SupabaseJwtVerifierTest`, `SteamAuthServiceTest` |
