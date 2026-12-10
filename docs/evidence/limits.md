# Known limits

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113` and the open GitHub issues

What DotaOps does not do, where its results must be read with care, and what is still open. Each row links to the
page with the detail.

## In short

- DotaOps is a demo deployment of a thesis project. No release is tagged.
- Its statistics are only as complete as OpenDota's data for each game.
- Nine issues are open; three of them are screens that were planned and not built.

## Data

| Limit | Consequence | Detail |
| --- | --- | --- |
| All game data comes from OpenDota | When OpenDota is down or rate limited, imports wait and retry | [Import failures](../features/match-import-failures.md) |
| Advanced data exists only for parsed games | An old game that OpenDota never parsed keeps empty advanced columns | [Match import](../features/match-import.md) |
| DotaOps does not find games by itself | Every import starts with a request of an organizer or a player | [Match import](../features/match-import.md) |
| The series store earned gold, not net worth | The gold graph never falls when a hero dies or spends | [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) |
| Item, ability and patch names are refreshed only at startup | An item or ability added between two patches shows as unknown until a sync after the next patch | [Hero catalog](../features/hero-catalog.md) |
| An imported player is matched to a profile through the Steam account | A player without a linked account appears as "Unlinked player" | [Stored data](../features/match-import-data.md) |

## Models

| Limit | Consequence | Detail |
| --- | --- | --- |
| The win probability model learned from 905 professional games | For amateur tournaments the line is a rough guide | [analytics-win-probability.md](../reference/analytics-win-probability.md), section 8 |
| The model has few inputs: no draft, items or buybacks | It reacts to gold, experience and objectives only | Same page |
| The draft model learned from public games of 2015 and can score 6.7 % of the stored professional drafts | Its number is an illustration, newer heroes get no estimate, and the demo does not show it | [Draft model](../features/draft-model.md) |

## Product

| Limit | Consequence | Detail |
| --- | --- | --- |
| An organizer cannot also play | One person who does both needs two accounts | [Roles and capabilities](../decisions/0001-roles-and-capabilities.md) |
| No double-elimination format | The formats are a bracket, one group, or groups and a bracket | [Tournaments](../features/tournaments.md) |
| No admin console | An admin has the audit page; other admin actions are API calls | [Admin tools](../features/admin-tools.md) |
| The planned operations overview for organizers is not built | The analytics page shows organizers an older staff view | Issue "33. Implementiraj Organizer Analytics V1" |
| Users cannot choose notification channels or events | A linked Discord account and an email address each get every event | [notifications.md](../reference/notifications.md) |
| Notification texts are Slovenian; the interface is English | A message mixes two languages for an English reader | [notifications.md](../reference/notifications.md) |
| With Resend's test sender, email reaches only the Resend account's own address | Email to other people needs a verified sender domain | [notifications.md](../reference/notifications.md) |

## Operations

| Limit | Consequence | Detail |
| --- | --- | --- |
| The hosted backend runs on a free plan that sleeps | A database job pings it; the first request after a sleep is slow | [Hosting](../decisions/0011-hosting.md) |
| The hosted database is limited to 500 MB | The demo stores games without their raw payload | [hosted-demo.md](../how-to/hosted-demo.md) |
| No scheduled backup is set up in the repository | A backup is a manual step | [Back up and restore](../how-to/back-up-and-restore.md) |
| Migrations only go forward | A release with a migration is rolled back by a new migration | [Roll back a release](../how-to/roll-back.md) |
| Rollback and secret rotation were never rehearsed | Both guides are drafts | [How-to guides](../how-to/README.md) |
| A message can be delivered twice | Exactly-once delivery is not possible with an outside provider | [notifications.md](../reference/notifications.md), "Limits" |

## Evaluation

| Limit | Consequence | Detail |
| --- | --- | --- |
| The evaluation is technical | There is no study with users | [Technical evaluation](../decisions/0012-technical-evaluation.md) |
| Load was measured on one instance with generated data | The numbers say nothing about real traffic | [query-budget.md](../reference/query-budget.md) |
| No test calls the real providers | A change on their side shows up only in use | [Testing strategy](testing-strategy.md) |

## Open issues

The issues open on GitHub on 9 December 2026, by title:

- "09. Odpravi high production dependency ranljivosti"
- "21. Dodaj OpenDota data-quality diagnostiko"
- "33. Implementiraj Organizer Analytics V1"
- "36. Implementiraj Notification Inbox in admin diagnostiko" (the inbox exists; the admin view does not)
- "40. Implementiraj Operational Admin Console"
- "48. Dokončaj tehnično dokumentacijo in arhitekturne diagrame"
- "49. Pripravi čist DotaOps demo release"
- "50. Izvedi DotaOps Beta release"
- "51. Izvedi DotaOps Production 1.0 release"

The order of work is in [open-issues-plan.md](../plans/open-issues-plan.md).

## How this page was built

Each row repeats a limit that a linked page states or that the code shows. The issue list was read from GitHub.
The Slovenian security model has its own list of gaps (section 15); its rows were not checked for this page.
