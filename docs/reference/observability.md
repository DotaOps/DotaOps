# Observability: correlation, logs, health, metrics and SLOs

Issue "46. Uvedi observability, health, metrics in SLO" (#184). This page describes what the backend and frontend
report, the service level objectives (SLOs) with their sources and action thresholds, and what to do when an alert
fires. The alert rules and the dashboard are files in [`ops/observability`](../../ops/observability); loading them into a
hosted tool is the owner's step (section 9).

| Piece | Where |
|---|---|
| Correlation, redaction, queue gauges, frontend error log | `backend/.../common/observability/` |
| Request id filter, audit correlation | `CorrelationIdFilter`, `AuditingTransactionManager` ([audit-log.md](audit-log.md)) |
| Queue row correlation ids | migration `V56__queue_correlation_id.sql` |
| Health alias | `web/HealthController` |
| Frontend error endpoint | `web/ClientErrorController`, `POST /api/client-errors` |
| Frontend reporter | `frontend/src/lib/error-reporting.ts`, `frontend/src/components/error-reporter.tsx` |
| Alert rules and their unit tests | `ops/observability/prometheus/dotaops-rules.yml`, `dotaops-rules.test.yml` |
| Dashboard | `ops/observability/grafana/dotaops-backend.json` |

## 1. Following a request into the work it causes

- **Requests.** `CorrelationIdFilter` keeps the caller's `X-Request-Id` when it matches `^[A-Za-z0-9._-]{8,64}$` and
  otherwise makes a new UUID. The id goes into the log context (`correlationId`) and back in the `X-Request-Id`
  response header.
- **Background jobs.** Every job starts through `AuditContext.runAs`/`runAsSystem`, which gives the run its own id when
  no request id is present: the job's name plus eight hex digits, such as `match-import-worker-3f2a9c1e`. The log
  context also gets `job` with the job's name.
- **Queued work.** `match_imports.correlation_id` and `notification_outbox.correlation_id` (V56) store the id that was
  current when the row was queued or requeued: the request id, or the run id of the job that queued it. While a worker
  processes a row it restores that id, with `importId` or `notificationId` next to it. An import that queues a
  notification passes the original request id on.
- **Audit rows.** `AuditingTransactionManager` writes the current id into `audit_log.correlation_id` when a transaction
  begins. The worker's claim (queued → processing) is one batch for several rows, so its audit row carries the run id;
  every later change the worker makes to the row carries the request id.
- **`@Async` work.** Both executors copy the log context into the task (`LogContextTaskDecorator`).

To follow one request: search the logs for the id from the response header, then

```sql
select created_at, table_name, record_id, action, actor_role, actor_label
from public.audit_log
where correlation_id = '<X-Request-Id>'
order by created_at;
```

Tests: `CorrelationContextTest`, `LogContextTaskDecoratorTest`, and `ObservabilityIntegrationTest`, which sends a request
with `X-Request-Id`, runs the real import worker and finds that id in the worker's log context and audit rows. It also
checks that a notification queued without a request is delivered under the worker's run id.

## 2. Logs

- **Format.** Plain text by default, so local runs stay readable. With `DOTAOPS_LOG_FORMAT=ecs` every line is one JSON
  object in Elastic Common Schema (Spring Boot's structured logging). The backend `Dockerfile` sets it, so the hosted
  backend logs JSON. Fields: `@timestamp`, `log.level`, `log.logger`, `message`, `service.name` (`dotaops-backend`),
  `correlationId`, `job`, `importId`, `notificationId`, `error.type`, `error.message`, `error.stack_trace` and, for
  frontend errors, `frontend.kind`, `frontend.path`, `frontend.release`, `frontend.stack`.
- **Redaction.** In JSON logs every string value goes through `LogRedaction` (`RedactingJsonMembersCustomizer`,
  `logging.structured.json.customizer`). It removes bearer, Discord bot and basic credentials, JWTs, Discord bot tokens,
  Resend (`re_…`) and Supabase secret (`sb_secret_…`) keys, secret `name=value` parameters (`token`, `access_token`,
  `refresh_token`, `id_token`, `secret`, `client_secret`, `password`, `passwd`, `api_key`, `apikey`, `key`, `sig`,
  `signature`, `openid.sig`, `code`, `jwt`, `session`), secret JSON fields, cookie headers and email addresses.
- **What is never logged.** Request bodies, provider payloads and tokens are not written by the code. Redaction is
  the safety net, not the rule. Frontend reports are cleaned before they are logged in either format.
- **Metrics.** Tags carry route templates and fixed values, never ids or addresses. The HTTP server metric uses the
  matched route (`/api/teams/{teamId}`); outbound calls use their URI template (`/channels/{channelId}/messages`), or
  `none` when the client builds the URI itself, as the OpenDota and Steam clients do with their keys.

Tests: `LogRedactionTest`, `StructuredLogRedactionTest` (Spring Boot's own ECS encoder with the configured customizer),
`ClientErrorRecorderTest`, and `DiscordNotificationDeliveryProviderTest.theClientMetricsNameTheRouteButNoUserChannelOrToken`.

## 3. Health

| Address | Contents | Used by |
|---|---|---|
| `/actuator/health/liveness` | `livenessState` only, no database | a restart decision: is the process itself broken? |
| `/actuator/health/readiness` | `readinessState` and `db` | traffic: the hosting platform's health check |
| `/actuator/health` | everything, status only | a person or the keep-alive job |
| `/api/health` | alias of readiness: 200 `ok` or 503 `unavailable` | older monitors |

Anonymous callers see the status, not the components. A database the backend cannot reach takes readiness down (503)
while liveness stays up, so the platform stops sending traffic instead of restarting a process that is fine. A backend
that is shutting down or refusing traffic is not ready either. Render uses one health check path for routing and for
restarts; readiness is the right one there, because a deploy that cannot reach the database then never takes traffic.
The cost is that a long database outage also restarts the backend, which does no harm.

Tests: `ObservabilityEndpointsTest` (refusing traffic: readiness and `/api/health` 503, liveness 200; a broken process:
liveness 503, readiness 200) and `DatabaseHealthIntegrationTest` (a closed connection pool: readiness and `/api/health`
503, liveness 200).

After a Render release, request both `/actuator/health/liveness` and `/actuator/health/readiness` anonymously. A healthy
instance returns `200` with `{"status":"UP"}` from each probe. Set the Render Health Check Path to
`/actuator/health/readiness` once that probe responds successfully. An older release that returns `401` on the Actuator
groups can be monitored via its public `/api/health` until the updated backend is live.

## 4. Metrics

`GET /actuator/prometheus` serves Prometheus text with `Authorization: Bearer <DOTAOPS_METRICS_SCRAPE_TOKEN>`. Without
the variable the endpoint is closed (401). It has its own security chain, so no user JWT is involved. No other
actuator endpoint is exposed. Every series has the tag `application="dotaops-backend"`.

| Metric | What it measures |
|---|---|
| `http_server_requests_seconds_{count,sum,max,bucket}` | Every request by `method`, `uri` (route), `status`, `outcome`. Buckets at 0.1, 0.25, 0.5, 1, 2.5 and 5 s for the latency SLO. |
| `http_client_requests_seconds_{count,sum,max,bucket}` | Outbound calls by `client_name` (host: OpenDota, Steam, Resend, Discord), `uri`, `status`, `outcome`. Buckets at 0.25, 1, 2.5, 5 and 10 s. The series appear after the first call. |
| `hikaricp_connections_{active,idle,pending,max,min,timeout_total}`, `hikaricp_connections_{acquire,usage,creation}_seconds_*` | The database pool. `pending` counts requests waiting for a connection. |
| `jvm_*`, `process_*`, `system_*` | Memory, threads, GC, CPU. |
| `dotaops_imports_queue{state}` | Imports `due` (waiting for a worker), `scheduled` (a later retry or a parse wait), `processing`, `retrying` (queued after a failed attempt). |
| `dotaops_imports_oldest_due_age_seconds` | How long the longest-waiting due import has waited. |
| `dotaops_imports_stuck` | Processing imports whose lease ended over 2 minutes ago: no worker takes them back. |
| `dotaops_imports_ready_recent`, `dotaops_imports_failed_recent{error_code}` | Imports finished in the last hour, failures by `match_imports.error_code` (`UNKNOWN` without one). |
| `dotaops_notifications_outbox{state}`, `dotaops_notifications_oldest_due_age_seconds`, `dotaops_notifications_stuck` | The same for the notification outbox. |
| `dotaops_notifications_delivered_recent{channel}`, `dotaops_notifications_failed_recent{channel}` | Delivered and given up on (dead letters) in the last hour, by channel. |
| `dotaops_frontend_errors_total{kind}` | Errors browsers reported (`error`, `unhandledrejection`). |

The queue gauges come from one database snapshot of both tables, which every backend instance reads the same way. The
snapshot is reused for `DOTAOPS_QUEUE_SNAPSHOT_TTL` (15 s). While the database does not answer, the gauges report NaN,
not zero.

A Prometheus scrape job for it:

```yaml
scrape_configs:
  - job_name: dotaops-backend          # any name: the rules select application="dotaops-backend"
    scheme: https
    metrics_path: /actuator/prometheus
    scrape_interval: 1m
    authorization:
      credentials: <DOTAOPS_METRICS_SCRAPE_TOKEN>
    static_configs:
      - targets: ["<backend host>"]
```

`ObservabilityIntegrationTest.everyMetricTheAlertsAndTheDashboardReadIsExported` reads every metric name from the rule
file and the dashboard and fails when the backend does not export it.

## 5. Frontend errors

`ErrorReporter` in the root layout listens for `error` and `unhandledrejection` on `window`. React reports render errors
that no error boundary caught there too. Each report goes to `POST {NEXT_PUBLIC_API_URL}/client-errors` with
`keepalive`, without cookies. It holds the kind, the message, the stack, the page path without its query string, and
the build from `NEXT_PUBLIC_APP_RELEASE` (optional). Query strings and fragments are cut from every URL, and tokens and
email addresses are removed before sending. Each distinct error is sent once, at most ten per page load. Errors from
other origins' scripts (`Script error.`) and browser extensions are ignored.

The backend accepts reports without a login: at most 30 per IP address in 10 minutes (429 `RATE_LIMITED` after that),
with a fixed `kind`, size limits and a `release` of letters, digits, `.`, `_` and `-`. It cleans the texts again, logs
one `WARN` line on the `dotaops.frontend` logger and counts `dotaops_frontend_errors_total`. Nothing goes to a third
party.

Tests: `error-reporting.test.ts`, `ClientErrorRecorderTest`, `ObservabilityEndpointsTest` (202 without login, 400 for an
unknown kind, a long message or a bad release, 429 after 30 reports).

## 6. Service level objectives

Each SLO is measured over 30 days. Demo traffic is low, so the error and latency alerts also require at least one
request a minute; otherwise a single failed request on an idle backend would page.

| SLO | Definition (good events / all events) | Objective | Source | Action threshold |
|---|---|---|---|---|
| API availability | API requests (all routes but `/actuator/**`) not answered with 5xx | 99.5 % | `http_server_requests_seconds_count` | **Critical** `DotaOpsApiErrorBudgetFastBurn`: over 7.2 % 5xx in the last hour and the last 5 minutes (14.4× burn, 2 % of the budget in an hour). **Warning** `DotaOpsApiErrorBudgetSlowBurn`: over 3 % in 6 hours and 30 minutes (6×). **Critical** `DotaOpsBackendDown`: the scrape fails for 5 minutes. |
| API latency | API requests answered within 1 s | 95 % | `http_server_requests_seconds_bucket{le="1.0"}` | **Warning** `DotaOpsApiSlow`: over 10 % slower than 1 s in 30 minutes, for 15 minutes. |
| Import freshness | Minutes in which the oldest due import has waited under 5 minutes | 99 % | `dotaops_imports_oldest_due_age_seconds`, `dotaops_imports_stuck`, `dotaops_imports_*_recent` | **Warning** `DotaOpsImportQueueBehind`: over 10 minutes for 10 minutes. **Critical** `DotaOpsImportStuck`: any stuck import for 5 minutes. **Warning** `DotaOpsImportFailureSpike`: at least 5 failures and more failures than successes in the last hour, for 10 minutes. |
| Notification delivery | Minutes in which the oldest due notification has waited under 5 minutes, and no notification given up on | 99 % | `dotaops_notifications_oldest_due_age_seconds`, `dotaops_notifications_stuck`, `dotaops_notifications_failed_recent` | **Warning** `DotaOpsNotificationQueueBehind`: over 5 minutes for 10 minutes. **Critical** `DotaOpsNotificationStuck`: any stuck row for 5 minutes. **Warning** `DotaOpsNotificationDeadLetters`: any dead letter in the last hour. |
| Database pool (protects availability and latency) | Requests that got a connection without waiting | no objective of its own | `hikaricp_connections_pending`, `hikaricp_connections_timeout_total` | **Warning** `DotaOpsDbPoolSaturated`: requests waiting for 5 minutes. **Critical** `DotaOpsDbPoolTimeouts`: any request that got no connection in time. |
| Frontend errors (a guard, not an SLO) | Errors browsers report | – | `dotaops_frontend_errors_total` | **Warning** `DotaOpsFrontendErrorSpike`: over 20 in 10 minutes. |

The dashboard's top row shows the 30-day values of the first two SLOs and the two queue ages.

## 7. Alerts and runbooks

Every alert has `severity` (`critical` or `warning`), `slo`, a summary and a link to its section below. Start with the
dashboard, then the logs (filter by `correlationId`, `job`, `importId` or `notificationId`).

### Backend down

No series from the backend has arrived for 5 minutes, so the scrape is failing. The alert reads the backend's own
`process_uptime_seconds` rather than `up`, whose job label depends on the scraper. Check the hosting platform: is the
service running, did a deploy fail, did the free plan put it to sleep (the keep-alive job in
[hosted-demo.md](../how-to/hosted-demo.md) §4.5)? `GET /actuator/health/liveness` tells a broken process apart from one that is
only not ready. A wrong or missing `DOTAOPS_METRICS_SCRAPE_TOKEN` also
looks like this: the scrape gets 401.

### API errors

Too many 5xx answers. On the dashboard, find the routes (`uri`) and the `exception` tag; in the logs, `ERROR` lines with
a `correlationId`. A deploy just before the start is the first suspect (roll back). A database problem shows as the
pool alerts or a down readiness at the same time.

### API slow

Over 10 % of requests take longer than 1 s. "Slowest routes" on the dashboard names the route; the pool panel shows
whether requests wait for connections. Check the query budget of that route ([query-budget.md](query-budget.md)) and the
database's load.

### DB pool

Requests wait for a database connection, or gave up waiting. Find what holds connections: long transactions (the
`usage` time), a slow query, or an outside call made inside a transaction. On Supabase, check the connection count and
slow queries. A short-term fix is `DB_POOL_MAX_SIZE` within the database's connection limit.

### Imports stuck

An import is `processing` with a lease that ended over two minutes ago, so no worker is running. Check that the import
worker is on (`DOTAOPS_IMPORT_WORKER_ENABLED`) and that its log lines (`job=match-import-worker`) appear. A running
worker takes the row back on its next poll, and the attempt cap ends rows that keep crashing it
(`PROCESSING_ABANDONED`).

```sql
select id, dota_match_id, attempt_count, lease_expires_at, correlation_id
from public.match_imports
where status = 'processing' and lease_expires_at < now() - interval '2 minutes';
```

### Imports behind

Due imports wait over 10 minutes. The worker runs but cannot keep up, or OpenDota is slow or rate limited: check the
outbound panel for OpenDota errors and `dotaops_imports_failed_recent{error_code="RATE_LIMITED"}`. Many queued
"Import my recent matches" requests also fill the queue; it empties on its own.

### Imports failing

More imports failed than succeeded in the last hour. The `error_code` names the cause: `RATE_LIMITED`,
`PROVIDER_UNAVAILABLE` or `PROVIDER_TIMEOUT` (OpenDota; wait, or set `OPENDOTA_API_KEY`), `MATCH_NOT_FOUND` (wrong ids),
`INVALID_PROVIDER_RESPONSE` (a changed payload: look at the import's events), `SIDE_*` (organizer decisions).

### Notifications stuck

Like stuck imports, for the outbox: check the notification worker (`DOTAOPS_NOTIFICATION_WORKER_ENABLED`, log lines
with `job=notification-outbox-worker`).

### Notifications behind

Due notifications wait over 5 minutes. Check that the worker runs, and the outbound panel for Resend or Discord errors
or rate limits.

### Notifications failed

Notifications were given up on in the last hour (`status = 'failed'`). The row's `last_error` and the provider's log
lines say why: a wrong Resend or Discord setting, a user who blocked the bot, or an address that bounces. See
[notifications.md](notifications.md).

### Frontend errors

Browsers reported over 20 errors in 10 minutes. The `dotaops.frontend` log lines carry the page path, the message, the
stack and the build; a new frontend deploy is the first suspect.

## 8. How the alerts are tested

`ops/observability/prometheus/dotaops-rules.test.yml` feeds synthetic series to the rules and checks each alert: quiet
before the failure, firing during it. It simulates an error spike (and checks that probes and one lone failure on an
idle backend do not page), slow requests, a stuck import and a stuck notification, pool saturation and connection
timeouts, both queues falling behind, import failures outnumbering successes, dead letters, a frontend error spike and
a backend that stops answering (and checks that two missed scrapes do not page and a scrape that never worked does).
`backend-ci` runs `promtool check rules` and `promtool test rules` from the
`prom/prometheus:v3.16.0` image before the Java steps, so a rule that no longer fires fails the build. To run them
locally from `ops/observability/prometheus`:

```sh
docker run --rm -v "$PWD:/rules:ro" -w /rules --entrypoint promtool prom/prometheus:v3.16.0 test rules dotaops-rules.test.yml
```

A rule broken on purpose (the stuck import and pool thresholds raised to 50) fails both of its tests.

The backend tests show that the metrics those rules read follow the same failures:

- `ObservabilityIntegrationTest.theQueueGaugesShowStuckWaitingAndFailedWork`: a stuck import and notification, a
  waiting import and a failed one move the gauges, in the snapshot and in the scrape.
- `DatabaseHealthIntegrationTest.aSaturatedPoolShowsWaitingRequestsInThePendingMetric`: with every connection taken, a
  waiting request shows as `hikaricp_connections_pending`.
- `ObservabilityEndpointsTest.aFrontendErrorReportIsAcceptedWithoutLogin`: a report increments
  `dotaops_frontend_errors_total`.

## 9. Hosted setup (owner's steps)

1. **Render.** Set the health check path to `/actuator/health/readiness`. Add `DOTAOPS_METRICS_SCRAPE_TOKEN` (32 or more
   random characters). JSON logs start with the next deploy from `main`, because the `Dockerfile` sets
   `DOTAOPS_LOG_FORMAT=ecs`.
2. **Metrics and alerts.** Any Prometheus-compatible service that can scrape an HTTPS address with a bearer token and
   load Prometheus rule files will do. The demo uses a free Grafana Cloud stack:
   - **Scrape:** Connections, Add new connection, Metrics Endpoint. URL
     `https://dotaops.onrender.com/actuator/prometheus`, authentication Bearer with the token (without the word
     `Bearer`), interval 1 minute. Grafana names the job `integrations/metrics_endpoint/<id>-<name>`, whatever name
     you give it; the rules and the dashboard select the `application` tag, so that does not matter. Check in Explore:
     `count by (job) ({application="dotaops-backend"})` returns one row.
   - **Rules:** Alerting, Alert rules, Import to Grafana-managed rules, Prometheus YAML file: `dotaops-rules.yml`, with
     the stack's Prometheus data source for the queries and as the target of the recording rules. Leave the recording
     rules running: the alerts read them. Imported rules are provisioned; to change one, edit the file and import it
     again.
   - **Dashboard:** Dashboards, New, Import: `dotaops-backend.json`, then pick the Prometheus data source at the top.
   - **Contact point:** Alerting, Contact points: an email address on the default contact point, then Test.
3. **Frontend (optional).** `NEXT_PUBLIC_APP_RELEASE` on Vercel names the build in frontend error reports.
