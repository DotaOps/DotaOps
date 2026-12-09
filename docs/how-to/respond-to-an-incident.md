# Respond to an incident

What to do, in order, when the hosted demo is down or behaves wrongly.

> **Status:** current · **Tested:** 9 December 2026 on a local stack at `f24a113`: the health checks, with the
> database stopped and started again. The hosts and the alerts were not exercised.

## In short

- **Find out what is broken before changing anything.** Three requests tell you which part it is.
- **Undo the last change first.** A deployment or a changed setting just before the start is the usual cause.
- **Write down what you saw and did.** The notes become the record of the incident.

## Step 1: which part is broken?

Send these three requests to the backend's address:

| Request | Healthy |
| --- | --- |
| `GET /actuator/health/liveness` | `200` with `{"status":"UP"}` |
| `GET /actuator/health/readiness` | `200` with `{"status":"UP"}` |
| `GET /api/public/tournaments` | `200` with a list |

Then read the result:

| Liveness | Readiness | API | The broken part | Go to |
| --- | --- | --- | --- | --- |
| No answer | No answer | No answer | The backend is down, asleep or still starting | [Backend down](#backend-down) |
| `200` | `503` | `500` | The backend cannot reach the database | [Database unreachable](#database-unreachable) |
| `200` | `200` | `500` | A fault in the code or the data | [Errors after a release](#errors-after-a-release) |
| `200` | `200` | `200` | The backend is fine; look at the frontend or a worker | [Other symptoms](#other-symptoms) |

The first request after a sleep of the free plan can take minutes. Wait once before you call it down.

## Backend down

1. Open the service on Render. Read its status and the last deployment.
2. For a **failed deployment**, read the deploy log, fix the cause, and deploy again.
3. A **crash at startup** shows in the log. Common causes are a missing or wrong setting and a migration that
   failed; the log names the setting or the migration.
4. If the last change caused it, [roll back](roll-back.md).

## Database unreachable

1. Open the project on Supabase. A paused or restarting project explains everything.
2. Check that the database password was not changed without changing `SUPABASE_DB_PASSWORD` on Render.
3. When the database is back, the backend recovers by itself. In the test it was ready again within seconds,
   without a restart.

## Errors after a release

1. Find the failing route and the error in the backend log. Every response has an `X-Request-Id` header; the log
   lines of that request carry the same value as `correlationId`.
2. If a release went out shortly before, [roll back](roll-back.md) first and investigate afterward.
3. If no release went out, look for a change of data or settings: a rotated secret, a full database, a provider
   that changed its answers.

## Other symptoms

| Symptom | Go to |
| --- | --- |
| Pages load, but sign-in fails | The Supabase project's auth settings, and the token settings in [Configuration](../reference/configuration-backend.md) |
| Imports stay queued or fail | [Recover stuck or failed imports](recover-stuck-imports.md) |
| Notifications are not sent | [Recover notifications](recover-notifications.md) |
| The site answers slowly | [observability.md](../reference/observability.md), "API slow" and "DB pool" |
| The frontend shows an error page, the API is fine | The last deployment on Vercel; [roll back](roll-back.md) |
| Data is missing or wrong | Stop and do not write. [Back up](back-up-and-restore.md) first, then investigate |

## Step 2: record it

Write these down while you work, in the issue or a note:

- When it started, and how you noticed.
- What the three requests answered.
- What you changed, in order, with the time.
- What fixed it, and what is still unknown.

## Step 3: afterward

- Open an issue for the cause if it can happen again.
- Add the symptom to the "If it fails" table of the page that would have helped.
- If a guide was wrong or missing a step, correct it and change its "Tested" date.

## How this page was checked

On a local stack, the database container was stopped while the backend ran:

- Liveness answered `200`, readiness `503` with `{"status":"DOWN"}`, and the API `500` with the code
  `INTERNAL_ERROR`.
- After the database started again, readiness answered `200` within seconds. The backend was not restarted.

The steps on Render, Vercel and Supabase were written from their settings and from
[observability.md](../reference/observability.md). No incident was simulated on the hosted demo.

## Related

- [Monitoring](../architecture/monitoring.md): the signals, the objectives and the dashboard on one page
- [observability.md](../reference/observability.md): logs, metrics, the alerts and what each means
- [Deployment](../architecture/deployment.md): which part runs where
- [Deploy a new version](deploy.md), [Roll back a release](roll-back.md)
