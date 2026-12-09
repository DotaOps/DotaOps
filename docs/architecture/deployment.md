# Deployment

Where each part of DotaOps runs.

> **Status:** current · **Verified:** 9 December 2026. The local column was run on that day. The hosted column
> was read from the settings of the Render service and the Vercel project, and from
> [hosted-demo.md](../how-to/hosted-demo.md).

## Two environments

| Part | Local development | Hosted demo |
| --- | --- | --- |
| Frontend | `npm run dev` on port 3000 | Vercel, `https://dotaops-frontend.vercel.app` |
| Backend | `mvnw spring-boot:run` on port 8080 | Render (Docker, Frankfurt), `https://dotaops.onrender.com` |
| Database | Local Supabase stack, port 54322 | Supabase project |
| Auth | Local Supabase stack, port 54321 | The same Supabase project |
| Storage | Local Supabase stack | The same Supabase project |
| Schema | Flyway, when the backend starts | Flyway, when the backend starts |

To set up the local column, follow [Run DotaOps locally](../tutorials/run-locally.md).

Both hosts build from the `main` branch. [Deploy a new version](../how-to/deploy.md) has the steps.

## The hosted demo

```mermaid
flowchart LR
  user["Browser"]
  subgraph vercel["Vercel"]
    web["Next.js frontend<br/>built from the main branch"]
  end
  subgraph render["Render, Frankfurt"]
    api["Spring Boot backend<br/>Docker image from backend/Dockerfile"]
  end
  subgraph supabase["Supabase project"]
    auth["Auth"]
    db[("PostgreSQL")]
    storage["Storage"]
    cron["pg_cron keep-alive"]
  end
  subgraph outside["Outside services"]
    opendota["OpenDota"]
    steam["Steam OpenID"]
    out["Resend and Discord"]
  end
  user -->|"HTTPS"| web
  user -->|"HTTPS"| auth
  user -->|"HTTPS"| api
  web -->|"HTTPS"| api
  api -->|"JDBC"| db
  api -->|"HTTPS"| storage
  api -->|"HTTPS"| outside
  cron -->|"health check every 10 minutes"| api
```

This is the deployment diagram of the hosted demo: a frame is a host, a box is what runs on it, and an arrow is a
connection with its protocol.

## What the free plans mean

- **The backend sleeps when idle.** Render stops a free service after 15 minutes without a request, and the next
  start takes minutes. The keep-alive job in the database prevents that.
- **The database is small.** Supabase's free plan allows 500 MB. The demo stores games without their raw payload
  to fit.
- **The project can pause.** A free Supabase project pauses after about a week without activity.

## Containers

Both applications have a `Dockerfile`, and `docker-compose.yml` starts the two of them together. It does not start a
database: the settings must point to a Supabase stack. This path was not tested for these pages.

## Settings

Every setting is an environment variable with a default in
`backend/src/main/resources/application.properties`. `.env.example` lists the names.
Secrets are set in the hosting dashboards and are never in the repository.

## Checks after a deployment

| Check | Expect |
| --- | --- |
| `GET /api/health` on the backend | `200` |
| `GET /actuator/health/readiness` | `200`, with the database reachable |
| Open `/turnirji` on the frontend | The tournament list loads |

## Where to look

| What | Where |
| --- | --- |
| Hosted demo: sizes, load procedure, keep-alive | [hosted-demo.md](../how-to/hosted-demo.md) |
| Health, metrics, alerts, the dashboard | [Monitoring](monitoring.md), then [observability.md](../reference/observability.md) |
| Branches and release rules | [release-baseline.md](../archive/release-baseline.md) (in Slovenian) |
| CI workflows | [.github/workflows/README.md](../../.github/workflows/README.md) |

Related decision: [Hosting on free plans](../decisions/0011-hosting.md).
