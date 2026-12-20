# Tournament and match API

This is the contract for tournaments, groups, brackets, schedules, matches and games (#154). Each use case has one canonical route. The older public routes are deprecated and will be removed on **1 February 2027**. The OpenAPI document of these routes is [openapi.json](openapi.json) (#182).

All paths start with `/api`.

## Shared rules

**Envelope.** A successful response is `{"data": ...}`. A paged list is `{"data": {"items": [...], "page": {"page", "size", "totalElements", "totalPages", "hasNext", "hasPrevious"}}}`, where `page` counts from 0 and `size` is between 1 and 100 (default 20).

**Errors.** An error has the body `{"timestamp", "status", "error", "code", "message", "path", "errors": [{field, message}]}`.

| Status | `code` | When |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` or `BAD_REQUEST` | A bad id, slug, body or query parameter. |
| 401 | `UNAUTHORIZED` | No valid session on a protected route. |
| 403 | `FORBIDDEN` | The wrong role, or not staff of this tournament. |
| 404 | `RESOURCE_NOT_FOUND` | The thing doesn't exist, or the caller may not see it. A hidden tournament answers 404, never 403. |
| 409 | `CONFLICT`, `STALE_STATE`, `ACTIVE_TEAM_CONFLICT` | A state conflict, such as a full tournament, a closed window, a stale state or a locked slot. |
| 429 | `RATE_LIMITED` | The public API's rate limit was exceeded (`/api/public/**`). |

**Public visibility.** A tournament is public when `is_public` is true and its status is `registration`, `published`, `live` or `finished`. Everything under it follows the same rule: its teams, groups, matches, games and analytics. Every public query uses one SQL condition for this, `PublicTournamentVisibility.sqlCondition`, so the routes cannot disagree.

**Status values.**
- Tournament: `draft`, `registration`, `published`, `live`, `finished`, `archived`.
- Match and game: `scheduled`, `ready`, `live`, `finished`, `cancelled`.
- Registration: `pending`, `approved`, `rejected`, `waitlisted`.

Organizers move a tournament through its lifecycle with `publish`, `start`, `reset`, `finish` and `archive`. A match moves through `start`, `finish`, `cancel`, `restore` and `result`.

## Public: no login needed

| Use case | Route | DTO | Frontend consumer |
| --- | --- | --- | --- |
| Tournament list | `GET /public/tournaments?search&page&size` | `PageResponse<PublicTournamentListItemResponse>` | `tournament-data.getPublicTournaments` (tournament list, home page, player analytics filter) |
| Tournament detail | `GET /public/tournaments/{idOrSlug}` | `PublicTournamentOverviewResponse` | `tournament-data.getPublicTournamentPageBySlug` (`/turnirji/[slug]`, which also reads the embedded groups, schedule and teams with their rosters from it) |
| Approved teams | `GET /public/tournaments/{id}/teams` | `List<PublicTeamResponse>` with `roster`, the approved roster snapshot | — (also embedded in the detail) |
| Groups with teams | `GET /public/tournaments/{id}/groups` | `List<PublicTournamentGroupResponse>` | — (the page uses the copy embedded in the detail, #168) |
| Standings, all groups | `GET /public/tournaments/{id}/standings` | `List<PublicGroupStandingResponse>` | `tournament-group-data.getPublicTournamentStandings` |
| Standings, one group | `GET /public/tournament-groups/{groupId}/standings` | `List<GroupStandingResponse>` | — |
| Schedule and results | `GET /public/tournaments/{id}/matches` | `List<PublicTournamentMatchResponse>` | — (the page uses the copy embedded in the detail, #168) |
| Bracket | `GET /public/tournaments/{id}/bracket?stageName` | `PublicBracketResponse` (rounds of matches with slots; `bracketType` `double_elimination` with a round per `bracketSection` and round number, V54) | `tournament-bracket-data.getPublicTournamentBracket` |
| Tournament metrics | `GET /public/tournaments/{id}/metrics` | `PublicTournamentMetricsResponse` | — (embedded in the detail) |
| Tournament analytics | `GET /public/tournaments/{id}/analytics?stage&groupId&teamId&heroId&from&to` | `PublicTournamentAnalytics`: series, coverage, overview, sides, team records, hero meta and stage splits (`docs/reference/public-analytics-api.md` section 22) | `public-tournament-analytics-data.getTournamentAnalytics` (the Analytics tab of `/turnirji/[slug]`) |
| **One match (series)** | `GET /public/matches/{matchId}` | `PublicMatchDetailResponse`: `match` (the same shape as in the schedule), `tournament` (`id`, `slug`, `title`, `status`), `links` | — (#173 and #177 build on it) |
| The games of a match | `GET /public/games?seriesId={matchId}` | `PublicGamesListResponse` | `public-games-data` |
| One game | `GET /public/games/{dotaMatchId}` | `PublicGameDetail` | `public-game-data` (`/stats/matches/[dotaMatchId]`) |

A team's `roster` (38. Javne strani) is its approved registration's snapshot (`tournament_registration_members`), starters first, then by role and name: `profileId` (null for a player without an account), the public `name`, `role` and `starter`. No email, Steam id or captain's note. Match teams carry an empty `roster`. A disbanded team keeps its name but has a `null` `slug` in every public tournament response, so the page does not link it.

The public path of a match is `/public/matches/{matchId}`, with the match id as a UUID. A game keeps its Dota match id (`/public/games/{dotaMatchId}`) because that id is public and stable.

## Player and captain: signed in

| Use case | Route | DTO | Consumer |
| --- | --- | --- | --- |
| Register a team | `POST /tournaments/{id}/registrations` (201) | `TournamentRegistrationResponse` | `tournament-registration-data` |
| A team's registrations | `GET /teams/{teamId}/tournament-registrations` | `List<TournamentRegistrationResponse>` | `tournament-registration-data`, `team-data` |

A registration includes `attempt` (1 or 2). The same endpoint accepts the second submission only after rejection. Include `expectedAttempt` and `expectedStatus` on reviews to detect an outdated decision.

`registrationsCount` on a tournament is the number of approved teams. On the public list it equals `teamCount`. Pending, waitlisted and rejected applications do not occupy any of the `maxTeams` slots. A full tournament returns HTTP 409 for new applications and resubmissions. Existing applications remain available for review.

The service checks the captain's authority, the registration window and team eligibility. Team members can read the attendance status. A player who tries to confirm attendance receives HTTP 403.

## Organizer and admin

Organizers must manage the tournament to confirm attendance. Admins retain access. The check-in route keeps its existing URL and returns `TournamentRegistrationResponse` with `checkedInAt` set.

Reducing `maxTeams` below the number of approved teams returns HTTP 409. Moving an approved team to the waitlist or rejecting it releases its slot.

| Area | Routes | Consumer |
| --- | --- | --- |
| Tournaments | `DELETE /organizer/tournaments/{id}` (204, permanent in any status), `GET /organizer/tournaments`, `GET /organizer/tournaments/{id}`, `POST /organizer/tournaments` (201), `PATCH /organizer/tournaments/{id}`, `POST\|DELETE /organizer/tournaments/{id}/image`, `POST /organizer/tournaments/{id}/{publish\|start\|reset\|finish\|archive}` | `organizer-tournament-data` |
| Staff | `GET\|POST /organizer/tournaments/{id}/staff`, `DELETE /organizer/tournaments/{id}/staff/{profileId}` | `organizer-tournament-data` |
| Registrations | `GET /organizer/tournaments/{id}/registrations`, `POST /organizer/tournaments/{id}/registrations/{registrationId}/{approve\|reject\|waitlist}` | `organizer-tournament-data`, `tournament-registration-data` |
| Confirm team attendance | `POST /tournaments/{id}/registrations/{registrationId}/check-in` | `tournament-registration-data` |
| Groups | `GET\|POST /organizer/tournaments/{id}/group-stage`, `GET\|POST /organizer/tournaments/{id}/groups`, `GET /organizer/tournaments/{id}/standings`, `GET\|POST /organizer/tournament-groups/{groupId}/teams`, `DELETE /organizer/tournament-groups/{groupId}/teams/{teamId}` (204), `POST /organizer/tournament-groups/{groupId}/matches` | `tournament-group-data` |
| Bracket | `GET /organizer/tournaments/{id}/bracket?stageName`, `POST /organizer/tournaments/{id}/bracket/generate`, `POST /organizer/tournaments/{id}/bracket/reset` | `tournament-bracket-data` |
| Matches | `GET /organizer/tournaments/{id}/matches`, `PATCH /organizer/matches/{matchId}/{schedule\|format\|result}`, `POST /organizer/matches/{matchId}/{start\|finish\|cancel\|restore}` | `tournament-match-data` |
| Linked games | `GET\|POST /organizer/matches/{matchId}/games`, `POST /organizer/matches/{matchId}/games/series`, `PUT /organizer/matches/{matchId}/games/{gameNumber}/sides`, `DELETE /organizer/matches/{matchId}/games/{gameNumber}` | `linked-match-game-data` |
| Analytics | `GET /organizer/tournaments/{id}/analytics` | `analytics-data` |

Captains must assign unique playing positions before registration, including the `role` of each manual player. The five positions are `carry`, `mid`, `offlane`, `support` and `hard_support`. The legacy role `roamer` counts as `support`. Invalid lineups return 400 without consuming an attempt. Start refreshes the registered players' positions and returns 409 with affected team names for an incomplete or invalid lineup.

Match changes and linked game changes require a live tournament. The organizer can prepare brackets before starting. The schedule endpoint remains available for older clients.

The match format endpoint accepts `bestOf` (1, 3 or 5) and optional `expectedUpdatedAt`. See [match lifecycle](../reference/match-lifecycle.md) for restrictions.

Organizer routes return the full rows, including drafts and private fields. Public routes return projections of the same data, filtered by the visibility rule above. The organizer routes were not merged in #154.

### Managing a tournament

- `GET /organizer/tournaments/{id}/group-stage` returns the ordered groups, assignments, standings, `brackets`, playable match counts and a revision. Send this revision as `expectedRevision` when posting the ordered `groups` array. Each group has a `name` and a list of `teamIds`. Set `generateMatches` to schedule a round robin or generate group brackets. Each `knockout` group has a separate stage with `upper` and `lower` matches. A two-team group has one match. An incomplete draft can be saved without fixtures.
- Replacing unplayed group fixtures requires `replaceFixtures: true`. A stale revision or a locked schedule returns 409. A partially scheduled legacy event may generate the remaining fixtures while retaining every scheduled group and its matches.
- Placement is automatic. Omit `seedNumber` on approval and `teamOrder` on generation. A different order from an older client returns 409. For group playoffs the server places each group's winner and runner-up in opposite halves.
- `POST /organizer/tournaments/{id}/bracket/reset` accepts `expectedMatchIds`, the complete list of match IDs in the current Playoffs bracket, including byes. It returns the number of matches removed. Stale IDs, manual fixtures, played or cancelled series, linked games and imports prevent removal. Group results, registration decisions, check-ins and tournament status are preserved.
- `POST /organizer/matches/{matchId}/restore` accepts the same `expectedUpdatedAt` as a match start. It restores a cancelled series to live, scheduled or ready.
- `POST /organizer/tournaments/{id}/reset` accepts `expectedUpdatedAt` from the live tournament detail. A tournament manager or admin can reset a live tournament to `published`. The response is the updated tournament. A stale tournament version or any other status returns 409. This action removes all competition data and match notifications, preserving registration decisions, check-ins, seeds, visibility, dates and settings.
- Tournament managers and admins can permanently delete a tournament at any stage. This removes its registrations, fixtures, results, groups, staff assignments and related notifications. Teams, profiles and separately stored image files remain.

## Deprecated, removed on 1 February 2027

These routes still answer with their old response shapes. Each response carries:
- `Deprecation: @1796601600` (7 December 2026);
- `Sunset: Mon, 01 Feb 2027 00:00:00 GMT`;
- where the canonical route can be filled in from the same path, `Link: <canonical>; rel="successor-version"`.

`DeprecatedRouteFilter` sets these headers and logs the first call to each route. No frontend code calls these routes.

| Deprecated route | Canonical route | Same response? |
| --- | --- | --- |
| `GET /tournaments` | `GET /public/tournaments` | No: the old `TournamentPublicResponse` |
| `GET /tournaments/{slug}` | `GET /public/tournaments/{idOrSlug}` | No: the old `TournamentDetailResponse` |
| `GET /tournaments/{id}/matches` | `GET /public/tournaments/{id}/matches` | No: the old `MatchResponse` |
| `GET /tournaments/{id}/groups` | `GET /public/tournaments/{id}/groups` | No: the old `TournamentGroupResponse` |
| `GET /tournaments/{id}/bracket` | `GET /public/tournaments/{id}/bracket` | No: the old `BracketResponse` |
| `GET /tournament-groups/{groupId}/teams` | `GET /public/tournaments/{id}/groups` (no `Link`: it needs the tournament id) | No |
| `GET /tournament-groups/{groupId}/standings` | `GET /public/tournament-groups/{groupId}/standings` | Yes: the same handler |
| `GET /matches/{matchId}` | `GET /public/matches/{matchId}` | No: the old `MatchResponse` |

All of them apply the same visibility rule as the canonical routes.

## Removed in #154

- **Write aliases outside `/organizer`:** `POST /tournaments/{id}/groups`, `POST /tournament-groups/{groupId}/teams` and `DELETE /tournament-groups/{groupId}/teams/{teamId}`. Group writes exist only under `/organizer`.
- **Dead frontend calls to routes that never existed:**
  - `getMatches` (`GET /matches`) and `getRoadmap` (`GET /roadmap`), with their module `lib/data.ts`;
  - the mock data in `lib/mock-data.ts` and `components/priority-roadmap.tsx`;
  - the `/api/roadmap` security rule.
- **Copies of the organizer writes in `tournament-data.ts`.** The organizer UI uses `organizer-tournament-data`.

## Frontend modules

| Module | Covers |
| --- | --- |
| `tournament-data` | public list and detail |
| `tournament-match-data` | schedule, results and organizer match actions |
| `tournament-group-data` | groups and standings |
| `tournament-bracket-data` | bracket |
| `tournament-registration-data` | registration and check-in |
| `organizer-tournament-data` | organizer tournament management |
| `linked-match-game-data` | linked games |
| `public-games-data`, `public-game-data` | public games |

Each module calls only canonical routes.

## Tests

- **Controller contract tests:**
  - `PublicTournamentControllerTest`: list, detail by id and by slug, a rejected unsafe reference, a public match, 404 for a hidden match, bracket and metrics.
  - `TournamentGroupControllerTest`: organizer writes, the removed aliases, and the standings alias returning the same body with the deprecation headers.
  - `DeprecatedRouteFilterTest`.
- **Integration tests on Postgres:**
  - `PublicTournamentOverviewIntegrationTest`: the public family on real tables, the slug lookup, the public match, a match of a draft or private tournament being 404 on both the new and the old route, and the deprecation headers on the old routes.
  - `SecurityMatrixApiIntegrationTest`: the role matrix for public, player, organizer and admin routes (#149).
