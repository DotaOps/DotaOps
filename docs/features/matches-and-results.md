# Matches and results

How a series is prepared, played and closed.

> Updated 19 December 2026.

## In short

- A **match** is a series between two teams: best of 1, 3 or 5. A **game** is one Dota game inside it.
- The organizer may prepare pairings in advance. **Start tournament** unlocks match actions, game links and results. The organizer enters no per-match dates.
- Games can be linked to real Dota matches. Their data then comes from OpenDota.

## Lifecycle

```mermaid
stateDiagram-v2
  [*] --> scheduled
  scheduled --> live: start
  live --> finished: finish
  scheduled --> cancelled: cancel
  live --> cancelled: cancel
  cancelled --> scheduled: restore scheduled series
  cancelled --> ready: restore unscheduled series
  cancelled --> live: restore started series
```

The status `ready` also exists. It allows the same actions as `scheduled`; the backend never sets it itself.

| Action | Allowed from | Also needs |
| --- | --- | --- |
| Change series length | `scheduled`, `ready`, `live` | BO1, BO3 or BO5 before scoring or linking games |
| Schedule (legacy API) | `scheduled`, `ready` | A time |
| Start | `scheduled`, `ready` | Both teams and, for previously timed matches, a start time that has passed |
| Submit result | Any status except `cancelled` | A valid score |
| Finish | `scheduled`, `ready`, `live` | A valid stored result |
| Cancel | `scheduled`, `ready`, `live` | Both teams for a bracket match, optional reason |
| Restore | `cancelled` | Returns to live if already started, otherwise scheduled or ready |

No action is allowed once the tournament is finished or archived.

## A valid result

- The winner has exactly the wins that the series needs: 1 of 1, 2 of 3, 3 of 5.
- The winner is one of the two teams and matches the score.
- `0:0` and draws are refused.
- The score cannot contradict wins already recorded from imported games.

## Who can do what

| Action | Who |
| --- | --- |
| Manage a match | The tournament's managers, its referees, or an admin |
| Link a game to a series | The same |
| Read a match | Anyone, when the tournament is public |

## What else happens

- **Finishing** moves the winner into the next bracket match. See [Groups and brackets](groups-and-brackets.md).
- **Scheduling** sends a notification to both captains.
- **Correcting** a finished result is allowed, but not when it would change teams in a match that already started.

Every action can carry `expectedUpdatedAt`. If the match changed in the meantime, the answer is
`409 STALE_STATE` and nothing changes.

## Data

| Table | Holds |
| --- | --- |
| `matches` | Teams, status, times, `best_of`, score, winner, round and bracket position |
| `match_slots` | Where each of the two teams comes from |
| `match_games` | One row per game of the series |

## Where to look

| What | Where |
| --- | --- |
| Code | `tournament/service/MatchManagementService.java`, `tournament/domain/MatchAction.java` |
| Endpoints | `/api/organizer/matches/{id}/schedule`, `/start`, `/result`, `/finish`, `/cancel`, `/restore`, `/api/public/matches/{id}` |
| The full table of actions and conflicts | [match-lifecycle.md](../reference/match-lifecycle.md) |
| Tests | `MatchManagementServiceTest`, `MatchManagementIntegrationTest`, `MatchActionConcurrencyIntegrationTest` |

Previous: [Groups and brackets](groups-and-brackets.md). Next: [Match import](match-import.md).

Why it is built this way: [a game is a record of its own inside a series](../decisions/0020-series-and-games.md).
