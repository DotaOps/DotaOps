# Import a match

In about 10 minutes you will link a real Dota 2 game to a match of your tournament, watch the import worker bring
it in, and open its game page.

> **Status:** current · **Verified:** 9 December 2026 on a local stack, on the code at `f24a113`

## Before you start

- Finish [Run a tournament](run-a-tournament.md). You need Tutorial Cup with its final played.
- The backend must reach `api.opendota.com`. No key is needed.
- Sign in as `demo.organizer@dotaops.local`.

The demo teams never played a real game. So you will link a professional game to the final: game 5 of the grand
final of The International 2026, with the match ID `8960991322`. The numbers on the page will be real; the team
names will be the demo teams.

## 1. Link the game

1. Select **Organizer**, then **Tutorial Cup**, then the **Matches** tab.
2. Select the final to open it.
3. Under **Games**, enter `8960991322` in the field **Dota match ID**.
4. Leave "Sides: detect automatically" and select **Link game**.

The game appears as "Game 1" with the mark **Queued**, then **Importing…**. Your request has ended before the
work started: the import worker looks for queued imports every 5 seconds.

## 2. Tell it who played Radiant

After a few seconds, the mark changes to **Failed**:

![The import asks which team played Radiant](../screenshots/tutorials/import-a-match-sides.jpg)

This is expected here. A tournament match knows its two teams, and a Dota game knows Radiant and Dire. The import
connects them through team ids or through the players' Steam accounts, and the demo teams have neither.

Select **Alpine Aegis**. In the real game Dire won, and Ljubljana Wardens won your final, so Alpine Aegis must be
Radiant.

## 3. Watch it finish

The mark goes back to **Queued**, and a few seconds later to **Imported**:

![The imported game under the final](../screenshots/tutorials/import-a-match-imported.jpg)

The line under it reads "Radiant Alpine Aegis · Dire Ljubljana Wardens (picked by an organizer) · Ljubljana Wardens
won · 64:22".

## 4. Open the game page

Open <http://localhost:3000/stats/matches/8960991322>.

![The game page of the imported game](../screenshots/tutorials/import-a-match-game-page.jpg)

The page shows the draft in order, the scoreboard, the timeline with the win probability line, laning, builds and
vision. You are signed in, but that is not needed: the tournament is public, so its games are too.

One thing looks unfinished, and it is correct for this setup:

| What you see | Why |
| --- | --- |
| "Unlinked player" for all ten players | No profile in your database has the Steam account of a professional player |

If you see "?" in place of items and "Patch id 60", the backend could not reach OpenDota when it started, so the item
and patch lists are still empty. Restart the backend and the lists are filled.

## What you have now

One real game in your database, brought in by the same code that loads the season of the hosted demo.

| Where | What |
| --- | --- |
| `match_imports` | 1 row with the status `ready`, after one attempt |
| `match_import_events` | 6 rows: queued, processing, error, queued, processing, ready |
| `match_games` | 1 row; `side_source` is `organizer` |
| `match_players` | 10 rows, each with a team and without a profile |
| `match_game_draft`, `match_game_objectives` | 24 picks and bans, 27 objectives |
| `match_player_timelines` | 10 rows of per-minute series |

Where to go next:

- [Match import](../features/match-import.md) explains the queue and the worker.
- [Failures and retries](../features/match-import-failures.md) and
  [Sides of a linked game](../features/match-import-sides.md) explain what you saw in step 2.
- [Game page](../features/game-page.md) explains each section of the page.
- [tools/replay/README.md](../../tools/replay/README.md) loads the whole season, with items and patches.

### The other way to import

A player can queue their own recent games: **Analytics**, then **Import my recent matches**. It needs a profile
with a linked Steam account, which the demo accounts do not have. This tutorial does not cover it.

## If it fails

| What you see | Cause | What to do |
| --- | --- | --- |
| The mark stays **Queued** for more than a minute | The import worker is off, or the backend is not running | Check the backend's terminal. Remove `DOTAOPS_IMPORT_WORKER_ENABLED=false` from `.env` if it is there |
| "OpenDota has no game with this match ID." | The match ID is mistyped | Select **Unlink** and link `8960991322` |
| "OpenDota is temporarily unavailable." or "OpenDota is limiting requests right now." | OpenDota did not answer in time | The worker retries by itself. After a few minutes, select **Retry** |
| "The teams in this OpenDota game don't fit this series or the sides that were picked." | The pick contradicts what the game says | Check the match ID, or pick the other side |
| The game page answers "not found" | The tournament is not public | Publish the tournament |

## How this page was checked

The steps were run in the browser on 9 December 2026, on Windows 11, right after the run of
[Run a tournament](run-a-tournament.md), with the backend calling the real OpenDota service.

- The rows of "What you have now" were read from the database after the run.
- No row of "If it fails" was reproduced. They come from the code and from
  [Failures and retries](../features/match-import-failures.md).
- The player's own import was not run.
