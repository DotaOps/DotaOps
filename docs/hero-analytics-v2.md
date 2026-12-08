# Hero Analytics V2 (27. Nadgradi Hero Analytics na različico V2)

One read-only endpoint for the signed-in player's heroes: the hero table, the selected hero's detail, its recent form,
the comparison with the player's own average and the mastery verdict, in one answer. It replaces the Heroes tab's two
V1 calls (`GET /api/me/analytics/heroes` and `GET /api/me/analytics/heroes/{heroId}/mastery`), which read only
tournament games and turned a missing K/D/A into `0`. The V1 routes stay for older clients; the frontend no longer
calls them.

Code: `HeroAnalyticsService` (rules), `PersonalAnalyticsRepository.findHeroGameFacts` (one query),
`HeroAnalyticsResponse` (contract), `MePersonalAnalyticsController` (route). Frontend: `lib/hero-analytics-*.ts`,
`components/analytics/player/heroes-tab.tsx` and `hero-detail.tsx`.

## `GET /api/me/analytics/heroes/v2`

- **Access.** `ROLE_PLAYER` only. The profile is always the signed-in player's; a `profileId`/`profile_id` that is
  another profile is `403`. `401` signed out.
- **Data filters.** `from`, `to` (ISO-8601 instants, half-open `[from, to)`), `teamId`/`team_id`,
  `tournamentId`/`tournament_id` and the hero filter `heroFilterId` (aliases `heroId`, `hero_id`; two different
  values are `400`). A team or tournament filter leaves out standalone games, as in the snapshot.
- **Selection.** `selectedHeroId` picks the hero whose detail is returned in `selected`. It is not a filter: the
  table, the coverage and the baseline are the same with or without it, and it never sets `heroFilterId`. The UI
  sends only `selectedHeroId` (it has no hero filter, see "Pogodba filtrov" in
  [backend-analytics-api.md](backend-analytics-api.md)).
- **Population.** The same games as the personal snapshot
  ([personal-analytics-snapshot-api.md](personal-analytics-snapshot-api.md)): the player's own `match_players` rows
  in tournament games and standalone imports, cancelled games and matches left out, played-at
  `coalesce(match_games.started_at, matches.started_at)`, the outcome from the game's winner or, for a standalone
  game, `match_players.is_winner`. A game with an unknown outcome is counted in `coverage.unknownOutcomeGames` and
  left out of every number. With a time filter, a game without a played-at time is left out and counted in
  `coverage.missingPlayedAtGames`.
- **Scope and data.** The *scope* is that population under the time, team and tournament filters, on every hero. The
  *data* is the scope under the hero filter. The table, `coverage` and `selected` count the data; `baseline` counts
  the scope, so a hero filter never changes what a hero is compared with.

### Answer

| Field | Meaning |
| --- | --- |
| `asOf` | When the answer was computed. |
| `scope` | The filters applied and `selectedHeroId`. |
| `state` | `EMPTY` (no games), `INSUFFICIENT_DATA` (fewer than `minimumSample`), `PARTIAL` (games left out: unknown outcome, missing played-at or unknown hero, or imports still pending), `OK`. |
| `minimumSample` | 5. |
| `window` | The requested `from`/`to` and the first and last played-at time of the data. |
| `coverage` | `games`, `applicationLinkedGames`, `standaloneGames`, `parsedGames`, `unknownHeroGames`, `unknownOutcomeGames`, `missingPlayedAtGames`, `pendingImports`, `failedImports`. |
| `baseline` | The scope's `games` and all 14 metrics: the player's average over every hero. |
| `heroes` | One row per catalog hero with games in the data: `hero`, `games`, `wins`, `losses`, `usagePct` (hero games / scope games), first and last played-at, `sufficient` (games ≥ 5) and the table metrics `winRate`, `kda`, `gpm`, `xpm`, `heroDamage`. Ordered by games, then win rate, then name. |
| `unknownHeroes` | Games whose player row has no catalog hero, grouped by the payload's raw Dota hero id (`null` when there was none). They count in `coverage.games` and the baseline but not under any hero. |
| `selected` | `null` without `selectedHeroId`; otherwise the detail below. |

### Every metric carries its sample

A metric is `{key, value, games, coveragePct, firstPlayedAt, lastPlayedAt, sufficient}`:

- `value`: win rate in percent (`60.00`); KDA = (kills + assists) / max(deaths, 1) over the sample's sums; every
  other metric the average per game of the games that have the value. Two decimals. `null` when no game has it,
  never `0`.
- `games`: the games with a value (win rate and KDA: every game, because outcome and K/D/A are always known);
  `coveragePct`: their share of the sample; `firstPlayedAt`/`lastPlayedAt`: their window; `sufficient`: `games` ≥ 5.

Metric keys: `winRate`, `kda`, `kills`, `deaths`, `assists`, `gpm`, `xpm`, `lastHits`, `denies`, `netWorth`,
`heroDamage`, `towerDamage`, `healing`, `level`.

The UI shows the sample with every number: the table's Games column is the sample of each metric that has a value in
all the row's games, a metric with fewer games shows its own count, and a sample under 5 is marked "too few"
(`data-sufficient="false"`). In the detail every value has its sample under it.

### `selected`

- `hero`: `id`, `dotaHeroId`, `name`, `slug`, `iconUrl`, `status`: `ACTIVE`, `INACTIVE` (in the catalog but no longer
  a current hero) or `UNKNOWN` (not in the catalog: an old link or a wrong id). A hero the player has not played is
  read from the catalog, so every current hero can be opened.
- `state`: `EMPTY` (no games in the data), `INSUFFICIENT_DATA` (fewer than 5), `OK`.
- `outsideHeroFilter`: a hero filter on another hero leaves this one without games.
- `games`, `wins`, `losses`, `usagePct`, first and last played-at.
- `metrics`: all 14 metrics as `{key, higherIsBetter, hero, baseline, delta, direction}`. `delta` is hero minus
  baseline (`null` when either is). `direction` (`BETTER`, `WORSE`, `SIMILAR`) is `null` unless both samples are
  sufficient; within the threshold it is `SIMILAR`. Lower is better for deaths.
- `recentForm`: the newest 5 games on the hero (`current`) against the 5 before them (`previous`), each window with
  games, wins, losses, win rate, KDA, average GPM, XPM, hero damage and deaths, its window and results (`W`/`L`,
  newest first). `comparable` only when both windows have 5 games; only then `changes` (current minus previous, with
  a direction). `games`: the newest 20 games on the hero, newest first. Games without a played-at time are not in the
  form.
- `mastery`: `null` when the hero has no games (an empty hero gets no verdict). Otherwise
  `{verdict, better, worse, basis, reason}`:
  - `INSUFFICIENT_DATA` when the hero or the baseline has fewer than 5 games;
  - else the V1 rules over the ten verdict metrics that have a direction (`winRate`, `kda`, `gpm`, `xpm`, `deaths`,
    `heroDamage`, `towerDamage`, `healing`, `lastHits`, `denies`; `basis` names them): `STRONG` when win rate and
    KDA are not worse, at least 4 are better and at most 1 is worse; `NEEDS_WORK` with 3 or more worse, or worse
    deaths together with a worse KDA, hero damage or tower damage; `STABLE` otherwise.

Thresholds for `SIMILAR` (absolute difference): win rate 5.00 pp, KDA 0.25, kills, deaths and assists 0.75, GPM and
XPM 25, last hits 15, denies 2, net worth 500, hero damage 1000, tower damage 400, healing 300, level 0.50. The V1
ones are unchanged; kills, assists, net worth and level are new in V2.

### Queries

Three statements: the actor, the hero game facts (one row per game) and the import counts. A selected hero that
has no games in the facts adds one catalog lookup (query budget: 3 and 4, `query-budget.json`).

## Frontend

- The Heroes tab loads the table without `selectedHeroId` and the detail with it, as two cached resources keyed by
  the filters (and the hero). Picking a hero changes only `selectedHeroId` in the URL and sends only the detail
  request; the table request and the URL filters stay.
- "Open a hero" lists the catalog (`GET /api/lookups/heroes`), so a hero without games opens too. A selected hero is
  no longer cleared when it has no games under the filters: the detail shows an empty state, without a verdict.
- The note under the table names the unknown hero ids and the games left out (no result, no played time) and says
  when imports are still running.

## Tests

- `HeroAnalyticsServiceTest` (rules: table and baseline, selection vs filter, missing values, recent form, verdict,
  empty and insufficient heroes, unknown and inactive heroes, time range, catalog lookup).
- `HeroAnalyticsIntegrationTest` (stored games through the API: the numbers against the rows, a never-played hero,
  the hero filter, access).
- `AnalyticsFilterContractTest` and `QueryBudgetIntegrationTest` include the route.
- Frontend `hero-analytics.test.ts` (query, parser, texts) and Cypress `player-personal-analytics.cy.ts` (samples
  and "too few", unknown heroes, selection without a table request, never-played hero).
