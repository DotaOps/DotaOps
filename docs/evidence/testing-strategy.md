# Testing strategy

> **Status:** current · **Verified:** 9 December 2026 against the test sources and the workflows at `f24a113`

What each kind of test proves, where it runs, and what no test covers.

## In short

- Rules are proven on a real PostgreSQL, not on a stand-in: 51 test classes run against a freshly migrated database.
- The two required checks on `main` are the backend suite and the frontend checks. A red check blocks the merge.
- Correctness of the statistics is proven separately, by recomputing them from the raw data.

## The layers

| Layer | Size | Runs on | It proves |
| --- | --- | --- | --- |
| Backend unit tests | 123 classes | H2 in memory, every pull request | Logic of one class: rules, mapping, validation, error answers |
| Backend integration tests | 51 classes | PostgreSQL 16, every pull request | Migrations, SQL, access rules, races, worker recovery |
| Frontend unit tests | 38 files | Node.js, every pull request | Parsing, URL state, table models, route access |
| Cypress, public | 3 specs | Built app, every pull request | A guest can browse; protected pages redirect; keyboard use |
| Cypress, other specs | 16 specs | Local stack with the demo seed, by hand | The player, captain and organizer screens; the statistics pages |
| Cypress, hosted smoke | 1 spec | The hosted app, by hand after a deployment | Sign-in works for an organizer and a captain |
| Replay tools | 9 files, 165 tests | Python, by hand | The recompute and model scripts themselves |
| Alert rules | 1 rule file | `promtool`, every pull request | Each alert fires on its simulated failure |

The backend has 1,227 test methods in all. Counting commands are at the end of this page.

## What the integration tests guard

| Risk | Guard |
| --- | --- |
| A migration was edited, is missing or does not apply | `MigrationIntegrationTest` |
| A role reaches data that is not its own | `SecurityMatrixApiIntegrationTest`, `SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest` |
| Two requests at once break a rule | The `*ConcurrencyIntegrationTest` classes, `OneActiveTeamIntegrationTest` |
| A worker dies and its work stays stuck | `WorkerRecoveryIntegrationTest`, `MatchImportRepositoryIntegrationTest` |
| A notification is lost or sent for a change that was rolled back | `NotificationOutboxIntegrationTest` |
| A change is not audited, or is audited under the wrong actor | `AuditIntegrationTest` |
| An endpoint starts to run more SQL statements | `QueryBudgetIntegrationTest` |
| A statistic counts the wrong games | The analytics integration tests, such as `AnalyticsEdgeCaseIntegrationTest` |

Each rule and its test are listed in [backend-reliability-tests.md](backend-reliability-tests.md).

## Tests that guard the tests

| Guard | It fails when |
| --- | --- |
| `TestSuiteHygieneTest` | A test sleeps, is disabled, or a database test would not run in the integration step |
| `.github/scripts/check_integration_reports.py` | A test was skipped, or an integration class produced no report |
| Five more rounds of the race and recovery classes | A race passes only sometimes |
| `OpenApiDocumentTest` | `docs/api/openapi.json` differs from the code |

No test waits for time to pass. A lease ends by moving its timestamp into the past, and races start on a latch.

## Checks outside the test suites

| Question | Check | Result page |
| --- | --- | --- |
| Do the served statistics equal the raw data? | `tools/replay/recompute.py` and its companions | [analytics-validation-results.md](analytics-validation-results.md) |
| Does the win probability line match the model file? | `tools/replay/recompute_games.py` | [analytics-win-probability.md](../reference/analytics-win-probability.md) |
| Do the endpoints survive parallel clients? | The load test inside the query budget test | [query-budget.md](../reference/query-budget.md) |
| Does the documentation work? | The tutorials were run on a fresh stack | [Page status](../page-status.md) |

## Not tested

- **Real providers.** No test calls OpenDota, Steam, Resend or Discord. Their answers are recorded files or doubles.
- **Signed-in screens in CI.** 16 of the 20 Cypress specs need a seeded local stack, so CI does not run them.
- **Many backend instances.** The workers and the rate limit are built for several instances, but no deployment
  ran more than one.
- **Load beyond the fixture.** The load test uses 32 clients and a generated season, not real traffic.
- **Rollback and secret rotation on the hosts.** Both guides are drafts; see [How-to guides](../how-to/README.md).
- **People.** There is no usability study; see [Technical evaluation](../decisions/0012-technical-evaluation.md).

## How the numbers were counted

```bash
find backend/src/test/java -name '*Test.java' | wc -l              # 174 classes
find backend/src/test/java -name '*IntegrationTest.java' | wc -l   # 51 of them
grep -rhoE '@(Test|ParameterizedTest)\b' backend/src/test/java | wc -l
find frontend/src -name '*.test.ts' | wc -l
ls frontend/cypress/e2e/*.cy.ts | wc -l
cat tools/replay/test_*.py | grep -c 'def test_'
```

On 8 December 2026 the backend, frontend and SonarQube workflows passed on `main` (`b249198`) and on `development`
(`f24a113`).

## Where to look

| What | Where |
| --- | --- |
| What every CI step proves | [.github/workflows/README.md](../../.github/workflows/README.md) |
| Running the backend tests locally | [backend/README.md](../../backend/README.md) |
| Running the frontend and Cypress tests | [frontend/README.md](../../frontend/README.md) |

Why it is built this way: [rules are tested on a real PostgreSQL](../decisions/0030-rules-tested-on-postgresql.md).
