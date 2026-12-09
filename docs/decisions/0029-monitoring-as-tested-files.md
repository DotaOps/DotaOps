# 29. Monitoring starts from objectives and is kept as tested files

> **Status:** accepted · **In force since:** migration V56 and the files in `ops/observability/` · **Recorded:** 9 December 2026

## Context

The backend does part of its work without a request: imports and notifications. A failure there shows on no
page. The demo is also idle most of the time, so a rule such as "alert on any error" would alert on a single
failed request.

## Decision

- **Objectives first.** Four service level objectives say what "healthy" means: API availability, API latency,
  import freshness and notification delivery.
- **Alerts guard objectives.** Ten of the 13 alert rules belong to one of the four; three watch the database pool
  and frontend errors.
- **Files, not clicks.** The rules and the dashboard are files in `ops/observability/`.
- **Tested.** CI runs every rule against a simulated failure: quiet before it, firing during it.
- **One id, no tracing.** A request id links the logs, the audit log and the rows that the request queued.
- **Frontend errors go to the backend**, not to a third-party service.

## Alternatives

| Option | Why not |
| --- | --- |
| Alerts on raw thresholds, such as any `5xx` | One failed request on an idle demo would alert; the rules need at least one request a minute |
| Dashboards and alerts built by hand in the hosted tool | Nothing to review, version or test |
| Distributed tracing | One backend process; the request id already follows a request into its queued work |

## Consequences

- An alert rule cannot be merged if it does not fire on its own failure case.
- Loading the files into Grafana Cloud is a manual step. The files in the repository and the hosted setup can
  drift apart.
- The objectives are measured over 30 days. The demo has too little traffic for the numbers to mean much.
- The metrics endpoint is closed until a scrape token is set.

## Evidence

| What | Where |
| --- | --- |
| Description | [Monitoring](../architecture/monitoring.md), [observability.md](../reference/observability.md) |
| Files | `ops/observability/prometheus/dotaops-rules.yml`, `dotaops-rules.test.yml`, `ops/observability/grafana/dotaops-backend.json` |
| Tests | `ObservabilityIntegrationTest`, `ObservabilityEndpointsTest`; `promtool` in the backend CI workflow |
| The issue | "46. Uvedi observability, health, metrics in SLO" |
