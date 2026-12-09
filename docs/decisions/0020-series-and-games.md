# 20. A game is a record of its own inside a series

> **Status:** accepted · **In force since:** migration V2; linking since V37 · **Recorded:** 9 December 2026

## Context

A bracket pairs two teams for a series: best of 1, 3 or 5. Dota and OpenDota know only single games. The first
schema had one Dota match id on the series, which fits a best of 1 and nothing else.

## Decision

- `matches` is the series: the two teams, the score, the winner, the place in the bracket.
- `match_games` is one row per game of the series, with its number, its Dota match id and its sides.
- An import belongs to a game. Player rows and all game data hang on the game.
- The public page is a page per game, addressed by its Dota match id. The series is shown as context
  ("Game 2 of 3").

## Alternatives

| Option | Why not |
| --- | --- |
| One `matches` row per game | A bracket position would hold several rows, and the series score would have to be summed everywhere |
| Only a score on the series, no games | Statistics are per game: a hero, a side and a duration belong to one game |
| Keep the single Dota match id on the series for a best of 1 | Two ways to link a game, and every query would need both |

## Consequences

- The statistics count games, and the bracket counts series.
- The two must agree: a reported score cannot contradict the wins of the imported games.
- The old column `matches.dota_match_id` still exists. Older analytics queries read it when a series has no game
  row.

## Evidence

| What | Where |
| --- | --- |
| Description | [Matches and results](../features/matches-and-results.md), [Game page](../features/game-page.md) |
| Code | `opendota/service/LinkedMatchImportService.java`, `tournament/service/MatchManagementService.java` |
| Pages | `frontend/src/app/stats/matches/[dotaMatchId]/`, `frontend/src/app/stats/series/[matchId]/` |
| Tests | `LinkedMatchImportIntegrationTest`, `MatchManagementIntegrationTest` |
| The plans | The issue "18. Poveži OpenDota import s planirano DotaOps tekmo"; [public-analytics-plan.md](../plans/public-analytics-plan.md), decision 2 |
