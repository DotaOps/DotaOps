# Background jobs

What the backend does without a request.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- Slow or unreliable work never runs inside a request. The request writes a row; a job picks it up later.
- The jobs run inside the backend process. There is no separate worker service and no message broker.
- Every job can run on several backend instances at once without doing the same work twice.

## The jobs

| Job | Class | Runs | Does |
| --- | --- | --- | --- |
| Import worker | `MatchImportWorker` | Every 5 seconds | Fetches queued games from OpenDota and stores them |
| Notification worker | `NotificationOutboxWorker` | Every 10 seconds | Delivers queued notifications to the inbox, email and Discord |
| Storage cleanup | `StorageCleanupJob` | Every hour | Deletes uploaded images that nothing references and that are older than 24 hours |
| Hero catalog sync | `HeroCatalogBootstrap` | At startup | Fills the hero list when it is empty or older than 7 days |
| Item, ability and patch catalog sync | `CatalogBootstrap` | At startup | Fills those lists when one is empty or OpenDota lists a new patch |
| Profile bootstrap | `SteamProfileBootstrapService` | After a Steam sign-in | Reads the player's OpenDota profile on a separate thread |
| Replay loader | `ReplayCommand` | Only with the `replay` profile | Loads a professional season from the replay cache |

The intervals are defaults. Each has a setting in `application.properties`.

## How a queue job claims work

The import worker and the notification worker follow the same pattern.

1. **Select** the oldest due row with `FOR UPDATE SKIP LOCKED`. A row that another instance holds is skipped.
2. **Claim** it: set the status to `processing`, count the attempt, and set a lease (2 minutes by default).
3. **Work** outside the claiming transaction.
4. **Finish** with the result. A temporary failure puts the row back in the queue with a growing delay.
5. **Give up** after the attempt limit (5 by default). The row keeps its error.

If an instance stops in step 3, the lease ends and another instance takes the row.

## What every job has in common

- **An audit actor.** Jobs wrap their work in `AuditContext.runAsSystem("<job name>", ...)`, so the audit log shows
  which job changed a row.
- **A request id.** A row keeps the id of the request that queued it. The worker's log lines carry the same id.
- **Metrics.** Queue length, the age of the oldest due row and the number of stuck rows are exported for
  Prometheus.
- **A switch.** Each job can be turned off with a setting. Tests turn them off and call the processor directly.

## Outside the backend

The hosted demo has one more job: a `pg_cron` task in the database calls the backend's health endpoint every
10 minutes, so the free hosting plan does not put the backend to sleep. See [Deployment](deployment.md).

## Where to look

| What | Where |
| --- | --- |
| Import worker | `opendota/service/MatchImportWorker.java`, `MatchImportProcessor.java` |
| Notification worker | `notification/service/NotificationOutboxWorker.java`, `NotificationOutboxProcessor.java` |
| Storage cleanup | `storage/service/StorageCleanupJob.java`, `StorageCleanupService.java` |
| Tests | `WorkerRecoveryIntegrationTest`, `MatchImportProcessorTest`, `NotificationOutboxIntegrationTest`, `StorageCleanupIntegrationTest` |

Related: [Match import](../features/match-import.md), [Notifications](../features/notifications.md),
[observability.md](../reference/observability.md), [Imports run in a background worker](../decisions/0006-import-worker.md).

Why it is built this way: [PostgreSQL is the only service that keeps state](../decisions/0024-postgresql-only-stateful-service.md).
