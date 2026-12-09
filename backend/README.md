# DotaOps backend

The Spring Boot REST API of DotaOps. It performs every business write, owns the database schema through Flyway
migrations, and runs three background jobs: the match import worker, the notification outbox worker and the storage
cleanup job.

> **Status:** current · **Verified:** 9 December 2026 at `f24a113`

## Run it

You need Java 21 and a PostgreSQL database that has the Supabase schemas.
[Run DotaOps locally](../docs/tutorials/run-locally.md) sets up both.

From the repository root, in PowerShell:

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

On Linux and macOS use `./mvnw` in place of `.\mvnw.cmd`.

- The API answers on `http://localhost:8080/api`. Check it with `curl.exe http://localhost:8080/api/health`.
- At startup Flyway applies the migrations in `src/main/resources/db/migration/` to the configured database.
- Configuration comes from environment variables. The backend also reads the file `.env` in the repository root.
  `src/main/resources/application.properties` names every variable and its default;
  [`.env.example`](../.env.example) explains the common ones.

## Test it

Run these from `backend/`.

| Command | What runs | Needs |
| --- | --- | --- |
| `.\mvnw.cmd test "-Dspring.profiles.active=test"` | The unit tests, on an in-memory H2 database | Nothing |
| `.\mvnw.cmd "-Dtest=*IntegrationTest" test "-Dspring.profiles.active=integration"` | The integration tests, on PostgreSQL with Flyway | `SUPABASE_DB_URL`, `SUPABASE_DB_USER` and `SUPABASE_DB_PASSWORD` set in the shell |

> [!WARNING]
> The integration tests write to the database that `SUPABASE_DB_URL` names. Point it at a local database, never at a
> hosted one.

- A class named `*IntegrationTest` is skipped unless the shell has `SUPABASE_DB_URL`, so the first command never
  touches a database.
- [Backend security, concurrency and recovery tests](../docs/evidence/backend-reliability-tests.md) says what CI runs and which
  test holds which guarantee.
- `OpenApiDocumentTest` fails when [`docs/api/openapi.json`](../docs/api/openapi.json) differs from the code. The
  [API index](../docs/api/README.md) has the command that regenerates the file.

## Change the database

- The backend owns the schema. Change it with a new Flyway migration in `src/main/resources/db/migration/`, never by
  hand in a hosted database.
- Never edit a migration that was already applied: Flyway compares checksums and refuses to start.
- Demo data for local use is in `src/main/resources/db/demo/`; see the
  [demo seed guide](../docs/how-to/backend-demo-seed.md) (in Slovenian).

## Where things are

The code is in `src/main/java/si/um/feri/dotaops/backend/`. Most packages have the layers `web` (controllers and
response types), `service`, `repository` (SQL through `JdbcTemplate`) and `domain`.

| Package | Contents |
| --- | --- |
| `auth` | Supabase token verification, Steam OpenID login and the Steam session |
| `profile` | User profiles and linked accounts |
| `team` | Teams, rosters, invitations and join requests |
| `tournament` | Tournaments, registrations, groups, brackets, matches and results |
| `opendota` | The OpenDota client, the match import queue and worker, the hero catalog |
| `analytics` | Statistics, comparisons, insights and the win probability model |
| `notification` | The outbox, its worker, and in-app, email and Discord delivery |
| `audit` | The admin view of the audit log |
| `storage` | Image uploads and the cleanup job |
| `dashboard` | The dashboard endpoints |
| `replay` | The loader for the replay dataset ([`tools/replay/README.md`](../tools/replay/README.md)) |
| `config` | `SecurityConfig` and the other Spring configuration |
| `common` | Shared code: API response and error types, the audit context, observability, validation |
| `web` | The health endpoint and client error reports |

More documentation: the [documentation map](../README.md).
