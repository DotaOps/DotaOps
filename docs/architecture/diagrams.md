# Diagrams

Every diagram of the documentation, by kind. Each one is a Mermaid block inside the page that explains it, so its
source is in the repository and GitHub draws it.

> **Status:** current · **Checked:** 11 December 2026; every diagram listed here is in the page it names

## In short

- 24 diagrams, in the five kinds that a submission must show, plus state diagrams.
- A diagram lives next to the text it belongs to. This page only finds it.
- Mermaid has no use case, activity or deployment diagram of its own. Those three are flowcharts drawn by the same
  rules; each page says so.

## Use case

| Diagram | Page |
| --- | --- |
| Guests, players and captains | [Use cases](use-cases.md#guests-players-and-captains) |
| Organizers, staff and admins | [Use cases](use-cases.md#organizers-staff-and-admins) |

## Sequence

| Diagram | Page |
| --- | --- |
| Sign-in with email | [Authentication](authentication.md#email-sign-in) |
| Sign-in with Steam | [Authentication](authentication.md#steam-sign-in) |
| Uploading an image | [Image uploads](../features/image-uploads.md#the-flow) |
| How a notification travels | [Notifications](../features/notifications.md#how-a-notification-travels) |

## Activity and flow

| Diagram | Page |
| --- | --- |
| A tournament before its first match | [Tournament flow](../features/tournament-flow.md#before-the-first-match) |
| Every match, from schedule to advancement | [Tournament flow](../features/tournament-flow.md#every-match) |
| How members join a team | [Teams](../features/teams.md#how-members-join) |
| How a bracket advances | [Groups and brackets](../features/groups-and-brackets.md#brackets) |

## State

| Diagram | Page |
| --- | --- |
| Tournament status | [Tournaments](../features/tournaments.md) |
| Registration status | [Registration and check-in](../features/registration-and-check-in.md#the-flow) |
| Match status | [Matches and results](../features/matches-and-results.md#lifecycle) |
| Import status | [Match import](../features/match-import.md) |

## Deployment and structure

| Diagram | Page |
| --- | --- |
| Deployment of the hosted demo: hosts, what runs on them, protocols | [Deployment](deployment.md) |
| The system on one page: every part and outside service | [Architecture overview](README.md#the-system-on-one-page) |
| Who trusts whom | [Security overview](security.md#who-trusts-whom) |
| What each role reaches, through the backend and the data API | [Authorization](authorization.md#the-trust-boundary) |
| Monitoring: how the parts connect | [Monitoring](monitoring.md#how-the-parts-connect) |

## Data

| Diagram | Page |
| --- | --- |
| The spine of the data model | [Data model](data-model.md#the-spine) |
| Identity and teams | [Database: identity and teams](../reference/database-identity-and-teams.md#diagram) |
| Tournaments and matches | [Database: tournaments and matches](../reference/database-tournaments-and-matches.md#diagram) |
| Game data | [Database: game data](../reference/database-game-data.md#diagram) |
| Notifications, the audit log and sign-in state | [Database: system tables](../reference/database-system.md#diagram) |

## Rules for a diagram

- It answers one question, and the text above it says which.
- It is checked against the code or the database, and the page's status line says when.
- It stays small: when it needs a second screen, it becomes two diagrams.

The older diagrams, drawn as images at the start of the project, are in the [archive](../archive/README.md).
