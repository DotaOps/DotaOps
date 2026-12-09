# 17. Game data is stored in typed columns, and a missing value is `null`

> **Status:** accepted · **In force since:** migration V39, extended in V42 · **Recorded:** 9 December 2026

## Context

OpenDota answers with one JSON document per game, about 350 KB for a parsed game. A game whose replay OpenDota
has not parsed has only the basic numbers: the result, kills, deaths, assists, gold and items. Wards, lanes,
teamfights and the per-minute series are missing. A player's own recent games are often in this state.

## Decision

- The importer writes every value that a statistic uses into a typed column or a child table.
- The statistics read those columns. They never read a path inside the stored JSON.
- A value that the payload does not have is `null`, and a missing list has no rows. Nothing is stored as zero.
- An unknown hero or player is kept: the link is `null` and the number from OpenDota stays.

## Alternatives

| Option | Why not |
| --- | --- |
| Read JSON paths when a statistic is asked for | Every query would have to know the payload's shape, and no column type or constraint checks a value |
| Store zero for a missing value | An unparsed game would count as a game with no wards, and every average would drop |
| Skip unparsed games | Their results and basic numbers are valid, and for a player's own games they are often all there is |

## Consequences

- A statistic must handle `null`. Averages leave the game out, and the personal view reports what it left out.
- A second import from an unparsed payload clears the advanced values that a parsed payload once supplied.
- A new metric costs a migration, a new normalizer version and a reprocess of the stored games.
- The raw payload is not needed for reading. The hosted demo can keep only a stub of it; see
  [decision 16](0016-replayed-season-as-dataset.md).

## Evidence

| What | Where |
| --- | --- |
| Description | [Stored game data](../features/match-import-data.md) |
| Meaning, unit and `null` rule of every column | [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) |
| Code | `opendota/service/AdvancedMetricsExtractor.java`, `opendota/repository/AdvancedMetricsRepository.java` |
| Tests | `AdvancedMetricsIntegrationTest`, `AnalyticsEdgeCaseIntegrationTest` |
| The plan that introduced it | [analytics-data-plan.md](../plans/analytics-data-plan.md), decisions 10 and 17; the issue "31. Normaliziraj advanced analytics podatke" |
