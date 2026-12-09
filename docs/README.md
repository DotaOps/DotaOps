# DotaOps documentation

The map of the documentation. Every page covers one topic and fits on about two screens.

## Start here

| If you want to | Read |
| --- | --- |
| See what the project is | The [README](../README.md), then the [hosted demo](https://dotaops-frontend.vercel.app) |
| Run it yourself | [Run DotaOps locally](tutorials/run-locally.md) |
| Try it as an organizer | [Run a tournament](tutorials/run-a-tournament.md), then [Import a match](tutorials/import-a-match.md) |
| Understand how it is built | [Architecture](architecture/README.md) |
| Learn what one part does | [Features](features/README.md) |
| Know why it is built this way | [Decisions](decisions/README.md) |
| Check that it works | [Evidence](evidence/README.md) |

## Architecture

How the system is put together. Start with the [overview](architecture/README.md).

- [Backend](architecture/backend.md) · [Frontend](architecture/frontend.md) · [Data model](architecture/data-model.md)
- [Authentication](architecture/authentication.md) · [Authorization](architecture/authorization.md)
- [Background jobs](architecture/background-jobs.md) · [API conventions](architecture/api-conventions.md)
- [Deployment](architecture/deployment.md)

## Features

What each part of the application does. Start with the [list](features/README.md).

**Accounts and teams**

- [Accounts and profiles](features/accounts-and-profiles.md) · [Teams](features/teams.md) ·
  [Dashboard](features/dashboard.md)

**Running a tournament**

- [Tournaments](features/tournaments.md) → [Registration and check-in](features/registration-and-check-in.md) →
  [Groups and brackets](features/groups-and-brackets.md) → [Matches and results](features/matches-and-results.md)

**Game data**

- [Match import](features/match-import.md) · [Failures and retries](features/match-import-failures.md) ·
  [Sides of a linked game](features/match-import-sides.md)
- [Stored game data](features/match-import-data.md) · [Import settings](features/match-import-settings.md) ·
  [Hero catalog](features/hero-catalog.md)

**Statistics**

- [Public statistics](features/public-statistics.md) · [Game page](features/game-page.md) ·
  [Player and team analytics](features/player-and-team-analytics.md) ·
  [Draft simulation](features/draft-simulation.md)

**Around the edges**

- [Notifications](features/notifications.md) · [Image uploads](features/image-uploads.md) ·
  [Admin tools](features/admin-tools.md)

## Decisions

Why it is built this way, one page per decision. Start with the [list](decisions/README.md).

- Security: [roles and capabilities](decisions/0001-roles-and-capabilities.md) ·
  [the backend owns all writes](decisions/0003-backend-owns-all-writes.md) ·
  [two sign-in paths](decisions/0004-two-sign-in-paths-one-profile.md) ·
  [audit by trigger](decisions/0015-audit-by-trigger.md)
- Data: [Flyway and plain SQL](decisions/0005-flyway-and-plain-sql.md) ·
  [conflicting changes](decisions/0013-conflicting-changes.md) ·
  [direct image uploads](decisions/0014-direct-image-uploads.md)
- Background work: [import worker](decisions/0006-import-worker.md) ·
  [notification outbox](decisions/0007-notification-outbox.md)
- Analytics: [live SQL](decisions/0002-analytics-on-live-sql.md) ·
  [public scope](decisions/0008-public-statistics-scope.md) ·
  [win probability](decisions/0009-win-probability-model.md) ·
  [replayed season](decisions/0016-replayed-season-as-dataset.md)
- Delivery: [generated API contract](decisions/0010-generated-api-contract.md) ·
  [hosting](decisions/0011-hosting.md) · [technical evaluation](decisions/0012-technical-evaluation.md)

## Doing things

Tutorials, in order:

1. [Run DotaOps locally](tutorials/run-locally.md)
2. [Run a tournament](tutorials/run-a-tournament.md)
3. [Import a match](tutorials/import-a-match.md)

[How-to guides](how-to/README.md), one task each:

- Release: [Deploy a new version](how-to/deploy.md) · [Roll back a release](how-to/roll-back.md) ·
  [Rotate a secret](how-to/rotate-a-secret.md) · [Back up and restore](how-to/back-up-and-restore.md)
- When something breaks: [Respond to an incident](how-to/respond-to-an-incident.md) ·
  [Recover imports](how-to/recover-stuck-imports.md) · [Recover notifications](how-to/recover-notifications.md)
- Run and test: [backend](../backend/README.md) · [frontend](../frontend/README.md) ·
  [local Supabase](../supabase/README.md)
- Load data: [demo seed](backend-demo-seed.md) · [professional season](../tools/replay/README.md)

## Looking things up

- [Glossary](reference/glossary.md): the words these pages use
- [Configuration](reference/configuration.md): every environment variable
- [Reference](reference/README.md): API contracts, analytics definitions, security and operations
- [API index](api/README.md) · [Metric dictionary](analytics-metric-dictionary.md) ·
  [Match lifecycle](match-lifecycle.md)

## Checking the claims

- [Requirements and their proof](evidence/requirements.md): what the system must do, and the test behind each row
- [Testing strategy](evidence/testing-strategy.md) · [Known limits](evidence/limits.md)
- [Evidence](evidence/README.md): the audit, the validation results, the reliability tests, the measurements
- [Records](evidence/README.md#records): plans and the [archive](archive/README.md)

## About these pages

- [Page status](page-status.md): how current each page is, known problems, and what is not written yet
- [Documentation guide](documentation-guide.md): how the documentation is organized and written
- New pages are in English. A few older pages are still in Slovenian; the lists mark them.
