# Analytics benchmarks (phase 5: #165)

A benchmark answers "is this number normal or unusual?" by placing one player's value in a named group of
comparable players. This file is the method and the API contract. The principles are in
[analytics-source-and-scope.md](analytics-source-and-scope.md), section 20.2; the cohorts were chosen in
[analytics-data-plan.md](../plans/analytics-data-plan.md), section 5.

## 1. Decisions (4 December 2026)

| Question | Decision |
| --- | --- |
| Percentile method | Mid-rank: players below count fully, players with an equal value (you included) count half. |
| Personal view, several games | Median of the per-game OpenDota percentiles. |
| Minimum samples | 5 games per player, 8 players per cohort. |

Checked on the replayed 2026 season: every tournament and position has 10–24 players with 5 or more games at that
position, so the cohort minimum holds everywhere.

## 2. Two cohorts

| View | Cohort | Source |
| --- | --- | --- |
| Personal (`/api/me/analytics/benchmarks`) | All players on the same hero, as computed by OpenDota when the game was imported. | `match_players.benchmarks`, stored per game by the importer. |
| Team (`/api/teams/{teamId}/benchmarks`) | DotaOps players at the same inferred position, in the same tournament (or in every tournament the caller can read, when no tournament is chosen), in the same time range. | Live SQL over `match_players`, `match_games`, `matches`. |

The two are never mixed: a personal value is never ranked against the DotaOps cohort, and a pro cohort value is never
ranked against OpenDota's (section 20.2: standalone data is not compared with the application cohort).

## 3. Personal benchmarks

**Population.** The same games as the personal snapshot (own player rows with a known outcome, standalone imports
included, cancelled games left out). Team, tournament and time filters are applied before selecting the newest
`window` games with a played-at time and usable benchmarks (`10`, `20` or `50`, default `20`).

**Metrics.** The ten OpenDota keys: `gold_per_min`, `xp_per_min`, `kills_per_min`, `deaths_per_min`,
`assists_per_min`, `last_hits_per_min`, `denies_per_min`, `hero_damage_per_min`, `tower_damage` (a game total in
OpenDota, not per minute), `hero_healing_per_min`.

**Orientation.** OpenDota's `pct` is already "share of players on this hero you did better than" for every key.
For `deaths_per_min` it is inverted at the source (checked on 9,550 stored rows: the correlation between the raw
value and `pct` is −0.94 for deaths and +0.84 for GPM), so a higher percentile means fewer deaths. DotaOps does not
invert it again. (The earlier note in the plan that a higher percentile is worse for deaths was wrong.)

**Per metric:** `games` (games in the window with that key), `percentile` = median of `pct × 100` over those games,
rounded to a whole number, and `medianValue` = median of `raw`. Fewer than 5 games with the key: the percentile is
`null` and the metric state is `INSUFFICIENT_DATA`; the raw median is still returned.

## 4. Team benchmarks (DotaOps cohort)

**Eligible game rows.** Application-linked games (`match_games.match_id` set), game and match not cancelled, a known
winner, exactly ten player rows, a played-at time (`match_games.started_at`, else `matches.started_at`), a duration,
and a position with confidence `medium` or `high` (`low` and missing positions are left out, plan section 5).

**Readable tournaments.** Admin path: the one chosen tournament (`tournamentId` is required, as in Team Analytics;
organizers get `403` since 6 December 2026). Member path: the chosen tournament if it is public or the team played in it; without a tournament, every
public tournament plus every tournament the team played in.

**Cohort member.** One player at one position over the eligible rows in scope, with at least 5 games there. A player
who played two positions is in two cohorts. The value is time-weighted: the stat summed over the games divided by the
minutes played, so a long game counts more than a short one. GPM and XPM use the same rule (gold or XP total over
minutes).

**Metrics.** `gold_per_min`, `xp_per_min`, `kills_per_min`, `deaths_per_min` (lower is better), `assists_per_min`,
`last_hits_per_min`, `hero_damage_per_min`, `tower_damage_per_min`, `lane_efficiency_pct` (mean over parsed games),
`teamfight_participation` (mean over parsed games, as a percentage). A row where the metric is `null` is left out of
that metric only; a player with fewer than 5 games for the metric is not in that metric's cohort.

**Percentile (mid-rank).** For a player with value `v` in a cohort of `N` players (the player included):

```text
B = players whose value is worse than v      (lower, or higher for deaths)
E = players whose value equals v             (the player included)
percentile = round(100 × (B + E / 2) / N)
```

So the best of 10 players shows 95, not 100, and ties share one percentile. Below 8 players the percentile is `null`
and the state is `INSUFFICIENT_DATA`.

**Which players.** Every player who played for the team in the scope (the team recorded on their player row, as in
Team Analytics), at the position where they have the most eligible games for the team. Their cohort value uses all
their eligible games at that position in the scope, for any team.

**Privacy.** The response holds only the team's own players and, per cohort, the size and the median. No other
cohort member's value, name or id is returned.

## 5. API

### `GET /api/me/analytics/benchmarks?window=20`

Optional filters are `teamId`, `tournamentId`, `from` (inclusive) and `to` (exclusive), as on the personal snapshot.

`ROLE_PLAYER` only, like the snapshot.

```json
{
  "data": {
    "asOf": "2026-12-04T20:00:00Z",
    "cohort": "All players on the same hero, as computed by OpenDota at import time",
    "window": 20,
    "gamesInWindow": 20,
    "gamesWithoutBenchmarks": 3,
    "minimumGames": 5,
    "state": "OK",
    "metrics": [
      { "key": "gold_per_min", "games": 20, "percentile": 71, "medianValue": 612.0, "state": "OK" }
    ]
  }
}
```

### `GET /api/teams/{teamId}/benchmarks`

Same access, errors and filters as `GET /api/teams/{teamId}/analytics` (`tournamentId`, `from`, `to`; there is no hero
filter, because a hero-filtered cohort would be too small).

```json
{
  "data": {
    "asOf": "2026-12-04T20:00:00Z",
    "team": { "id": "uuid", "name": "Team Liquid" },
    "scope": { "access": "organizer", "tournamentId": "uuid", "tournamentName": "The International 2026", "from": null, "to": null },
    "cohort": "Players at the same position in The International 2026 with at least 5 games",
    "minimumGames": 5,
    "minimumCohort": 8,
    "players": [
      {
        "profileId": "uuid", "displayName": "Nisha", "position": 2, "games": 21, "currentMember": false,
        "metrics": [
          { "key": "gold_per_min", "value": 655.4, "cohortSize": 16, "cohortMedian": 612.9, "percentile": 72, "state": "OK" }
        ]
      }
    ]
  }
}
```

States per metric: `OK`, `INSUFFICIENT_DATA` (player under 5 games or cohort under 8; `percentile` is `null`).
A player under 5 games at every position is not listed. An empty `players` list means no player reached the minimum.

## 6. UI

Percentiles are whole numbers with the cohort named next to them ("better than 72% of mids at TI 2026, 16 players").
Below the minimum the UI says "Not enough data" and shows no percentile. The player's own value, the cohort median and
the percentile are shown as three separate numbers.
