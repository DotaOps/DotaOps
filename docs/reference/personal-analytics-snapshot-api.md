# Personal analytics snapshot and recent form (phase 3: #163, #164)

Two read-only endpoints for the signed-in player's own analytics. They replace the overview's dependent
`Promise.all` of `/api/me/analytics` sub-requests. The canonical rules are in
[analytics-source-and-scope.md](analytics-source-and-scope.md) (sections 4, 5, 15–18); this file is the API
contract that the backend and the frontend build against.

## Common rules

- **Access.** `ROLE_PLAYER` only (`SecurityConfig`). The profile is always the signed-in actor's. A `profileId` or
  `profile_id` query parameter is accepted only when it equals the actor's profile; any other value is `403`.
- **Filters.** The shared `AnalyticsScopeRequest` parameters: `from`, `to` (ISO-8601 instants, half-open
  `[from, to)`, `from >= to` is `400`), `heroId`/`hero_id`, `teamId`/`team_id`, `tournamentId`/`tournament_id`.
  `limit` is ignored.
- **Population ("eligible games").** Detailed imports contribute one row per game (`match_games.id`) in which the actor's profile has a
  `match_players` row (exact `profile_id`), with a known outcome (see **Wins**), in a game whose `match_games`
  and `matches` status is not `cancelled`. Both kinds count:
  - **application-linked:** `match_games.match_id` is set and leads to a tournament;
  - **standalone:** `match_games.match_id` is null (imported with "Import my recent matches" or by an admin).
  [Personal history](../features/match-import.md#personal-history) also contributes standalone games for the
  currently linked account. A detailed player row takes precedence over a summary for the same Dota match ID.
  History-only rows use the player's side and the Radiant result for wins, and the reported start time for ordering.
  They have a `dotaMatchId`, a null `matchGameId` and `parsed=false`.
  A team or tournament filter excludes standalone games. A hero filter uses the internal `hero_id`.
- **Played-at time.** `match_games.started_at`, falling back to `matches.started_at` for linked games only. Never a
  created, import or scheduled time. Games without it are left out of time-filtered queries, recent form and
  ordering, and are counted in `coverage.excluded.missingPlayedAt`.
- **Wins.** For an application-linked game, the same rule as the other analytics: the game's `winner_team_id`
  against the player's team, unknown while the game has no winner. For a standalone game (no app teams, no
  `winner_team_id`) and a player without a local team, `match_players.is_winner`. `games = wins + losses` always.
- **States.** `state` is one of:
  - `EMPTY`: 0 eligible games;
  - `INSUFFICIENT_DATA`: fewer than `minimumSample` (5) eligible games; raw numbers are still returned;
  - `PARTIAL`: enough games, but some rows were excluded (`coverage.excluded` total > 0) or imports are still
    pending;
  - `OK`.
- **Same snapshot.** Every number in one response comes from the same population and the same `asOf`.
- **Numbers.** Rates are percentages with two decimals (`59.52`). Averages have two decimals. A value that cannot
  be computed is `null`, never `0`.
- **Errors.** `400` invalid filter, `401` signed out, `403` not a player or another profile. The body is the
  standard `ApiErrorResponse`.

## `GET /api/me/analytics/snapshot`

```json
{
  "data": {
    "asOf": "2026-12-04T17:00:00Z",
    "filters": { "from": null, "to": null, "heroId": null, "teamId": null, "tournamentId": null },
    "state": "PARTIAL",
    "minimumSample": 5,
    "coverage": {
      "eligibleGames": 42,
      "applicationLinkedGames": 30,
      "standaloneGames": 12,
      "parsedGames": 35,
      "unparsedGames": 7,
      "excluded": { "unknownOutcome": 1, "missingPlayedAt": 0, "missingHero": 2 },
      "imports": { "pending": 3, "failed": 1 }
    },
    "summary": {
      "games": 42, "wins": 25, "losses": 17, "winRate": 59.52,
      "avgKills": 7.31, "avgDeaths": 4.12, "avgAssists": 11.02, "kda": 4.45,
      "avgGpm": 512.4, "avgXpm": 598.1, "avgHeroDamage": 21544.2
    },
    "heroes": [
      {
        "heroId": "uuid", "dotaHeroId": 1, "name": "Anti-Mage", "iconUrl": "https://…",
        "games": 6, "wins": 4, "losses": 2, "winRate": 66.67, "kda": 5.1
      }
    ],
    "timeContext": { "firstPlayedAt": "2026-05-13T10:02:00Z", "lastPlayedAt": "2026-12-03T21:40:00Z" },
    "recentMatches": [
      {
        "matchGameId": "uuid", "dotaMatchId": "8960991322", "playedAt": "2026-12-03T21:40:00Z",
        "context": "standalone", "tournamentName": null, "teamName": null,
        "heroId": "uuid", "heroName": "Anti-Mage", "heroIconUrl": "https://…",
        "side": "RADIANT", "won": true, "kills": 9, "deaths": 2, "assists": 7,
        "gpm": 640, "xpm": 702, "durationSeconds": 2140, "parsed": true
      }
    ]
  }
}
```

- `coverage.eligibleGames` equals `summary.games` and `applicationLinkedGames + standaloneGames`.
- `parsedGames` counts eligible games with `match_games.opendota_parse_version` set.
- `excluded.unknownOutcome`: the actor's games whose outcome is not known yet. `missingPlayedAt`: eligible games without a
  played-at time (still in `summary`, not in `recentMatches` or `timeContext`). `missingHero`: eligible games
  without an internal `hero_id` (in `summary`, not in `heroes`).
- `imports`: the actor's own imports (the same set as `GET /api/me/match-imports`) that are `queued`/`processing`
  (`pending`) or `error` (`failed`). They are not games yet; they only explain why data may be missing.
- `heroes`: at most 10, by games descending, then win rate, then name.
- `recentMatches`: at most 20, newest `playedAt` first. `context` is `application` or `standalone`. `side` is
  `RADIANT` or `DIRE` (`null` if unknown). For an empty state, `summary` numbers are `0` games with `null`
  averages and rates, and the lists are empty.

## `GET /api/me/analytics/form`

```json
{
  "data": {
    "asOf": "2026-12-04T17:00:00Z",
    "filters": { "from": null, "to": null, "heroId": null, "teamId": null, "tournamentId": null },
    "state": "OK",
    "minimumSample": 5,
    "totalGames": 42,
    "windows": [
      {
        "size": 5,
        "current": {
          "games": 5, "wins": 3, "losses": 2, "winRate": 60.0, "kda": 4.8,
          "avgGpm": 530.2, "avgXpm": 610.0,
          "firstPlayedAt": "2026-12-01T18:00:00Z", "lastPlayedAt": "2026-12-03T21:40:00Z",
          "results": ["W", "L", "W", "W", "L"]
        },
        "previous": { "games": 5, "wins": 2, "losses": 3, "winRate": 40.0, "kda": 3.9,
                      "avgGpm": 498.0, "avgXpm": 580.4,
                      "firstPlayedAt": "…", "lastPlayedAt": "…", "results": ["L", "W", "L", "W", "L"] },
        "complete": true,
        "comparable": true
      }
    ],
    "splits": {
      "side": [
        { "key": "RADIANT", "games": 20, "wins": 12, "losses": 8, "winRate": 60.0, "kda": 4.6, "insufficient": false },
        { "key": "DIRE", "games": 21, "wins": 12, "losses": 9, "winRate": 57.14, "kda": 4.3, "insufficient": false }
      ],
      "sideUnknownGames": 1,
      "context": [
        { "key": "application", "games": 30, "wins": 18, "losses": 12, "winRate": 60.0, "kda": 4.5, "insufficient": false },
        { "key": "standalone", "games": 12, "wins": 7, "losses": 5, "winRate": 58.33, "kda": 4.3, "insufficient": false }
      ]
    }
  }
}
```

- `windows` always has sizes 5, 10 and 20, in that order. Only games with a played-at time are ordered into
  windows; ties are broken by `match_games.id`.
- `current` holds the newest `min(size, available)` games; `previous` the next `size` older games, with no overlap.
  `results` is newest first.
- `complete`: `current.games == size`. `comparable`: `complete` and `previous.games == size`. The UI shows a
  change between windows only when `comparable` is true. A window with 0 games has `null` rates, averages and
  times.
- `totalGames` counts the same population as the snapshot's `summary.games` (including games without a played-at
  time). The side split sums to `totalGames - sideUnknownGames`; the context split sums to `totalGames`.
- A split row is `insufficient` when its `games` is below `minimumSample`. Rows are always present, even with 0
  games.
- `state` follows the common rules, computed on `totalGames`.
