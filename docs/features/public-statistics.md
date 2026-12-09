# Public statistics

The statistics that anyone can read without an account.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- Three tables: heroes, players and teams. Each row opens a detail page.
- They cover games of **public tournaments** only.
- Every number is computed from the stored games when the page is read.

## Pages

| Page | Shows |
| --- | --- |
| `/stats` | The hero, player and team tables, and the list of games |
| `/stats/heroes/[slug]` | One hero |
| `/stats/players/[profileId]` | One player |
| `/stats/teams/[slug]` | One team |
| `/stats/series/[matchId]` | One series |
| `/stats/matches/[dotaMatchId]` | One game. See [Game page](game-page.md) |
| `/turnirji/[slug]` | A tournament, with its own analytics tab |

## Which games count

A player row counts when all of these hold:

- its game and its series are not cancelled;
- the tournament is public and not a draft or archived;
- the outcome is known: the game has a winner.

Games that a player imported on their own, outside a tournament, never appear here.

## Filters

| Filter | Meaning |
| --- | --- |
| Tournament | Only games of one tournament |
| From, to | Only games in a time range |
| Patch | Only games of one Dota patch |
| Team | Only rows played for one team |
| Position | Only rows whose position is known with high or medium confidence |
| Minimum games | Leaves out rows with fewer games |
| Search | Part of the name |

The filters are in the address of the page, so a filtered view can be shared as a link.

## Rules

- A value that cannot be computed is shown as missing, not as zero.
- A page holds at most 200 rows.
- The responses never contain an email address, a Steam id or the raw OpenDota payload.
- The public API allows 600 requests per minute for each client address by default.

## Where to look

| What | Where |
| --- | --- |
| Code | `analytics/service/PublicStatsService.java`, `PublicGamesService.java`, `PublicSeriesService.java`, `PublicTournamentAnalyticsService.java` |
| Endpoints | `/api/public/stats/...`, `/api/public/games`, `/api/public/tournaments/{id}/analytics` |
| Exact contract | [public-analytics-api.md](../reference/public-analytics-api.md) |
| Definitions of the numbers | [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) |
| Tests | `PublicStatsIntegrationTest`, `PublicGamesIntegrationTest`, `PublicPagesIntegrationTest`, `QueryBudgetIntegrationTest`, Cypress `public-stats.cy.ts` |

Related decisions: [Public statistics cover public tournaments only](../decisions/0008-public-statistics-scope.md),
[Analytics read live SQL](../decisions/0002-analytics-on-live-sql.md).

Why it is built this way: [real handles, no accounts](../decisions/0027-real-names-no-accounts.md).
