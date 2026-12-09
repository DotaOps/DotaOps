# Match import: sides of a linked game

How the import decides which team of a series played Radiant. Part of [Match import](match-import.md).

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## The problem

A series knows its two teams. A Dota game knows Radiant and Dire. Nothing in the tournament says which team was on
which side in a given game.

## The order of evidence

`GameSideResolver` tries three sources, in this order.

| # | Source | Decides when |
| --- | --- | --- |
| 1 | OpenDota team ids | The game's team ids match `teams.opendota_team_id` |
| 2 | The organizer's pick | The organizer named the Radiant team |
| 3 | The rosters | At least 3 players of a side are in one team's registered roster, and the evidence does not point both ways |

`match_games.side_source` records which one decided: `opendota_team`, `organizer` or `roster`.

## When it cannot decide

| Situation | Result |
| --- | --- |
| None of the three sources decides | `SIDE_RESOLUTION_FAILED`; the organizer is asked to pick |
| The organizer's pick contradicts the team ids | `SIDE_CONFLICT` |
| The game's teams are not the teams of the series | `SIDE_CONFLICT` |

A pick never wins over team ids.

## The organizer's requests

```http
GET    /api/organizer/matches/{matchId}/games
POST   /api/organizer/matches/{matchId}/games
POST   /api/organizer/matches/{matchId}/games/series
PUT    /api/organizer/matches/{matchId}/games/{gameNumber}/sides
DELETE /api/organizer/matches/{matchId}/games/{gameNumber}
```

A link request looks like this. `gameNumber` and `radiantTeamId` are optional.

```json
{ "dotaMatchId": "7894561230", "gameNumber": 2, "radiantTeamId": "…" }
```

- Without a number, the game takes the next free number of the series.
- `PUT .../sides` sets the pick and queues the import again.
- `DELETE` removes a wrongly linked game together with its imported player rows.

## Where to look

| What | Where |
| --- | --- |
| The rule | `opendota/service/GameSideResolver.java` |
| Linking | `opendota/service/LinkedMatchImportService.java`, `opendota/web/LinkedMatchImportController.java` |
| Tests | `GameSideResolverTest`, `LinkedMatchImportIntegrationTest`, Cypress `organizer-linked-games.cy.ts` |

Related: [Matches and results](matches-and-results.md), [Failures and retries](match-import-failures.md).

Why it is built this way: [the import does not guess the sides](../decisions/0022-sides-are-not-guessed.md).
