# GitHub Actions CI Workflows

This directory contains the CI/CD workflows for the DotaOps project.

## Workflows

### backend-ci.yml
Runs backend tests on every PR and push to `main` and `development` branches.

**Jobs:**
1. **unit-tests** — Runs unit tests against H2 in-memory database (always runs).
   - Uses `application-test.properties` with H2 profile
   - Fast feedback, no external dependencies
   
2. **integration-tests** — Runs integration tests against Supabase (only if secrets are configured).
   - Uses `application-integration.properties` with Supabase credentials
   - Skips automatically on forks (where secrets are not available)
   - Tests database connectivity, migrations, and health endpoints

**Required Repository Secrets for integration tests:**
- `SUPABASE_DB_URL`
- `SUPABASE_DB_USER`
- `SUPABASE_DB_PASSWORD`
- `SUPABASE_SERVICE_ROLE_KEY`
- `SUPABASE_JWT_SECRET`

**OpenAPI (#182):** the unit test run includes `OpenApiDocumentTest`. It fails when `docs/api/openapi.json` differs from the backend, when the document is invalid, or when its documented access does not match real requests. The generated document is uploaded as the `openapi` artifact.

**Alert rules (#184):** before the Java steps, `promtool` from the `prom/prometheus:v3.16.0` image checks `ops/observability/prometheus/dotaops-rules.yml` and runs its unit tests (`dotaops-rules.test.yml`). Each test simulates a failure, such as a stuck job, pool saturation or an error spike, and fails when the alert does not fire or fires too early. The backend tests also check that every metric the rules and the dashboard read is exported; see [docs/observability.md](../../docs/observability.md) §8.

**Query budget (#168):** the integration test run includes `QueryBudgetIntegrationTest`. It fails when an endpoint runs more SQL statements than `backend/src/test/resources/query-budget.json` allows, runs more statements at ten times the data, or gets a non-200 answer under 32 concurrent clients. The reports are uploaded as the `query-budget` artifact; see [docs/query-budget.md](../../docs/query-budget.md).

### frontend-ci.yml
Runs frontend checks (lint, typecheck, build) on every PR and push to `main` and `development` branches.

**Jobs:**
1. **test** — Installs deps and runs linting, type checking, and production build.

## Setup Instructions

1. **Add repository secrets** (Settings → Secrets → Actions):
   - Go to your GitHub repository settings
   - Navigate to Secrets and Variables → Actions
   - Create secrets for:
     - `SUPABASE_DB_URL` — JDBC connection string (e.g., `jdbc:postgresql://...`)
     - `SUPABASE_DB_USER` — Database user
     - `SUPABASE_DB_PASSWORD` — Database password
     - `SUPABASE_SERVICE_ROLE_KEY` — Service role JWT token
     - `SUPABASE_JWT_SECRET` — JWT secret

2. **Branch Protection** (Settings → Branches → Add rule for `main`):
   - Enable "Require a pull request before merging"
   - Check "Require status checks to pass before merging"
   - Select:
     - `backend-ci / unit-tests`
     - `backend-ci / integration-tests` (if using Supabase)
     - `frontend-ci / test`

3. **Run workflows locally** (optional):
   ```bash
   # Backend unit tests (H2)
   cd backend && ./mvnw -B test -Dspring.profiles.active=test
   
   # Backend integration tests (requires env vars)
   export SUPABASE_DB_URL=...
   export SUPABASE_DB_USER=...
   export SUPABASE_DB_PASSWORD=...
   cd backend && ./mvnw -B test -Dspring.profiles.active=integration
   ```

## Notes

- **Unit tests** use H2 in-memory database and run for every PR/push.
- **Integration tests** are skipped on forks (where secrets unavailable) and only run if `SUPABASE_DB_URL` is set.
- Both workflows cache Maven and npm dependencies for faster builds.
- Frontend tests run ESLint, TypeScript type-checking, and a production build.
