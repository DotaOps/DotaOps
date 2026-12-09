# 11. The demo is hosted on free plans, with a keep-alive

> **Status:** accepted · **Recorded:** 9 December 2026

## Context

The project needs a public demo that a grader can open without installing anything. It has no budget. The demo
must hold a full professional season of games.

## Decision

| Part | Host |
| --- | --- |
| Frontend | Vercel |
| Backend | Render |
| Database, auth and storage | One Supabase project |

All three are on free plans. A `pg_cron` job in the database calls the backend's health endpoint every
10 minutes, so that Render does not put the backend to sleep.

## Alternatives

| Option | Why not |
| --- | --- |
| One virtual machine with Docker Compose | It costs money and needs patching, backups and certificates |
| Free plans without a keep-alive | The first request after 15 idle minutes waits minutes for the backend to start |
| An outside uptime service as the keep-alive | One more account; the database can already do it |

## Consequences

- **The database is limited to 500 MB.** The demo stores games without their raw payload
  ([Stored game data](../features/match-import-data.md)).
- **The keep-alive uses almost all free instance hours** of the Render workspace. It works only while the backend
  is the workspace's only free service.
- **The Supabase project pauses** after about a week without activity. It must be opened before a demo.
- The frontend and the backend are on different domains. The Steam session cookie therefore goes through the
  frontend's route handler.

## Evidence

| What | Where |
| --- | --- |
| Sizes, limits and the keep-alive job | [hosted-demo.md](../how-to/hosted-demo.md) |
| Description | [Deployment](../architecture/deployment.md) |
