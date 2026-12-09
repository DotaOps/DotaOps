# GitHub Actions workflows

What each workflow runs and what a green run proves. The workflow files are the source of truth for the steps.

> **Status:** current · **Verified:** 9 December 2026 at `f24a113`

All four workflows run on pull requests and pushes to `main` and `development`. On `main`, branch protection
requires the checks "Backend test, build and migration smoke" and "Frontend checks", for admins too.

## backend-ci.yml

One job, "Backend test, build and migration smoke". It needs no repository secret: it starts its own PostgreSQL and
generates the password for it.

| Step | A pass proves |
| --- | --- |
| Test the Prometheus alert rules | `promtool` accepts `ops/observability/prometheus/dotaops-rules.yml`, and every simulated failure in `dotaops-rules.test.yml` (a stuck job, pool saturation, an error spike) fires its alert at the right time. See [observability.md](../../docs/reference/observability.md) §8. |
| Run backend tests | The unit tests pass on H2 (profile `test`). Two of them guard the project itself: `OpenApiDocumentTest` fails when `docs/api/openapi.json` differs from the code or its documented access does not match real requests, and `TestSuiteHygieneTest` fails on sleeps, disabled tests and assumptions in the test code. |
| Build backend package | The application builds into a jar. |
| Generate the SBOM and audit the dependencies | `osv-scanner` finds no known vulnerability in the runtime dependencies. |
| Start PostgreSQL and bootstrap it | A fresh PostgreSQL 16 gets what the migrations expect from Supabase: the roles `anon`, `authenticated` and `service_role`, `auth.users` with `auth.uid()`, and minimal Storage tables. |
| Run Postgres integration tests | Flyway migrates the empty database, and every `*IntegrationTest` class passes on it (profile `integration`). `MigrationIntegrationTest` compares the applied history with the migration files. `QueryBudgetIntegrationTest` fails when an endpoint runs more SQL statements than `backend/src/test/resources/query-budget.json` allows, more statements at ten times the data, or answers anything but 200 under 32 concurrent clients; see [query-budget.md](../../docs/reference/query-budget.md). |
| Check that no integration test was skipped | `.github/scripts/check_integration_reports.py` finds no skipped test and no `*IntegrationTest` class without a report. |
| Repeat the concurrency and recovery tests | The race and worker-recovery classes pass five more times on the same database, each round followed by the report check. |

The run uploads three artifacts: `openapi` (the generated document), `backend-dependency-audit` (the SBOM and the
scanner report) and `query-budget` (the statement counts and the load report).

[Backend security, concurrency and recovery tests](../../docs/evidence/backend-reliability-tests.md) maps these steps to the
guarantees they hold. [backend/README.md](../../backend/README.md) has the commands for a local run.

## frontend-ci.yml

**Frontend checks** runs on Node.js 24. It installs the dependencies without lifecycle scripts, audits the production
dependencies (`npm audit --omit=dev --audit-level=high`), runs lint, type checking and `npm test`, builds the app, and
serves that build for a Cypress smoke in Electron. The served app reads public data from the hosted API. The three
public specs cover guest navigation, protected routes, keyboard navigation on the statistics pages and the draft
picker. They need no account and no database credentials.

**Hosted Cypress sign-in smoke** runs only when someone starts the workflow by hand from `main` (**Run workflow**).
Run it after a deployment. It signs in on the hosted app and checks that an organizer can open their tournament list
and that a player who captains a team can open team management. It changes no tournament and no team. The dedicated
accounts are the repository secrets `CYPRESS_HOSTED_ORGANIZER_EMAIL`, `CYPRESS_HOSTED_ORGANIZER_PASSWORD`,
`CYPRESS_HOSTED_PLAYER_EMAIL` and `CYPRESS_HOSTED_PLAYER_PASSWORD`.

## sonarqube.yml

**SonarQube Server scan** is skipped when the run has no `SONAR_HOST_URL` variable or no `SONAR_TOKEN` secret; the job
**SonarQube configuration** says which one is missing. The SonarCloud check that GitHub shows on a pull request is
reported separately. Setup and a local scan are in [sonarqube.md](../../docs/how-to/sonarqube.md).

## docs-check.yml

**Documentation links and encoding** runs `.github/scripts/check_markdown_links.py`. A pass proves that every
Markdown file is valid UTF-8 and that every relative link, image and heading anchor resolves in a fresh clone, with
the same upper and lower case. Links to other sites are not opened, and the frozen pages under `docs/archive/` are
checked for encoding only. Run the same check before a commit:

```powershell
python .github/scripts/check_markdown_links.py
```
