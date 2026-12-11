# Frontend routes

Every address of the web application: what it shows, who can open it, and which part of the API it reads.

> **Status:** current · **Verified:** 9 December 2026 against `frontend/src/app` at `36b959c`

## In short

- 22 pages and 4 route handlers. Route names are Slovenian; the interface text is English.
- Twelve pages are public and eight need a sign-in. Three of those eight also need a role.
- The frontend only decides what to show. The backend checks every request again.

## Public pages

| Route | Shows | Reads |
| --- | --- | --- |
| `/` | Landing page | `/api/public/tournaments` and the public tournament metrics |
| `/login`, `/register` | Sign-in and registration | Supabase Auth; Steam through `/api/steam/...` |
| `/turnirji` | Tournament list | `/api/public/tournaments` |
| `/turnirji/[slug]` | One tournament: teams, standings, bracket, matches, analytics | `/api/public/tournaments/{slug}/...` |
| `/stats` | Statistics tables: heroes, players, teams, matches | `/api/public/stats/*`, `/api/public/games` |
| `/stats/heroes/[slug]`, `/stats/players/[profileId]`, `/stats/teams/[slug]` | One hero, player or team | `/api/public/stats/*` |
| `/stats/series/[matchId]` | One series | `/api/public/matches/{id}` |
| `/stats/matches/[dotaMatchId]` | One game: draft, timeline, win probability | `/api/public/games/{id}` |
| `/draft-simulation` | Draft simulation | The two route handlers below |

The landing page, the tournament list and the statistics load their data on the server, so a shared link opens
with its data.

## Pages that need a sign-in

| Route | Shows | Who | Reads |
| --- | --- | --- | --- |
| `/dashboard` | Start page for the role | Signed in | `/api/me/dashboard` |
| `/profile` | Own profile, linked accounts, avatar | Signed in | `/api/me/...` |
| `/obvestila` | Notification inbox | Signed in | `/api/me/notifications` |
| `/ekipe` | Own team: roster, invitations, join requests, registrations | Signed in; hidden for organizers | `/api/me/team`, `/api/teams/...` |
| `/analitika` | Personal and team analytics; system-wide for an admin | Signed in; hidden for organizers | `/api/me/analytics/...`, `/api/teams/{id}/...` |
| `/analitika/igre/[dotaMatchId]` | A game the player played in; a public game goes on to `/stats/matches/[dotaMatchId]` ([own-game-api.md](own-game-api.md)) | Player | `/api/me/analytics/games/{id}` |
| `/organizator` | Tournament management | Organizer or admin | `/api/organizer/...` |
| `/admin/audit` | Audit log | Admin | `/api/admin/audit-logs` |

## Helper routes

| Route | Kind | Purpose |
| --- | --- | --- |
| `/portal-entry` | Page | Short transition after sign-in, then the dashboard |
| `/auth/confirm` | Route handler | Confirms the link from a registration or recovery email |
| `/auth/discord/callback` | Page | Finishes linking a Discord account |
| `/api/steam/[...parts]` | Route handler | Forwards Steam sign-in requests and the session cookie to the backend |
| `/api/draft-simulation/heroes`, `/api/draft-simulation/predict` | Route handlers | The hero list, read from the backend, and the draft model's prediction, computed in the frontend server |

## State in the address

A tab or a filter is a query parameter, so a link opens the same view.

| Page | Parameter | Values |
| --- | --- | --- |
| `/stats` | `tab` | `heroes`, `players`, `teams`, `matches`; filters and sorting are parameters too |
| `/analitika` | `tab` | Player: `me`, `heroes`, `team`, `compare`, `insights` |
| `/organizator` | `slug` or `tournamentId`, `view`, `new=1` | `overview`, `registrations`, `groups`, `bracket`, `matches`, `match-controls`, `import`, `staff`, `settings` |
| `/login` | `next` | A local path to open after sign-in; anything else is ignored |

## How access is applied

1. `lib/route-access.ts` sorts a path into `public`, `public-content`, `transition`, `auth`, `organizer` or `admin`.
2. `components/app-shell.tsx` reads the profile and applies the group.
3. A guest on a private page goes to `/login?next=...`. A wrong role sees a notice in place of the page.
4. `proxy.ts` only refreshes the Supabase session. It does not block a route.

An unknown tournament, hero, player, team or game shows the route's own not-found page.

## Where to look

| What | Where |
| --- | --- |
| Pages and route handlers | `frontend/src/app/` |
| Route groups and the safe redirect | `frontend/src/lib/route-access.ts`, tested by `route-access.test.ts` |
| The shell, the navigation and the notices | `frontend/src/components/app-shell.tsx` |
| Calls to the backend, one module per area | `frontend/src/lib/*-data.ts` |
| Browser tests | `frontend/cypress/e2e/`, for example `protected-routes.cy.ts` and `public.cy.ts` |
| How the frontend is built | [Frontend](../architecture/frontend.md) |
| Who may do what | [Roles and permissions](roles-and-permissions.md) |
