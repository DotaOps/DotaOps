# 22. The import does not guess the sides of a game

> **Status:** accepted · **In force since:** migration V37 · **Recorded:** 9 December 2026

## Context

A series knows its two teams. A Dota game knows Radiant and Dire. Nothing in the tournament says which team
played which side in a given game. If the import assigns them the wrong way round, every statistic of both teams
for that game is inverted, and nothing looks broken.

## Decision

The import decides the sides from evidence, in a fixed order, and stops when the evidence is not enough.

1. The OpenDota team ids of the game, when they match the teams of the series.
2. The organizer's pick.
3. The rosters: at least 3 players of a side are in one team's registered roster, and no evidence points the
   other way.

- No source decides: the import fails with `SIDE_RESOLUTION_FAILED`, and the organizer is asked to pick.
- Two sources contradict each other: the import fails with `SIDE_CONFLICT`. A pick never wins over team ids.
- `match_games.side_source` records which source decided.

## Alternatives

| Option | Why not |
| --- | --- |
| Always ask the organizer | Extra work for every game, also when the team ids already decide |
| Let the organizer's pick win over the team ids | One wrong click would swap the statistics of two teams |
| Take the side with the most roster players, however few | One or two matching players is weak evidence when teams use stand-ins |

## Consequences

- An import can wait for a person. Until then the game has no statistics.
- A game of other teams cannot be linked to a series by mistake: that is a `SIDE_CONFLICT`.
- Every game shows how its sides were decided, so a wrong pick can be found later.

## Evidence

| What | Where |
| --- | --- |
| Description | [Sides of a linked game](../features/match-import-sides.md) |
| Code | `opendota/service/GameSideResolver.java` |
| Migration | V37, which adds `side_source` and the two error codes |
| Tests | `GameSideResolverTest`, `LinkedMatchImportIntegrationTest` |
| The issue | "18. Poveži OpenDota import s planirano DotaOps tekmo" |
