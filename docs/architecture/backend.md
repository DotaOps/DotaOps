# Backend

How the Spring Boot backend is organized.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- One deployable application: Spring Boot 4 on Java 21.
- The code is split by business area, not by technical layer.
- Database access is plain SQL through `JdbcTemplate`. There are no JPA entities.
- Flyway creates and changes the schema when the backend starts.

## Modules

All packages are under `backend/src/main/java/si/um/feri/dotaops/backend/`.

| Package | Responsibility | Feature page |
| --- | --- | --- |
| `auth` | Verifies Supabase tokens and Steam sessions; Steam sign-in | [Authentication](authentication.md) |
| `profile` | Profiles, roles, OpenDota account sync | [Accounts and profiles](../features/accounts-and-profiles.md) |
| `team` | Teams, rosters, invitations, join requests | [Teams](../features/teams.md) |
| `tournament` | Tournaments, staff, registrations, groups, brackets, matches | [Tournaments](../features/tournaments.md) |
| `opendota` | Import queue and worker, normalization, hero catalog | [Match import](../features/match-import.md) |
| `analytics` | Public statistics, game pages, personal and team analytics, insights | [Public statistics](../features/public-statistics.md) |
| `notification` | Outbox, delivery channels, inbox, Discord link | [Notifications](../features/notifications.md) |
| `storage` | Signed image uploads and cleanup | [Image uploads](../features/image-uploads.md) |
| `audit` | The admin view of the audit log | [Admin tools](../features/admin-tools.md) |
| `dashboard` | The signed-in user's start page data | [Dashboard](../features/dashboard.md) |
| `replay` | Loads a professional season from the replay cache; off by default | [tools/replay/README.md](../../tools/replay/README.md) |
| `common`, `config` | Errors, paging, security helpers, audit context, settings | [API conventions](api-conventions.md) |

## Layers inside a module

Most modules have the same four sub-packages.

| Sub-package | Holds | Rule |
| --- | --- | --- |
| `web` | Controllers, request and response records | No business rules |
| `service` | Use cases, permission checks, transactions | The only place that decides |
| `repository` | SQL statements | No decisions; returns domain records |
| `domain` | Records and enums | No framework code |

## How a request travels

1. `CorrelationIdFilter` gives the request an id.
2. `SupabaseJwtAuthenticationFilter` works out who is calling.
3. `SecurityConfig` checks the route against the caller's global role.
4. The controller validates the body and calls a service.
5. The service checks object-level permissions, opens a transaction and calls repositories.
6. `AuditingTransactionManager` tells the database who the actor is, so the audit trigger can record it.
7. `GlobalExceptionHandler` turns any exception into the common error format.

## Where to look

| What | Where |
| --- | --- |
| Entry point | `BackendApplication.java` |
| Route rules | `config/SecurityConfig.java` |
| Settings and their defaults | `backend/src/main/resources/application.properties` |
| Migrations | `backend/src/main/resources/db/migration/` |
| How to run and test | [backend/README.md](../../backend/README.md) |

Related decision: [Flyway and plain SQL](../decisions/0005-flyway-and-plain-sql.md).
