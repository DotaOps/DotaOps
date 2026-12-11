# 16. The dataset is a replayed professional season, loaded through the real importer

> **Status:** accepted · **Decided:** December 2026, with the analytics plan · **Recorded:** 9 December 2026

## Context

Analytics need games. A thesis project has no league of its own, and a handful of test games cannot show trends,
splits by tournament or benchmarks between players.

## Decision

- The demo and the evaluation use the **2026 professional season**: eight finished tournaments with their real
  series and games, taken from OpenDota.
- The raw payloads are fetched once into a file cache.
- The games are loaded from that cache **through the same importer** that handles a live import.
- The database keeps only where each payload came from, not the payload itself.

## Alternatives

| Option | Why not |
| --- | --- |
| Generated games | Invented numbers prove nothing about correctness on real data |
| Running a real league | The most authentic source, but slow, and it would produce few games |
| A separate loader for the replay | The data would not pass through the production code that the thesis evaluates |

## Consequences

- Every replayed game exercises the production normalizer. A bug in it shows up in the validation.
- A rebuild needs no calls to OpenDota, so it is repeatable.
- The demo shows real team and player names from public tournaments.
- OpenDota has no brackets or groups. The replay derives each stage's format from the results and the season file:
  double and single elimination brackets, round-robin, GSL and Swiss groups. Real group letters are not known, so
  groups are lettered in the order they started unless the season file names them.
- The small fictional demo seed still exists for local development. It is a different dataset.

## Evidence

| What | Where |
| --- | --- |
| The decision | [analytics-data-plan.md](../plans/analytics-data-plan.md), decisions 1 to 7 |
| How to load it | [tools/replay/README.md](../../tools/replay/README.md) |
| What the validation found | [analytics-validation-results.md](../evidence/analytics-validation-results.md) |
| Code | `replay/ReplayLoader.java`, `opendota/service/CachedMatchPayloadSource.java` |
| Tests | `ReplayLoaderIntegrationTest`, `CachedMatchPayloadSourceTest` |
