# Tournaments

How an organizer creates a tournament and takes it from a draft to a finished event.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- An organizer creates a tournament as a draft, publishes it, starts it and finishes it.
- The format decides which stages exist: groups, a playoff bracket, or both.
- Settings hides the form for adding staff. Managers can still review and revoke existing staff access.

## Lifecycle

```mermaid
stateDiagram-v2
  [*] --> draft: create
  draft --> published: publish
  published --> live: start
  live --> finished: finish
  finished --> archived: archive
```

A tournament can be archived from any earlier status too.

The status `registration` also exists. It behaves like `published`: both are public and both accept registrations.

| Step | Needs |
| --- | --- |
| Publish | A title, a slug, a start time, valid dates and valid settings |
| Start | The start time has arrived, enough teams are approved, each lineup has unique playing positions and the organizer has confirmed attendance if required |
| Finish | A completed playoff final, or completed round-robin fixtures; no match still open |

## Formats

| Format | Stages |
| --- | --- |
| `single_elimination` | Playoff bracket, also used for older `best_of_three_playoff` events |
| `groups_playoff` | Each group has an upper bracket for first place and a lower bracket for second. Both qualify for single elimination. |
| `round_robin` | One group; its standings are the final result |

## Settings

| Setting | Values | Default |
| --- | --- | --- |
| `maxTeams` | 2 to 128 | 8 |
| `minTeams` | 1 to `maxTeams` | 2 |
| `teamSize` | 1, 3 or 5 | 5 |
| `bestOf` | 1, 3 or 5 | 1 |
| `checkInEnabled` | on or off | off |
| `allowSubstitutes` | on or off | on |

## Rules

- Registration must close before the start. Check-in opens after registration closes and ends before the start.
- A draft or archived tournament is not visible to the public.
- An archived tournament cannot be changed.
- Every action first locks the tournament's row, so two organizers cannot change it at the same moment.

## Who can do what

| Action | Who |
| --- | --- |
| Create a tournament | An organizer or admin |
| Manage it | Its owner, its staff with the role `organizer`, or an admin |
| Manage staff through the API | A manager of the tournament |
| Read it | Anyone, once it is public |

## Where to look

| What | Where |
| --- | --- |
| Code | `tournament/service/TournamentService.java`, `TournamentStaffService.java` |
| Endpoints | `/api/organizer/tournaments/...`, `/api/public/tournaments/...` |
| Pages | `/organizator`, `/turnirji`, `/turnirji/[slug]` |
| Data | `tournaments`, `tournament_staff` |
| Tests | `TournamentServiceTest`, `TournamentStaffServiceTest`, `PublicTournamentLifecycleDatabaseIntegrationTest`, Cypress `organizer-smoke.cy.ts` |

Next: [Registration and check-in](registration-and-check-in.md), [Groups and brackets](groups-and-brackets.md),
[Matches and results](matches-and-results.md).

Try it: [Run a tournament](../tutorials/run-a-tournament.md).
