# 8. Public statistics cover public tournaments only

> **Status:** accepted · **In force since:** migration V40 · **Recorded:** 9 December 2026

## Context

The database holds three kinds of games: games of public tournaments, games of draft or private tournaments, and
games that a player imported for their own analytics. The public statistics pages need no login. They must not
reveal the last two kinds.

## Decision

A game counts in public statistics only when its tournament is public (`is_public`, and a status other than
`draft` or `archived`), the game and its series are not cancelled, and the outcome is known.

A game outside this scope answers `404`, the same as a game that does not exist.

## Alternatives

| Option | Why not |
| --- | --- |
| Count every imported game | A player's own imported games and an organizer's unpublished tournament would become public |
| Answer `403` for a hidden game | The answer would confirm that the game exists |
| Let each endpoint define its own rule | Two pages could disagree about the same number |

## Consequences

- One rule, in one place, used by every public endpoint.
- A hidden tournament gives an empty result when used as a filter, not an error.
- A player's standalone games appear only in their own analytics, never in a public table.
- When a tournament goes back to a non-public status, its games leave the public statistics at once, because
  nothing is cached.

## Evidence

| What | Where |
| --- | --- |
| Exact rule | [public-analytics-api.md](../reference/public-analytics-api.md) §1 |
| Code | `tournament/domain/PublicTournamentVisibility.java`, `analytics/repository/PublicStatsRepository.java` |
| Tests | `PublicStatsIntegrationTest`, `PublicGamesIntegrationTest`, `PublicTournamentLifecycleDatabaseIntegrationTest` |
| The plan that introduced it | [public-analytics-plan.md](../plans/public-analytics-plan.md), decision 1 |
