# Own game page API

The game page of a game the signed-in player played in, their imported games outside a tournament included.

> **Status:** current · **Verified:** 11 December 2026 against the working tree of `dev/bizzo` at `e12cf6a`

## In short

- `GET /api/me/analytics/games/{dotaMatchId}` returns the body of the public game page
  ([public-analytics-api.md](public-analytics-api.md) §12) for one game of the player.
- The page is `/analitika/igre/[dotaMatchId]`. Recent matches and Your imports on the Me tab link to it.
- The public rule does not change: a game outside a public tournament still has no public page
  ([decision 8](../decisions/0008-public-statistics-scope.md)).

## Request

| Part | Value |
| --- | --- |
| Path | `/api/me/analytics/games/{dotaMatchId}`, `dotaMatchId` is 1 to 20 digits |
| Access | `ROLE_PLAYER` (`SecurityConfig`). The profile is always the signed-in player's |
| Caching | None. The public page's `Cache-Control: public` is not set |

## Which games open

A game opens when all of these hold:

- the player's profile has a `match_players` row in it (exact `profile_id`);
- the game is not `cancelled`, and neither is its series when it has one.

Standalone games ("Import my recent matches", replay uploads) and tournament games open alike, public or not. The
outcome does not have to be known.

## How the body differs from the public game page

| Field | Own game page |
| --- | --- |
| `players[].player` | Set only on the player's own rows. Every other row is `null`, also for players with a DotaOps profile |
| `players[].won` | For a row without a team, `match_players.is_winner`: the personal analytics rule ([personal-analytics-snapshot-api.md](personal-analytics-snapshot-api.md), Wins) |
| `tournament`, `series` | Set only when the game is also public; otherwise `null` |
| `radiant.team.slug`, `dire.team.slug` | `null` when the game is not public, so the page links to no team page |

Everything else follows the public game page: `state`, the timeline with the win probability line, laning, builds,
and the hero averages at minute 10, which come from public games only.

## Answers

| Status | When |
| --- | --- |
| `200` | The game opens |
| `400` | `dotaMatchId` is not 1 to 20 digits |
| `401` | No sign-in |
| `403` | Signed in with another role than player |
| `404` | The game does not exist, the player has no row in it, or it is cancelled. The three cannot be told apart |

## The page

| Case | What `/analitika/igre/[dotaMatchId]` does |
| --- | --- |
| The game is public (`tournament` is set) | Sends the player to `/stats/matches/[dotaMatchId]` |
| Any other game of the player | Shows the game page with "Your game" in place of the tournament and a note that only the player sees it. Other rows read "Player", nothing links to a player page, and a game outside a series has no game number |
| `404` | "This isn't one of your games, or it doesn't exist." |
| A visitor, or another role | Asks to log in, or says the page is for player accounts |

## Where to look

| What | Where |
| --- | --- |
| Code | `analytics/repository/PublicGamesRepository.java` (`findOwnGame`), `analytics/service/OwnGameService.java`, `MePersonalAnalyticsController.java` |
| Frontend | `frontend/src/app/analitika/igre/[dotaMatchId]/`, `frontend/src/components/analytics/personal/own-game-page.tsx`, `frontend/src/lib/own-game-data.ts` |
| Tests | `PublicGamesIntegrationTest` (`ownGamePage...`), the `/api/me/analytics/games/{dotaMatchId}` line of `query-budget.json` |
