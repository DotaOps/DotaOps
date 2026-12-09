# Authentication

How a request proves who sent it. For what the caller may then do, see [Authorization](authorization.md).

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- There are two ways to sign in: email and password through Supabase Auth, or Steam.
- Both lead to the same thing: one row in `profiles`.
- The backend keeps no server session. Every request carries its own proof.

## Email sign-in

```mermaid
sequenceDiagram
  participant B as Browser
  participant S as Supabase Auth
  participant A as Backend
  B->>S: email and password
  S-->>B: access token (JWT)
  B->>A: request with Authorization: Bearer token
  A->>A: check signature, issuer, audience
  A->>A: find the profile by auth_user_id
  A-->>B: response
```

- The token is checked against Supabase's public keys (JWKS), or against a shared secret for older `HS256` tokens.
- A valid token without a profile is still signed in, with the role `visitor`.

## Steam sign-in

```mermaid
sequenceDiagram
  participant B as Browser
  participant A as Backend
  participant St as Steam
  B->>A: GET /api/auth/steam/login
  A-->>B: redirect to Steam
  B->>St: sign in
  St-->>B: redirect to the callback
  B->>A: GET /api/auth/steam/callback
  A->>St: confirm the response
  A-->>B: session cookie
```

- The session is a signed token in the cookie `dotaops_steam_session`: `HttpOnly`, `SameSite=Lax`, valid 7 days by
  default.
- The browser goes through the frontend's route handler `/api/steam/...`, so the cookie belongs to the frontend's
  address.
- Signing out stores the session id in `private.steam_session_revocations`. A stolen cookie stops working at once.
- A write that is authenticated by the cookie must come from an allowed origin. This stops requests forged from
  another site.

## Rules of the filter

`SupabaseJwtAuthenticationFilter` runs on every API request.

| The request has | Result |
| --- | --- |
| A valid bearer token | Signed in |
| An invalid bearer token | `401` |
| No header, a valid Steam cookie | Signed in |
| No header, an invalid or revoked cookie | The cookie is cleared; the request continues as anonymous |
| Neither | Anonymous |

A signed-in user can also attach Steam to an existing profile with `POST /api/auth/steam/link`.

## Where to look

| What | Where |
| --- | --- |
| Filter | `auth/web/SupabaseJwtAuthenticationFilter.java` |
| Token check | `auth/service/SupabaseJwtVerifier.java` |
| Steam flow | `auth/steam/web/SteamAuthController.java`, `auth/steam/service/SteamAuthService.java` |
| Frontend side | `frontend/src/proxy.ts`, `frontend/src/app/api/steam/[...parts]/route.ts` |
| Tests | `SupabaseJwtVerifierTest`, `SteamAuthServiceTest`, `SteamSessionTokenServiceTest`, `SecurityConfigTest` |

Related: [Security overview](security.md),
[One profile for two sign-in paths](../decisions/0004-two-sign-in-paths-one-profile.md),
[security-and-role-model.md](../reference/security-and-role-model.md) §4 and §18 (in Slovenian).
