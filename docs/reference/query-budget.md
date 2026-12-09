# Query budget

How many SQL statements each public and analytics endpoint may run, how that is tested, and what was measured and
fixed when the budget was introduced (29. Uvedi analytics query budget in odpravi N+1, #168, 8 December 2026).

## The rule

Every endpoint in [`backend/src/test/resources/query-budget.json`](../../backend/src/test/resources/query-budget.json)
has a budget `max`: the most statements one request may run. A request must also run **the same number of
statements whether the data is small or ten times larger**. An endpoint that may grow needs a `grows` entry that says
why; none has one today.

`QueryBudgetIntegrationTest` checks both rules on Postgres. It fails when an endpoint goes over its budget, grows with
the data, or does not answer 200.

## How it counts

- `QueryCounter` wraps the application's DataSource with [datasource-proxy](https://github.com/jdereg/datasource-proxy)
  (`net.ttddyy:datasource-proxy`, test scope only). It counts the statements of the current thread. MockMvc runs a
  request on the test's thread, so the count is exactly that request's statements. A batch counts once.
- Not counted: the rate limiter's cleanup of expired counters, which runs on every 500th public call
  (`PostgresRateLimitCounterStore`). It is not the request's own work. Every other statement counts, including the
  rate limiter's per-request insert and the profile lookup of a signed-in caller.
- The fixture at scale `k`:
  - two teams of five players and ten heroes;
  - `k` public, finished tournaments, with both teams approved in each;
  - the first tournament has a group with both teams and `k` matches; every other tournament has one match;
  - every match has two games, each with ten player rows, a draft and an import.

  So the tournament list grows with `k`, the first tournament's pages grow with `k` matches, and the players', teams'
  and heroes' statistics grow with `4k − 2` games. The test measures at `k = 8` and `k = 80`. Each scale runs in its
  own rolled-back transaction, and the requests join it.
- After seeding, the fixture runs `ANALYZE`, because autovacuum never sees uncommitted rows. Without statistics the
  planner treated the fixture's tables as nearly empty, and the public team page ran for ten minutes before the fix
  below. A database that has been running has statistics, so the budget is measured with them.

## Running it

It runs with the other integration tests, in CI too (`backend-ci.yml`, `-Dtest=*IntegrationTest`).
One run writes:

| File | Contents |
| --- | --- |
| `backend/target/query-budget-report.json` | Per endpoint: the budget, statements and database time at both scales, request time. For an endpoint over budget or growing, also its statements grouped by text with how often each ran. |
| `backend/target/query-budget-load.json` | The load test: requests, total time, p50, p95, max, failures. |
| `backend/target/query-budget-explain/` | Only with `-Dquery-budget.explain=<part of a path>`: `EXPLAIN (ANALYZE, BUFFERS)` of every select the matching endpoints ran, at both scales. |

In Git Bash, start the `explain` value without a slash (`stats/teams/`, not `/api/...`). Otherwise the shell turns it
into a Windows path.

## Changing a budget

A new statement in a request is a budget change. Raise `max` in the same commit and say why in the commit message.
If an endpoint must grow with the data, add `"grows": "<why>"`. Lowering a budget needs no reason.

Before changing an index or rewriting a slow query, capture `EXPLAIN (ANALYZE, BUFFERS)` before and after with
`-Dquery-budget.explain`, and write both numbers here.

## Measurements on 8 December 2026

All endpoints at scale 8 and at scale 80 after the fixes: the same statement count at both scales.

| Endpoint | Statements | DB ms at 8 / 80 |
| --- | --- | --- |
| `GET /public/tournaments?size=100` | 3 | 1 / 2 |
| `GET /public/tournaments/{idOrSlug}` | 13 | 3 / 4 |
| `GET /public/tournaments/{id}/matches`, `/bracket` | 4 | 2–3 |
| `GET /public/stats/heroes`, `/players`, `/teams` | 2 | 2 / 5–6 |
| `GET /public/stats/teams/{slug}` | 8 | 7 / 30 |
| `GET /public/analytics/tournaments` | 3 | 4 / 7 |
| `GET /public/tournaments/{id}/analytics` (all filters or none) | 6 | 2 / 9 |
| `GET /me/analytics/snapshot`, `/form` | 3 | 1–2 / 2 |
| `GET /me/analytics/heroes/v2` (with or without `selectedHeroId`) | 3 | 1–3 / 1–2 |
| `GET /analytics/compare/teams` | 8 | 10 / 42 |
| `GET /analytics/compare/players` | 12 | 13 / 38 |
| `GET /organizer/tournaments/{id}/analytics` | 8 | 5 / 12 |
| `GET /me/analytics/insights/v2` | 2 | 0 / 1 |
| `GET /teams/{id}/insights` | 4 | 1 / 7 |
| `GET /public/tournaments/{id}/insights` | 5 | 0 / 3 |
| `GET /public/matches/{id}/insights` | 4 | 0 / 1 |

The overview, the team list, the team page and the player page gained one statement each with 38. Javne strani: the roster
snapshots of the tournament's teams and the team's or player's public tournaments, one query each at any scale.

Tournament Analytics V1 (32) reads the tournament, its series, games, counted player rows and bans in five
statements and filters them in the service, so a filter never adds a query.

The insight feeds (35) read the same games as the analytics they come from, once, and run every rule over them in
the service, so a rule or a filter never adds a query.

Hero Analytics V2 (27) reads the player's games in one query and builds the table, the baseline and the selected
hero's detail from it, so picking a hero adds no query. Only a selected hero without games adds one catalog lookup
(budget 4 for `?selectedHeroId={hero}`).

The full list is in `query-budget.json`. With ten times the data, no endpoint's database time grew by more than
4.2×, so nothing grows with the square of the data.

### Fixed: tournament analytics ran one query per tournament

`GET /public/analytics/tournaments` listed the tournaments, then ran one "most picked heroes" query for each.
`AnalyticsRepository.findTournamentMetrics` now reads the picked heroes of every listed tournament in one query, which
ranks heroes within each tournament (`row_number() over (partition by tournament_id ...)`).

| | Scale 8 | Scale 80 | With `limit=100` |
| --- | --- | --- | --- |
| Before | 10 | 12 | 102 |
| After | 3 | 3 | 3 |

### Fixed: the public team page grew with the square of the team's games

`GET /public/stats/teams/{slug}` joined the `counted` CTE to a CTE of complete games. The planner estimated one row for
each, chose a nested loop, and scanned `counted` once for every complete game. At scale 80 the team has 318 games:

```text
CTE Scan on counted c  (actual rows=1590 loops=318)
```

That is 318 scans of 1,590 rows. Without statistics, the same plan ran for ten minutes.

- **The teams table** (`PublicStatsRepository`): the full-lineup check is now a `having` clause per team game, one
  index lookup on `match_players.match_game_id` per game.
- **The team page** (`PublicDetailRepository.teamQuery`): the check is part of `counted` itself. The bodies read the
  team's games from `counted` without joining it back to `team_games`. Opponent picks take the team's result and side
  from window aggregates over `counted`. `team_games` is `materialized`; inlined, it was rescanned per row (696 ms in
  a first attempt).

| `EXPLAIN ANALYZE`, scale 80 | Before | After |
| --- | --- | --- |
| Teams table row | 68.5 ms | 4.9 ms |
| Team players | 69.8 ms | 5.3 ms |
| Team heroes, opponent picks, opponent bans | 4–6 ms | 3–5 ms |
| The whole request (database time) | 134 ms | 22 ms |

`PublicStatsIntegrationTest` checks that the team table and the team page return the same figures as before.

### Fixed: the tournament page asked for the same data twice

`GET /public/tournaments/{idOrSlug}` already embeds the groups with their teams and the schedule, in the same shapes as
`/groups` and `/matches`. The tournament page (`/turnirji/[slug]`) still fetched those two routes, both on load and on
every live refresh (every 30 or 60 seconds). It now reads them from the detail
(`tournament-data.getPublicTournamentPageBySlug`).

| Requests | Before | After |
| --- | --- | --- |
| Page load | detail, groups, standings, bracket, matches, analytics | detail, standings, bracket, analytics |
| Each live refresh | detail, groups, standings, bracket, matches | detail, standings, bracket |

This saves ten statements per load and per refresh: six for `/groups` and four for `/matches`.

### Already set-based

The public tournament list has run three statements since #154, at 8 and at 80 tournaments: the rate-limit insert, the
page and the count.

## Load test

`concurrentClientsGetNoPoolTimeout` commits the scale-8 fixture. Then 32 clients at once each call every endpoint of
the budget three times: 3,936 requests. The pool has ten connections (the production default) and gives up after
five seconds. The public rate limit is off, because every request comes from one address.

8 December 2026: 0 failures in 5.5 s total; p50 38 ms, p95 67 ms, max 466 ms. A pool timeout would have answered 500.

## Caches and read models

None was added. Every endpoint has a fixed number of statements, and the slowest takes 42 ms of database time at
scale 80. No measurement shows a need for a cache, read model or materialized view, so there is no freshness or
invalidation to describe. If one is added later, measure it here first and write down its freshness, invalidation and
fallback.

## Noted, not changed

`match_players` has two identical indexes on `match_game_id` (`match_players_match_game_idx` and
`match_players_match_game_id_idx`). Dropping one would cut write cost without changing any plan. It needs its own
migration and a before-and-after measurement of the importer.
