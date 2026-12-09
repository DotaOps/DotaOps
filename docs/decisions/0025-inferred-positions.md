# 25. Positions are inferred from the game, with a confidence

> **Status:** accepted · **In force since:** migration V39 · **Recorded:** 9 December 2026

## Context

Dota players speak of positions 1 to 5, from the carry to the hard support. Comparing players is fair only
inside one position. OpenDota does not give the position. It gives each player's lane, and only for a parsed
game.

## Decision

The importer works out the position of every player from the lane and the net worth, and stores how sure it is.

| Lane | Position |
| --- | --- |
| Mid | 2 |
| Safe lane | The highest net worth is 1, the others 5 |
| Off lane | The highest net worth is 3, the others 4 |
| Roaming or jungle | 4, or 5 when 4 is taken |

- `high`: a standard two-one-two lane split without ties. `medium`: another clean result, or one that needed a
  tie-break. `low`: the players had to be reassigned by farm.
- Statistics by position use only `high` and `medium`.
- An unparsed game has no position.

## Alternatives

| Option | Why not |
| --- | --- |
| A second data provider that reports positions | A second source to fetch, map and keep in step with OpenDota |
| Use the lane as it is | A lane is shared by two players; it does not separate the carry from the support |
| Let organizers enter positions | Ten values for each game, 905 games in the season |

## Consequences

- The position is an estimate. In an unusual lane setup it can be wrong; such games mostly get `low` and are left
  out.
- The recompute proves that the code follows the rule. It does not prove that the rule matches what the teams
  intended: no outside list of positions was compared.

## Evidence

| What | Where |
| --- | --- |
| Code | `opendota/service/PositionInference.java`; the filter `CONFIDENT_POSITION` in `PublicStatsRepository` |
| Tests | `PositionInferenceTest`, `AdvancedMetricsIntegrationTest` |
| Check against the raw data | `tools/replay/recompute_advanced.py`; [analytics-validation-results.md](../evidence/analytics-validation-results.md) |
| The plan that introduced it | [analytics-data-plan.md](../plans/analytics-data-plan.md), decision 14 and section 5 |
