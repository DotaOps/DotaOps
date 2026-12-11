# DotaOps API documentation

Where each part of the API is specified. The OpenAPI document lists every route; the pages below add the rules and
the reasons behind them.

> **Status:** current · **Verified:** 9 December 2026 at `f24a113`

## OpenAPI

- [openapi.json](openapi.json) is the OpenAPI 3.1 document of every `/api` route. It is generated from the backend by `OpenApiDocumentTest` and must not be edited by hand.
- **Regenerate after an API change:** from `backend/`, run `./mvnw test -Dspring.profiles.active=test -Dtest=OpenApiDocumentTest -Dopenapi.update=true`, then commit the file. CI fails while the committed file and the backend differ. The whole path of a new route is in [Add an endpoint](../how-to/add-an-endpoint.md).
- **Area tags:** each operation has one of `public`, `auth`, `me`, `player`, `organizer` or `admin`, assigned from its path.
- **Access:** read from the real security rules.
  - A route without `security` is open to anonymous callers.
  - Any other route takes a Supabase bearer token (`Authorization: Bearer <jwt>`) or the Steam session cookie `dotaops_steam_session`. Its `x-dotaops-roles` lists the platform roles that pass the role gate.
  - Checks for staff, captain and owner run after the role gate and answer 403 or 404.
- **Errors:** an error is an `ApiErrorResponse`: `timestamp`, `status`, `error`, `code`, `message` and `path`. `errors` holds field errors and appears only on a 400 that has them. Each operation lists the shared error responses that apply to it (400, 401, 403, 404, 409, 429), each with an example.
- **Deprecated routes:** the routes deprecated by the issue "15. Konsolidiraj canonical tournament in match API pogodbo" have `deprecated: true` and say when they will be removed.
- **The live endpoint:** `/v3/api-docs` is off unless `DOTAOPS_OPENAPI_ENABLED=true`. The committed file is the published contract.
- **What the test checks:**
  - every operation has a unique `operationId`, one area tag, a success response, and its path variables declared;
  - every `$ref` resolves;
  - the canonical routes from tournament-match-api.md are present, and the deprecated ones are marked;
  - an anonymous request to each protected route gets the documented 401 body;
  - a player gets 403 where `x-dotaops-roles` does not include the player role;
  - no route documented as public answers 401 or 403.

## Contracts by area

| Area | Page | Language |
| --- | --- | --- |
| Sign-in, roles and what each role may reach | [security-and-role-model.md](../reference/security-and-role-model.md) | Slovenian |
| Tournaments, groups, brackets, schedules, matches and games; the error and paging contract; the deprecated routes | [tournament-match-api.md](tournament-match-api.md) | English |
| Allowed match actions per status | [match-lifecycle.md](../reference/match-lifecycle.md) | English |
| Team profile, roster, invitations, join requests | [backend-my-team-api.md](../archive/backend-my-team-api.md) | Slovenian |
| Image uploads for avatars, team logos and banners | [backend-storage-upload-api.md](../reference/backend-storage-upload-api.md) | Slovenian |
| Match imports: queue, worker, linking a game to a series | [Match import](../features/match-import.md) | English |
| Public statistics and game pages | [public-analytics-api.md](../reference/public-analytics-api.md) | English |
| Signed-in analytics: filters, lookups, comparisons, the admin refresh | [backend-analytics-api.md](../reference/backend-analytics-api.md) | Slovenian |
| Team analytics | [team-analytics-api.md](../reference/team-analytics-api.md) | English |
| Personal analytics snapshot | [personal-analytics-snapshot-api.md](../reference/personal-analytics-snapshot-api.md) | English |
| Notifications: inbox, email, Discord, the admin routes | [notifications.md](../reference/notifications.md) | English |
| The audit log | [audit-log.md](../reference/audit-log.md) | English |

Where one of these pages and `openapi.json` disagree about a route or a field, `openapi.json` is right: CI checks it
against the code on every run.
