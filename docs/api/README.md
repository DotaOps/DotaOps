# DotaOps API Documentation Index

Ta dokument je krovni kazalnik za obstojece API zapiske. Namenjen je hitremu iskanju pravega modula, ne podvaja celotnih endpoint specifikacij.

## Auth In Profile

- Primarni tokovi so opisani v `../project-current-state-overview.md` in v frontend auth integraciji.
- Register UI uporablja samo globalni vlogi `player` in `organizer`.
- Team captain je team-specific stanje prek ekipe, ne globalna auth rola.

## OpenAPI

- [openapi.json](openapi.json) is the OpenAPI 3.1 document of every `/api` route. It is generated from the backend by `OpenApiDocumentTest` and must not be edited by hand.
- **Regenerate after an API change:** from `backend/`, run `./mvnw test -Dspring.profiles.active=test -Dtest=OpenApiDocumentTest -Dopenapi.update=true`, then commit the file. CI fails while the committed file and the backend differ.
- **Area tags:** each operation has one of `public`, `auth`, `me`, `player`, `organizer` or `admin`, assigned from its path.
- **Access:** read from the real security rules.
  - A route without `security` is open to anonymous callers.
  - Any other route takes a Supabase bearer token (`Authorization: Bearer <jwt>`) or the Steam session cookie `dotaops_steam_session`. Its `x-dotaops-roles` lists the platform roles that pass the role gate.
  - Checks for staff, captain and owner run after the role gate and answer 403 or 404.
- **Errors:** an error is an `ApiErrorResponse`: `timestamp`, `status`, `error`, `code`, `message` and `path`. `errors` holds field errors and appears only on a 400 that has them. Each operation lists the shared error responses that apply to it (400, 401, 403, 404, 409, 429), each with an example.
- **Deprecated routes:** the routes deprecated in #154 have `deprecated: true` and say when they will be removed.
- **The live endpoint:** `/v3/api-docs` is off unless `DOTAOPS_OPENAPI_ENABLED=true`. The committed file is the published contract.
- **What the test checks:**
  - every operation has a unique `operationId`, one area tag, a success response, and its path variables declared;
  - every `$ref` resolves;
  - the canonical routes from tournament-match-api.md are present, and the deprecated ones are marked;
  - an anonymous request to each protected route gets the documented 401 body;
  - a player gets 403 where `x-dotaops-roles` does not include the player role;
  - no route documented as public answers 401 or 403.

## Tournaments In Matches

- [tournament-match-api.md](tournament-match-api.md): canonical public, player and organizer routes for tournaments, groups, brackets, schedules, matches and games; the error and paging contract; the deprecated routes and their removal date (#154).

## My Team

- Team profile, roster, invitations, join requests, manual players, and image/banner API notes:
  - `../backend-my-team-api.md`
  - `../backend-storage-upload-api.md`

## Analytics

- Public and role-based analytics endpoints, filters, lookups, comparison endpoints, and admin refresh:
  - `../backend-analytics-api.md`

## Admin And Audit

- Admin-only actions are protected under `/api/admin/**`.
- Notification outbox and analytics refresh are summarized in `../project-current-state-overview.md` and `../backend-guide.md`.

## Storage And Upload

- Team logo/banner upload and storage details:
  - `../backend-storage-upload-api.md`

## Demo Data

- Local/demo seed setup, demo users, tournament fixtures, match imports, and analytics data:
  - `../backend-demo-seed.md`
