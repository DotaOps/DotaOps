# Contributions

Who built which part of DotaOps.

> **Status:** current · **Confirmed:** by all three members on 11 December 2026 · **Checked:** 11 December 2026
> against the commit history of `main` at `b52c058`.

Back to [Evidence and records](README.md).

DotaOps was built by three people: Filip Knez led the team and built the backend, Gal Kovše built the frontend and
its design, and Vid Bezget built CI/CD, deployment and analytics.

DotaOps is a web app for running Dota 2 tournaments and analysing the games played in them, made as a
[diploma project at UM FERI](../about.md) in 2026. This statement records who built what. It is based on the
repository's git history from 26 April to 11 December 2026.

## Team and roles

| Member | Role | Main areas | Commits | Active |
| --- | --- | --- | --- | --- |
| Filip Knez | Team lead, backend engineer | Spring Boot API, database, authentication, tournaments, first OpenDota import and analytics | 109 | Apr–Dec 2026 |
| Gal Kovše | Frontend engineer, designer | Design system, all main user interfaces, end-to-end tests | 101 | May–Dec 2026 |
| Vid Bezget | CI/CD, deployment, analytics | Pipelines and quality gates, hosted demo and monitoring, analytics platform and prediction models | 154 | May–Dec 2026 |

Commit counts are for the main branch, without merges. They show activity, not the size of the work.

## Filip Knez: team lead and backend

Filip started the project on 26 April 2026, led it through its iterations and built most of the
[backend](../architecture/backend.md) that the rest of the app stands on.

**Leading the team**

- Set up the repository, the first working version and the initial [database](../architecture/data-model.md).
- Closed each backend iteration with a review and a [report](../archive/README.md) (iterations 2 to 4, May 2026).
- Agreed the [API contract](../architecture/api-conventions.md) and the [error contract](../reference/error-codes.md)
  with the frontend, and added what the frontend asked for (June 2026).
- Defined the [role model, privacy rules and trust boundary](../reference/security-and-role-model.md), and limited
  what organizers and captains may change (August 2026).
- Brought the feature areas together for the final review and fixed the findings of the quality gate on `main`
  (December 2026).

**Backend and database**

- API foundation: pagination, validation, error handling and
  [Supabase JWT authentication](../architecture/authentication.md), with tests.
- Steam login and the player session, [profiles](../features/accounts-and-profiles.md),
  [avatar and banner uploads](../features/image-uploads.md) to Supabase Storage.
- [Teams, members and invitations](../features/teams.md); [tournaments](../features/tournaments.md),
  [registrations, approvals and check-in](../features/registration-and-check-in.md).
- [Groups, round robin and standings, bracket generation, team advancement](../features/groups-and-brackets.md),
  [match schedule and result entry](../features/matches-and-results.md), staff and referee roles.
- The first [OpenDota integration](../features/match-import.md): import by match id,
  [hero sync](../features/hero-catalog.md) and payload normalization.
- The first [analytics endpoints](../reference/backend-analytics-api.md): filters, team-versus-team and
  player-versus-player comparison, hero mastery and personal analytics.
- [Notification outbox](../features/notifications.md), [admin operations](../features/admin-tools.md), rate limiting
  and security fixes.
- Integration tests for PostgreSQL [row-level security](../architecture/security.md) and a migration smoke check in
  CI.

Filip also built the first [analytics screens](../features/player-and-team-analytics.md) in the frontend: the personal
analytics panel, player comparison with search and hero mastery.

## Gal Kovše: frontend and design

Gal gave DotaOps its look and built the [user interfaces](../architecture/frontend.md) for every main workflow, from
the public home page to the bracket view.

**Design**

- Created the DotaOps design system and its "command center" visual style, applied across the
  [dashboard](../features/dashboard.md), teams, tournaments, organizer and analytics pages.
- Designed the public home page, the [login and register screens](../features/accounts-and-profiles.md), the intro and
  login animations, and the app header.
- Translated the interface into English.

**Frontend features**

- [User profile](../features/accounts-and-profiles.md), [teams, roster and invitations](../features/teams.md), team
  ownership transfer, leaving and disbanding a team, join requests.
- [Role-based interface](../reference/roles-and-permissions.md): what players, captains, organizers and admins see.
- Organizer interface for [tournaments](../features/tournaments.md), staff and referee flows,
  [groups and standings](../features/groups-and-brackets.md).
- [Bracket view with team advancement](../features/groups-and-brackets.md),
  [match schedule and result entry](../features/matches-and-results.md), [match import](../features/match-import.md)
  and live tournament updates.
- The [analytics dashboard](../features/player-and-team-analytics.md) with filters and comparisons, connected to the
  backend data.
- [Admin audit view](../features/admin-tools.md), together with the [backend audit API](../reference/audit-log.md)
  behind it.

**Quality**

- Added the [Cypress end-to-end smoke tests](testing-strategy.md) and fixed the frontend's SonarCloud findings.
- Wrote the frontend [iteration reports](../archive/README.md) (May 2026).
- Polished the final interface in December 2026: consistent headers, a faster sign-in, clearer tournament team cards,
  and plain-language text for the [insight feed](../reference/insights.md) and
  [win chance](../features/game-page.md#win-probability).

## Vid Bezget: CI/CD, deployment and analytics

Vid built the pipelines that test and check every change, ran the hosted demo, and built the analytics platform and
its prediction models.

**CI/CD**

- Containerized the backend and frontend with Dockerfiles and Docker Compose (May 2026).
- Added the backend unit and integration [test suite](testing-strategy.md) and the
  [GitHub Actions workflows](../../.github/workflows/README.md): backend CI, frontend CI, SonarQube analysis and the
  documentation check.
- Set up the [SonarQube quality gate](../how-to/sonarqube.md) and the production dependency audit in CI.
- Added a [security, concurrency and recovery test gate](backend-reliability-tests.md),
  [alert rule tests with promtool](../architecture/monitoring.md#how-it-is-tested), and Markdown link and encoding
  checks.

**Deployment and operations**

- Deployed the [hosted demo](../architecture/deployment.md): the frontend on Vercel, the backend on Render (Docker,
  Frankfurt) and the database, auth and storage on Supabase.
- Kept the free backend awake with a scheduled database ping and wrote the
  [procedure for loading the demo data](../how-to/hosted-demo.md).
- Added [monitoring](../architecture/monitoring.md): request correlation, health checks, metrics and service level
  objectives.
- Wrote the operations guides: [deploy](../how-to/deploy.md), [roll back](../how-to/roll-back.md),
  [back up and restore](../how-to/back-up-and-restore.md), [rotate a secret](../how-to/rotate-a-secret.md),
  [respond to an incident](../how-to/respond-to-an-incident.md).

**Analytics**

- Built the [draft simulation prediction model](../features/draft-model.md) (June 2026), then retrained it and
  measured it by [nested cross-validation](../features/draft-model-training.md) (December 2026).
- Rebuilt [match import around a background worker](../decisions/0006-import-worker.md), with linked games,
  [advanced match metrics](../reference/analytics-metric-dictionary.md) and "Import my recent matches".
- [Replayed the 2026 season](../decisions/0016-replayed-season-as-dataset.md) as demo content.
- Built public analytics: [stats tables](../features/public-statistics.md), the games list and
  [game page](../features/game-page.md), hero, player and team pages, and the
  [win probability line](../features/win-probability-model.md).
- Added [benchmarks](../reference/analytics-benchmarks.md),
  [team analytics with historical rosters](../features/player-and-team-analytics.md),
  [hero analytics](../reference/hero-analytics-v2.md), player and team comparison, a series panel and a
  [confidence-aware insight feed](../reference/insights.md).
- Set a [query budget](../reference/query-budget.md) per analytics endpoint so pages stay fast as data grows.

## Shared work

Each member also worked outside their main area when the project needed it.

- Filip built the first analytics screens in the frontend and contributed to the CI workflows.
- Gal added the backend audit API for the admin audit view.
- Vid built frontend pages (Steam account linking, loading states, the tournament and organizer pages, the December
  2026 restyle of the workspace and landing page), hardened backend [security and permissions](../architecture/security.md),
  extended [notifications](../features/notifications.md) with an inbox, email and Discord delivery, and restructured
  the [project documentation](../../README.md).

The team worked in iterations: four in May and June 2026, documented in backend and frontend
[iteration reports](../archive/README.md), then a final phase from August to December 2026. Changes reached `main`
through pull requests checked by CI and SonarQube.

## Check the numbers

Run in the repository root, in PowerShell:

```powershell
git shortlog -sn --no-merges origin/main
```

```text
   154	Vid Bezget
   109	Filip Knez
   101	Gal Kovše
```

Two members committed under two names. [`.mailmap`](../../.mailmap) merges them. Third-party data and trademarks are
listed in [About the project](../about.md#license-and-trademarks).
