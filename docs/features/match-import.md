# Match import

How a Dota 2 game gets from OpenDota into the tables that the statistics read.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- DotaOps does not record games. The data comes from OpenDota, a third-party service.
- **Import full history** fetches personal stats directly. Detailed match imports use the queue.
- One background worker fetches, checks and stores each game, and retries when OpenDota fails.

## Personal history

On **Analytics → Insights**, choose **Import full history** with a linked Steam account.
`POST /api/me/match-imports/history` reads all public games OpenDota lists for the signed-in player,
including non-standard modes. It stores one private row per profile, account and Dota match in
`personal_match_history`. Repeating the import updates those rows. The response counts usable games
and entries skipped because the match ID, side, result or KDA was missing or invalid.

The summary, form, hero statistics and personal Insights use this history immediately. A detailed
player row for the same game takes precedence. Selecting a team or tournament excludes personal history.
Use **Import my recent matches** for detailed games and replay metrics from the latest 50 matches.

**Me → Your imports** lists saved games across all filters. `GET /api/me/analytics/history?page=0`
returns `page`, `size` (20), `total`, `withDetails` and `games` in the same format as the snapshot's
`recentMatches`. Pages start at zero. Only the current player can read this list. It counts games with
a known outcome and a Dota match ID once, puts undated games last and links only games with a detail page.
**Your imports** also checks the most recent 100 detail jobs. Pending and failed requests appear beside
the corresponding saved game or above the list if the game is absent from the current page. Completed
details link from the saved game itself. Repeating a full import updates the saved games without
scheduling replay jobs.

## The states of a detailed import

An import is one row of `match_imports` for each Dota match id.

```mermaid
stateDiagram-v2
    [*] --> queued: a request queues the game
    queued --> processing: the worker claims it
    processing --> ready: the game is stored
    processing --> queued: temporary failure, or OpenDota is still parsing
    processing --> error: permanent failure, or no attempts left
    error --> queued: retry
    ready --> queued: retry
```

Every change of status adds a row to `match_import_events`, the readable history of the import.

## Who queues an import

| Way | Request | Who may |
| --- | --- | --- |
| One game on its own | `POST /api/match-imports` | An admin |
| A game of a tournament series | `POST /api/organizer/matches/{matchId}/games` | The tournament's manager or referee, or an admin |
| Several games of a series | `POST /api/organizer/matches/{matchId}/games/series` | The same |
| "Import my recent matches" | `POST /api/me/match-imports/recent` | A player with a linked Steam account |
| Retry | `POST /api/match-imports/{id}/retry` | An admin, or the tournament's manager |

Queueing the same game twice is safe: the existing row is returned, or queued again if it had failed.

## What the worker does

1. **Claim** the oldest due import, with a lease, so no other instance takes it.
2. **Fetch** the game from OpenDota.
3. **Wait for the parse** if the game is recent and OpenDota has only basic data so far.
4. **Normalize**: check the payload and turn it into rows. A missing value becomes `null`, never zero.
5. **Decide the sides** if the game belongs to a series.
6. **Store** the game, its player rows and the advanced data in one transaction.

## Following an import

```http
GET /api/match-imports/{id}
GET /api/match-imports/by-match/{dotaMatchId}
GET /api/match-imports/{id}/events
GET /api/me/match-imports
```

An import that the caller may not read answers `404`, so an id never confirms that an import exists.

## What it does not do

- It does not look for new games. Every import starts with a request.
- It does not get advanced data for an old game that OpenDota never parsed.
- It has no screen for data-quality problems yet (open issue "21. Dodaj OpenDota data-quality diagnostiko").

## More on this part

| Page | It answers |
| --- | --- |
| [Failures and retries](match-import-failures.md) | What happens when a step fails? |
| [Sides of a linked game](match-import-sides.md) | Which team played Radiant? |
| [Stored game data](match-import-data.md) | Which tables does an import fill? |
| [Import settings](match-import-settings.md) | Which settings change the worker? |
| [Hero catalog](hero-catalog.md) | Where do hero names come from? |

## Where to look

| What | Where |
| --- | --- |
| Worker | `opendota/service/MatchImportWorker.java`, `MatchImportProcessor.java` |
| Queue statements | `opendota/repository/MatchImportRepository.java` |
| Endpoints | `opendota/web/MatchImportController.java`, `LinkedMatchImportController.java`, `MeMatchImportController.java` |
| Tests | `MatchImportProcessorTest`, `MatchImportServiceTest`, `MatchImportRepositoryIntegrationTest`, `LinkedMatchImportIntegrationTest`, `OwnMatchImportIntegrationTest` |

Related: [Background jobs](../architecture/background-jobs.md),
[Imports run in a background worker](../decisions/0006-import-worker.md),
[tools/replay/README.md](../../tools/replay/README.md) for loading a professional season.

Try it: [Import a match](../tutorials/import-a-match.md).
