# Team Analytics V1 (phase 4: #169)

One read-only endpoint for one team's analytics. The canonical rules are in
[analytics-source-and-scope.md](analytics-source-and-scope.md) (sections 9, 15–18); this file is the API contract that
the backend and the frontend build against.

## `GET /api/teams/{teamId}/analytics`

### Access

- **Member path** (`ROLE_PLAYER`): the actor must be an active member (`team_members.is_active`) or the captain of
  `teamId`. Any other player gets `403`. Captaincy gives no rights to other teams.
- **Admin path** (`ROLE_ADMIN`): `tournamentId` is required (`400` without it), and the numbers are limited to that
  tournament. The response keeps the access label `organizer` from when organizers had this path.
- **Organizers** (`ROLE_ORGANIZER`) get `403` since 6 December 2026: they run tournaments and get no analytics, not
  even for a tournament they manage.
- Signed out is `401`; an unknown team is `404`; an unknown tournament on the admin path is `404`.

### Filters

`from`, `to` (ISO-8601 instants, half-open `[from, to)`, `from >= to` is `400`), `tournamentId`/`tournament_id`,
`heroId`/`hero_id` (games in which one of the team's players picked that hero). There is no `profileId` filter in V1.

### Population

- One row per game (`match_games.id`) that is **application-linked** (`match_games.match_id` set), not `cancelled`
  (game or match), and has at least one `match_players` row with `team_id = teamId`. Standalone games never count, even
  when a player row carries the team id.
- **Historical roster.** A player counts for the team recorded on their player row in that game. A later roster change
  (a player leaves, joins another team) does not move past games. `players[].currentMember` only marks who is on the
  team today (active member or captain).
- **Game result:** `match_games.winner_team_id` against the team; unknown while the game has no winner (counted in
  `coverage.unknownOutcome`, left out of the numbers).
- **Series result:** the parent match's `winner_team_id`, only when the match is `finished` with a winner; otherwise
  the series is `UNDECIDED` and is not in the series record. Game counts are never used as a series result.
- **Played-at time:** `match_games.started_at`, falling back to `matches.started_at`. Games without it are left out
  of time-filtered queries and of `form`, and counted in `coverage.missingPlayedAt`.
- **Complete games only (#170):** a decided game counts only with all ten player rows. A game with fewer (an
  incomplete import) is left out of every number and counted in `coverage.incompleteGames`. Public team analytics
  and team compare use the same rule; the personal snapshot does not, because the player's own row is complete.

### Response

```json
{
  "data": {
    "asOf": "2026-12-04T17:00:00Z",
    "team": { "id": "uuid", "name": "Team Liquid", "tag": "TL", "logoUrl": null },
    "scope": { "access": "organizer", "tournamentId": "uuid", "from": null, "to": null, "heroId": null },
    "state": "OK",
    "minimumSample": 5,
    "coverage": { "games": 21, "series": 8, "unknownOutcome": 0, "missingPlayedAt": 0, "unlinkedPlayerRows": 0, "incompleteGames": 0 },
    "summary": {
      "games": 21, "wins": 11, "losses": 10, "winRate": 52.38,
      "seriesPlayed": 8, "seriesWon": 5, "seriesLost": 3, "seriesWinRate": 62.5,
      "avgDurationSeconds": 2634, "avgTeamKills": 28.76, "avgTeamDeaths": 25.1
    },
    "form": { "games": 10, "wins": 4, "losses": 6, "winRate": 40.0, "results": ["L", "L", "W", "W", "L", "L", "L", "W", "W", "L"] },
    "series": [
      {
        "matchId": "uuid", "tournamentId": "uuid", "tournamentName": "The International 2026", "roundName": "Playoffs",
        "opponentId": "uuid", "opponentName": "Team Spirit", "playedAt": "2026-08-22T04:12:00Z", "bestOf": 3,
        "gamesInScope": 2, "gamesWon": 0, "scoreFor": 0, "scoreAgainst": 2, "result": "LOST"
      }
    ],
    "heroPool": [
      { "heroId": "uuid", "dotaHeroId": 123, "name": "Hoodwink", "iconUrl": "https://…", "games": 10, "wins": 7, "losses": 3, "winRate": 70.0, "players": 1 }
    ],
    "players": [
      {
        "profileId": "uuid", "displayName": "Nisha", "currentMember": false, "games": 21, "wins": 11, "losses": 10,
        "winRate": 52.38, "kda": 4.97, "avgGpm": 632.1, "avgXpm": 806.4, "heroes": 9,
        "firstPlayedAt": "2026-08-13T07:57:00Z", "lastPlayedAt": "2026-08-22T04:12:00Z"
      }
    ],
    "tournaments": [
      { "tournamentId": "uuid", "tournamentName": "The International 2026", "games": 21, "wins": 11, "losses": 10, "winRate": 52.38, "seriesPlayed": 8, "seriesWon": 5 }
    ]
  }
}
```

- `summary.games = wins + losses = coverage.games`. Rates are percentages with two decimals; a value that cannot be
  computed is `null`, never `0`.
- `form`: the newest 10 games with a played-at time, newest first.
- `series`: at most 20, newest first. `gamesInScope` and `gamesWon` count the series' games inside the filters;
  `scoreFor`/`scoreAgainst` are the match score.
- `heroPool`: at most 20, by games, then win rate, then name. `players` is how many different players picked the hero.
- `players`: everyone with a linked profile who played for the team in these games, by games. Player rows without a
  profile are counted in `coverage.unlinkedPlayerRows`.
- `tournaments`: one row per tournament, newest first.
- `state`: `EMPTY` (0 games), `INSUFFICIENT_DATA` (fewer than 5), `PARTIAL` (unknown results, missing played-at
  times or incomplete games), otherwise `OK`.
