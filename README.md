# DotaOps

DotaOps is a web app for running Dota 2 tournaments (teams, registrations, brackets, results) and for analyzing the
games played in them with data from OpenDota.

![A game page of the hosted demo: the series header, the score and the draft](docs/screenshots/readme/game-page.jpg)

**Live demo:** <https://dotaops-frontend.vercel.app> · **API health:** <https://dotaops.onrender.com/api/health>

The frontend is Next.js, the backend is Spring Boot, and the data lives in Supabase PostgreSQL. DotaOps is a diploma
thesis project at UM FERI; see [About the project](docs/about.md).

The rest of this page is the map of the documentation. Every page covers one topic and fits on about two screens.

## Start here

| If you want to | Read |
| --- | --- |
| See it running | The [hosted demo](https://dotaops-frontend.vercel.app) |
| Run it yourself | [Run DotaOps locally](docs/tutorials/run-locally.md) |
| Try it as an organizer | [Run a tournament](docs/tutorials/run-a-tournament.md), then [Import a match](docs/tutorials/import-a-match.md) |
| Understand how it is built | [Architecture](docs/architecture/README.md) |
| Learn what one part does | [Features](docs/features/README.md) |
| Know why it is built this way | [Decisions](docs/decisions/README.md) |
| Check that it works | [Evaluation results](docs/evidence/evaluation-results.md), then [Evidence](docs/evidence/README.md) |

## Architecture

How the system is put together. Start with the [overview](docs/architecture/README.md).

- [Use cases](docs/architecture/use-cases.md) · [All diagrams](docs/architecture/diagrams.md): by kind, with a link
  to each
- [Backend](docs/architecture/backend.md) · [Frontend](docs/architecture/frontend.md) ·
  [Data model](docs/architecture/data-model.md)
- [Security overview](docs/architecture/security.md) · [Authentication](docs/architecture/authentication.md) ·
  [Authorization](docs/architecture/authorization.md)
- [Background jobs](docs/architecture/background-jobs.md) · [API conventions](docs/architecture/api-conventions.md)
- [Deployment](docs/architecture/deployment.md) · [Monitoring](docs/architecture/monitoring.md)

## Features

What each part of the application does. Start with the [list](docs/features/README.md).

**Accounts and teams**

- [Accounts and profiles](docs/features/accounts-and-profiles.md) · [Teams](docs/features/teams.md) ·
  [Dashboard](docs/features/dashboard.md)

**Running a tournament**

- [A tournament from start to finish](docs/features/tournament-flow.md): the whole flow in two diagrams
- [Tournaments](docs/features/tournaments.md) →
  [Registration and check-in](docs/features/registration-and-check-in.md) →
  [Groups and brackets](docs/features/groups-and-brackets.md) →
  [Matches and results](docs/features/matches-and-results.md)

**Game data**

- [Match import](docs/features/match-import.md) · [Failures and retries](docs/features/match-import-failures.md) ·
  [Sides of a linked game](docs/features/match-import-sides.md)
- [Stored game data](docs/features/match-import-data.md) · [Import settings](docs/features/match-import-settings.md) ·
  [Hero catalog](docs/features/hero-catalog.md)

**Statistics**

- [Public statistics](docs/features/public-statistics.md) · [Game page](docs/features/game-page.md) ·
  [Player and team analytics](docs/features/player-and-team-analytics.md) ·
  [Draft simulation](docs/features/draft-simulation.md)

**Models**

- [Win probability model](docs/features/win-probability-model.md) · [Draft model](docs/features/draft-model.md) ·
  [How the draft model was trained](docs/features/draft-model-training.md)

**Around the edges**

- [Notifications](docs/features/notifications.md) · [Image uploads](docs/features/image-uploads.md) ·
  [Admin tools](docs/features/admin-tools.md)

## Decisions

Why it is built this way, one page per decision. Start with the [list](docs/decisions/README.md).

- Security: [roles and capabilities](docs/decisions/0001-roles-and-capabilities.md) ·
  [the backend owns all writes](docs/decisions/0003-backend-owns-all-writes.md) ·
  [two sign-in paths](docs/decisions/0004-two-sign-in-paths-one-profile.md) ·
  [audit by trigger](docs/decisions/0015-audit-by-trigger.md) ·
  [real handles, no accounts](docs/decisions/0027-real-names-no-accounts.md)
- Data: [Flyway and plain SQL](docs/decisions/0005-flyway-and-plain-sql.md) ·
  [conflicting changes](docs/decisions/0013-conflicting-changes.md) ·
  [direct image uploads](docs/decisions/0014-direct-image-uploads.md) ·
  [closed, not deleted](docs/decisions/0021-closed-not-deleted.md)
- Tournaments and games: [roster snapshot](docs/decisions/0018-roster-snapshot.md) ·
  [bracket slots](docs/decisions/0019-bracket-slots.md) ·
  [series and games](docs/decisions/0020-series-and-games.md) ·
  [sides are not guessed](docs/decisions/0022-sides-are-not-guessed.md)
- Background work: [import worker](docs/decisions/0006-import-worker.md) ·
  [notification outbox](docs/decisions/0007-notification-outbox.md) ·
  [notification channels](docs/decisions/0023-notification-channels.md) ·
  [PostgreSQL keeps all state](docs/decisions/0024-postgresql-only-stateful-service.md)
- Analytics: [live SQL](docs/decisions/0002-analytics-on-live-sql.md) ·
  [public scope](docs/decisions/0008-public-statistics-scope.md) ·
  [win probability](docs/decisions/0009-win-probability-model.md) ·
  [replayed season](docs/decisions/0016-replayed-season-as-dataset.md) ·
  [typed columns and `null`](docs/decisions/0017-typed-columns-and-null.md) ·
  [inferred positions](docs/decisions/0025-inferred-positions.md) ·
  [benchmark cohorts](docs/decisions/0026-two-benchmark-cohorts.md) ·
  [draft model as experiment](docs/decisions/0028-draft-model-as-experiment.md)
- Delivery: [generated API contract](docs/decisions/0010-generated-api-contract.md) ·
  [hosting](docs/decisions/0011-hosting.md) · [technical evaluation](docs/decisions/0012-technical-evaluation.md) ·
  [monitoring](docs/decisions/0029-monitoring-as-tested-files.md) ·
  [tests on PostgreSQL](docs/decisions/0030-rules-tested-on-postgresql.md)

## Doing things

Tutorials, in order:

1. [Run DotaOps locally](docs/tutorials/run-locally.md)
2. [Run a tournament](docs/tutorials/run-a-tournament.md)
3. [Import a match](docs/tutorials/import-a-match.md)

[How-to guides](docs/how-to/README.md), one task each:

- Release: [Deploy a new version](docs/how-to/deploy.md) · [Roll back a release](docs/how-to/roll-back.md) ·
  [Rotate a secret](docs/how-to/rotate-a-secret.md) · [Back up and restore](docs/how-to/back-up-and-restore.md)
- When something breaks: [Respond to an incident](docs/how-to/respond-to-an-incident.md) ·
  [Recover imports](docs/how-to/recover-stuck-imports.md) ·
  [Recover notifications](docs/how-to/recover-notifications.md)
- Run and test: [backend](backend/README.md) · [frontend](frontend/README.md) ·
  [local Supabase](supabase/README.md)
- Load data: [demo seed](docs/how-to/backend-demo-seed.md) · [professional season](tools/replay/README.md)

## Looking things up

- [Glossary](docs/reference/glossary.md): the words these pages use
- [Configuration](docs/reference/configuration.md): every environment variable
- [Roles and permissions](docs/reference/roles-and-permissions.md) · [Error codes](docs/reference/error-codes.md) ·
  [Frontend routes](docs/reference/frontend-routes.md)
- [Database](docs/reference/database.md): tables by area, with a diagram for each, views, enum types and access
- [Reference](docs/reference/README.md): API contracts, analytics definitions, security and operations
- [API index](docs/api/README.md) · [Metric dictionary](docs/reference/analytics-metric-dictionary.md) ·
  [Match lifecycle](docs/reference/match-lifecycle.md)

## Checking the claims

- [Requirements and their proof](docs/evidence/requirements.md): what the system must do, and the test behind each
  row
- [Submission requirements](docs/evidence/submission-requirements.md): the five things the course requires, and
  where each is met
- [Evaluation results](docs/evidence/evaluation-results.md): what was measured, and what each number proves
- [Testing strategy](docs/evidence/testing-strategy.md) · [Known limits](docs/evidence/limits.md) ·
  [What CI checks](.github/workflows/README.md)
- [Evidence](docs/evidence/README.md): the audit, the validation results, the reliability tests, the measurements
- [Records](docs/evidence/README.md#records): plans and the [archive](docs/archive/README.md)

## About these pages

- [About the project](docs/about.md): the thesis, the license, and a summary in Slovenian (povzetek)
- [Page status](docs/page-status.md): how current each page is, known problems, and what is not written yet
- [Documentation guide](docs/documentation-guide.md): how the documentation is organized and written
- New pages are in English. A few older pages are still in Slovenian; the lists mark them.
