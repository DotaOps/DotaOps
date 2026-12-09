# Backend security, concurrency and recovery tests

Issue "44. Razširi backend security, concurrency in recovery teste" (#183). This page lists what CI runs and which test
holds each acceptance criterion. The role matrix itself is in [security-and-role-model.md](../reference/security-and-role-model.md)
§20; the audit actor in [audit-log.md](../reference/audit-log.md); the outbox in [notifications.md](../reference/notifications.md).

## What CI runs

The job "Backend test, build and migration smoke" in `.github/workflows/backend-ci.yml` is a required check on `main`
(branch protection, enforced for admins too), so every step below blocks a release.

1. **Unit tests**, including `TestSuiteHygieneTest`. It fails on `Thread.sleep`, `TimeUnit…sleep`, `@Disabled`,
   `@DisabledIf…`, JUnit assumptions or Awaitility anywhere in `src/test/java`. It also fails when a database test
   (one guarded by `SUPABASE_DB_URL`) is not named `*IntegrationTest`, so the integration step would never run it, and
   when an integration test lacks the `integration` profile or the guard.
2. **Bootstrap** of a fresh Postgres 16 service container: the Supabase roles (`anon`, `authenticated`,
   `service_role`), `auth.users` with `auth.uid()`, and a minimal Supabase Storage (`storage.buckets`,
   `storage.objects` with RLS on and Supabase's browser grants). With Storage present, the storage parts of V15, V32
   and V55 run in CI as they do on Supabase.
3. **The whole integration suite** (`-Dtest=*IntegrationTest`, 49 classes on 8 December). Flyway migrates the empty database at
   startup; `MigrationIntegrationTest` checks that the applied history equals the migration files in order, that
   Flyway validation finds no changed or missing file, and that nothing is pending.
4. **Report check** (`.github/scripts/check_integration_reports.py`): fails when a test was skipped, or when an
   `*IntegrationTest` class has no report and so never ran.
5. **Five more rounds** of the race and recovery classes (`*ConcurrencyIntegrationTest`, `OneActiveTeamIntegrationTest`,
   `NotificationOutboxIntegrationTest`, `MatchImportRepositoryIntegrationTest`, `WorkerRecoveryIntegrationTest`) on
   the same database, each followed by the report check. The classes already repeat their races (`@RepeatedTest(3)` or
   `(5)`), so a repeated race runs 18 to 30 times per CI run and every other test in those classes six times. One
   round takes about 16 seconds locally.

No test waits for time to pass. Races start their threads together on a latch or barrier and wait with a timeout; a
lease ends by moving `lease_expires_at` into the past; a crash is a claim nobody finishes or an exception inside the
job.

## Criteria and the tests that hold them

| Criterion | Tests |
|---|---|
| Every critical scope scenario has a positive and a negative test | API: `SecurityMatrixApiIntegrationTest` (every role on its own and on someone else's object; since this issue also reading and retrying a match import: the requester, a player in the game, the tournament's manager and an admin read it, anyone else gets 404, so an id never confirms an import exists). Database: `SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest`, `RoleCapabilityPolicyIntegrationTest`, `PublicTournamentLifecycleDatabaseIntegrationTest`. Imports: `MatchImportRepositoryIntegrationTest.canRead…`, `OwnMatchImportIntegrationTest`, `LinkedMatchImportIntegrationTest`. Storage: below. |
| Parallel tests prove the capacity, lifecycle, advancement and membership invariants | Capacity: `RegistrationReviewConcurrencyIntegrationTest` (concurrent approvals for the last place let exactly one through; the same approval twice approves and notifies once; a stale list changes nothing). Lifecycle: `MatchActionConcurrencyIntegrationTest` (start against cancel, two results, reschedule against result, stale corrections). Advancement: `BracketConcurrencyIntegrationTest` (two generate requests leave one bracket, two feeder results fill both final slots, the same result advances once, a changed slot refuses a guarded write). Membership: `OneActiveTeamIntegrationTest` (two invitations accepted at once leave one active team; the database refuses a second active membership). |
| A worker crash leaves no import or notification stuck for good | `WorkerRecoveryIntegrationTest`: an import whose worker died after the claim is finished by the next run and the dead worker's token can no longer change it; a worker that throws inside the job survives and the import is reclaimed when the lease ends; an import that keeps crashing its worker fails with `PROCESSING_ABANDONED` at the attempt cap; a notification left by a dead worker is delivered once by the next run. Also `MatchImportRepositoryIntegrationTest` (claims are exclusive, expire and fence off the old holder; retry later; the attempt cap; a malformed id never blocks the queue) and `NotificationOutboxIntegrationTest` (two workers never deliver the same row, an expired claim is reclaimed, a live one is not, transient failures stop at the attempt limit, a row without a provider fails). |
| A rollback creates no deliverable notification and a commit does not lose it | `NotificationOutboxIntegrationTest.aRolledBackChangeLeavesNoOutboxRow`, `theWriterRefusesToRunOutsideATransaction`, `theSameEventIsWrittenOnce`; end to end `WorkerRecoveryIntegrationTest.aCommittedChangeIsDeliveredAndShownWhileARolledBackOneLeavesNothingToDeliver` (two transactions each change a team and queue a notification; one rolls back; the worker delivers only the committed one and the recipient's inbox shows only it). |
| Audit tests record the right actor | `AuditIntegrationTest` (a player request, organizer and admin reviews, background work as the system actor, rollback, redaction, coverage, no actor carried to the next transaction, append-only); `WorkerRecoveryIntegrationTest` checks that the import worker's run is recorded as `system`, origin `worker`, label `match-import-worker`. |
| Storage ownership, content and policies | `StorageUploadServiceTest` (own folder and per-upload path, only the active captain or an admin manages team images, another owner's object is rejected unread, size, empty, content type and spoofed bytes are rejected and deleted, the confirm window), `StorageUploadControllerTest`, `StorageCleanupIntegrationTest`, and `MigrationIntegrationTest.storageBucketsArePublicAndBrowsersCannotUploadListOrDeleteObjects` (the buckets are public, no dotaops policy is left, and a signed-in user can neither upload into nor list or delete from their own avatar folder with their session; neither can a visitor). |
| Critical tests are neither skipped nor sleep-based in CI | `TestSuiteHygieneTest` and the report check (steps 1 and 4). |
| Clean PostgreSQL and Flyway and the whole suite block a release | A new service container per run, `MigrationIntegrationTest`, and the required check on `main`. |

## Running it locally

The integration tests need a Postgres with the bootstrap from step 2 (copy the SQL from `backend-ci.yml`) and the
environment variables of the "Run Postgres integration tests" step. Without `SUPABASE_DB_URL` they are skipped, which
is how the unit run treats them. From `backend/`:

```bash
./mvnw -B "-Dtest=*IntegrationTest" test -Dspring.profiles.active=integration
```

On Windows use `.\mvnw.cmd` with the same arguments. To check the reports:

```bash
python ../.github/scripts/check_integration_reports.py target/surefire-reports src/test/java
```
