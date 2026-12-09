# Reference

Exact facts to look up: routes, fields, definitions and rules. For an introduction to a part, read its
[feature page](../features/README.md) first.

Back to the [documentation map](../../README.md).

## API

| Page | Content |
| --- | --- |
| [Error codes](error-codes.md) | Every code of an API error and of a failed import |
| [Frontend routes](frontend-routes.md) | Every address of the web application, who can open it, what it reads |
| [api/README.md](../api/README.md) | Index of the API; how the OpenAPI file is generated and checked |
| [api/openapi.json](../api/openapi.json) | Every route with its request and response. Generated |
| [api/tournament-match-api.md](../api/tournament-match-api.md) | Tournament and match routes |
| [match-lifecycle.md](../match-lifecycle.md) | Which match actions each status allows; conflicting changes |
| [backend-my-team-api.md](../backend-my-team-api.md) | Team routes of the signed-in player (in Slovenian) |
| [backend-storage-upload-api.md](../backend-storage-upload-api.md) | Image upload routes (in Slovenian) |
| [notifications.md](../notifications.md) | Inbox routes; email and Discord delivery and their settings |

## Database

| Page | Content |
| --- | --- |
| [Database](database.md) | Schemas, counts, what the browser's key can read |
| [Identity and teams](database-identity-and-teams.md) | Seven tables, their diagram and rules |
| [Tournaments and matches](database-tournaments-and-matches.md) | Ten tables, their diagram and rules |
| [Game data](database-game-data.md) | Imports, player rows, game details and catalogs |
| [System tables and views](database-system.md) | Notifications, audit log, internal tables, views |
| [Enum types](database-enums.md) | Every status and role type with its values |

## Analytics

| Page | Content |
| --- | --- |
| [public-analytics-api.md](../public-analytics-api.md) | The public statistics and game pages |
| [personal-analytics-snapshot-api.md](../personal-analytics-snapshot-api.md) | A player's snapshot and recent form |
| [team-analytics-api.md](../team-analytics-api.md) | Team analytics |
| [hero-analytics-v2.md](../hero-analytics-v2.md) | Hero analytics: rules and reasons |
| [insights.md](../insights.md) | The insight feed: rules and confidence |
| [analytics-benchmarks.md](../analytics-benchmarks.md) | Benchmarks against a cohort |
| [analytics-metric-dictionary.md](../analytics-metric-dictionary.md) | Every advanced metric: definition, unit and `null` rule |
| [analytics-win-probability.md](../analytics-win-probability.md) | The win probability model: full method and validation. Short version: [Win probability model](../features/win-probability-model.md) |
| [analytics-source-and-scope.md](../analytics-source-and-scope.md) | Which games count in which statistics (in Slovenian) |
| [backend-analytics-api.md](../backend-analytics-api.md) | The older contract of all analytics endpoints (in Slovenian) |

## Security and operations

| Page | Content |
| --- | --- |
| [Roles and permissions](roles-and-permissions.md) | Who may do what, one table for each area |
| [security-and-role-model.md](../security-and-role-model.md) | Roles, permissions, privacy rules, trust boundary (in Slovenian) |
| [audit-log.md](../audit-log.md) | What the audit log records, who the actor is, what is redacted |
| [observability.md](../observability.md) | Request ids, logs, health endpoints, metrics, alerts. Short version: [Monitoring](../architecture/monitoring.md) |
| [query-budget.md](../query-budget.md) | The limit of SQL statements for each endpoint |
| [release-baseline.md](../release-baseline.md) | Branch and release rules (in Slovenian) |

## Settings

| Page | Content |
| --- | --- |
| [Configuration](configuration.md) | Where settings are read, what you must set, the frontend variables |
| [Configuration: backend core](configuration-backend.md) | Server, database, sign-in, images, monitoring |
| [Configuration: backend workers](configuration-workers.md) | Imports, OpenDota, notifications, the season loader |
| [Import settings](../features/match-import-settings.md) | The variables of the import worker |
| [notifications.md](../notifications.md) | The variables of email and Discord delivery |

## Words

| Page | Content |
| --- | --- |
| [Glossary](glossary.md) | Tournament, Dota 2, statistics and technical terms, with Slovenian words for the thesis |
| [analytics-metric-dictionary.md](../analytics-metric-dictionary.md) | Every advanced metric: definition, unit and `null` rule |
