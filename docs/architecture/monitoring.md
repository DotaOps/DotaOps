# Monitoring

How you can tell that DotaOps is healthy: what the backend reports, which objectives it is held to, and where the
dashboard and the alerts come from.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- The backend reports health, metrics and logs. A Prometheus-compatible service reads the metrics every minute.
- The dashboard and the 13 alert rules are files in `ops/observability/`. The hosted demo loads them into Grafana Cloud.
- Four service level objectives say what "healthy" means. CI tests every alert rule with simulated failures.

## How the parts connect

```mermaid
flowchart LR
    browser[Browser] -->|errors| api[Spring Boot backend]
    api -->|JSON logs| render[Render log view]
    grafana[Grafana Cloud] -->|scrapes /actuator/prometheus every minute| api
    rules[dotaops-rules.yml] --> grafana
    board[dotaops-backend.json] --> grafana
    grafana -->|alert by email| owner([Owner])
    render -.->|health check on readiness| api
```

## What the backend reports

| Signal | Where | Notes |
| --- | --- | --- |
| Health | `/actuator/health/liveness`, `/actuator/health/readiness`, `/api/health` | Readiness includes the database; liveness does not |
| Metrics | `GET /actuator/prometheus` | Needs the bearer token `DOTAOPS_METRICS_SCRAPE_TOKEN`; closed when the variable is empty |
| Logs | Standard output | JSON with `DOTAOPS_LOG_FORMAT=ecs`, which the Docker image sets; secrets are removed by `LogRedaction` |
| Request id | The `X-Request-Id` header | The same id is in the logs, on queued rows and in the audit log |
| Frontend errors | `POST /api/client-errors` | The browser reports uncaught errors; the backend logs and counts them |

The metrics cover HTTP requests, outbound calls, the database pool and the JVM. `QueueMetrics` adds the state of
both queues: how many rows wait, how long the oldest one has waited, and how many are stuck.

## What "healthy" means

Each objective is measured over 30 days.

| Objective | Target | Alerts that guard it |
| --- | --- | --- |
| API availability: requests not answered with `5xx` | 99.5 % | `DotaOpsBackendDown`, `DotaOpsApiErrorBudgetFastBurn`, `DotaOpsApiErrorBudgetSlowBurn` |
| API latency: requests answered within 1 s | 95 % | `DotaOpsApiSlow` |
| Import freshness: the oldest due import waits under 5 minutes | 99 % | `DotaOpsImportStuck`, `DotaOpsImportQueueBehind`, `DotaOpsImportFailureSpike` |
| Notification delivery: the oldest due notification waits under 5 minutes | 99 % | `DotaOpsNotificationStuck`, `DotaOpsNotificationQueueBehind`, `DotaOpsNotificationDeadLetters` |

Three more alerts guard no objective of their own: `DotaOpsDbPoolSaturated`, `DotaOpsDbPoolTimeouts` and
`DotaOpsFrontendErrorSpike`. Five of the 13 alerts are critical; the rest are warnings.

## The dashboard

`ops/observability/grafana/dotaops-backend.json` is one Grafana dashboard, "DotaOps backend", with six rows:

| Row | What it shows |
| --- | --- |
| Service level objectives | The 30-day availability and latency, and the age of the oldest due import and notification |
| HTTP | Requests by status, the `5xx` ratio, latency percentiles, the slowest routes, outbound calls |
| Database pool | Connections, the wait for a connection, timeouts |
| Imports | The queue, the oldest due and stuck imports, imports finished in the last hour |
| Notifications | The outbox, the oldest due and stuck rows, delivered and failed in the last hour |
| Frontend and runtime | Frontend errors, JVM heap, CPU |

## Rules

- Metric tags carry route templates and fixed values, never ids, addresses or keys.
- While the database does not answer, the queue metrics report "not a number", not zero.
- The error and latency alerts need at least one request a minute, so one failed request on an idle demo does not
  alert.
- Frontend error reports go to the backend only, not to a third-party service.

## How it is tested

| What | Test |
| --- | --- |
| Each alert is quiet before a failure and fires during it | `dotaops-rules.test.yml`, run by `promtool` in the backend CI workflow |
| Every metric that the rules and the dashboard read is exported | `ObservabilityIntegrationTest` |
| Health answers when the database or the process fails | `ObservabilityEndpointsTest`, `DatabaseHealthIntegrationTest` |
| Secrets do not reach the logs | `LogRedactionTest`, `StructuredLogRedactionTest` |

## Limits

- The dashboard and the rules are files. Loading them into Grafana Cloud is a manual step of the owner.
- This page was checked against the files and the code. The Grafana Cloud account of the hosted demo was not opened.
- No tracing: one request is followed through the logs and the audit log by its request id.

## Where to look

| What | Where |
| --- | --- |
| Metrics, redaction, request ids | `backend/src/main/java/si/um/feri/dotaops/backend/common/observability/` |
| Alert rules and their tests | `ops/observability/prometheus/` |
| Dashboard | `ops/observability/grafana/dotaops-backend.json` |
| Settings | [Backend configuration](../reference/configuration-backend.md), "Monitoring" |
| Every metric, each alert's runbook, the Grafana Cloud setup steps | [observability.md](../reference/observability.md) |
| When an alert fires | [Respond to an incident](../how-to/respond-to-an-incident.md) |

Why it is built this way: [monitoring starts from objectives](../decisions/0029-monitoring-as-tested-files.md).
