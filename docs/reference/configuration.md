# Configuration

> **Status:** current · **Verified:** 9 December 2026 against `application.properties`, `.env.example` and the
> frontend source at `f24a113`

Every setting of DotaOps is an environment variable. This page says where they are read and which ones you must
set; two more pages list them all.

## In short

- The backend has 105 variables (5 only for the season loader) and the frontend has 10. Every backend variable
  has a default or may stay empty.
- A local run needs one line in `.env` and two in `frontend/.env.local`.
- A secret never has the prefix `NEXT_PUBLIC_`. Everything with that prefix is sent to the browser.

## The lists

| Page | Variables |
| --- | --- |
| [Backend: core](configuration-backend.md) | Server, database, sign-in, Steam, images, limits, monitoring |
| [Backend: workers](configuration-workers.md) | Imports, OpenDota, notifications, email, Discord, the season loader |
| This page | Frontend, tests and tools |

## Where a value comes from

| Part | It reads | Notes |
| --- | --- | --- |
| Backend | The process environment, then `.env` in the repository root | The environment wins. The file is optional |
| Frontend | The process environment, then `frontend/.env.local` | Next.js does not read the root `.env` |
| Docker images | Build arguments for the frontend's `NEXT_PUBLIC_` values | They are fixed when the image is built |
| Hosted demo | The settings of Render and Vercel | See [Deployment](../architecture/deployment.md) |

`.env.example` in the repository root is written for a hosted Supabase project. For a local stack, follow
[Run DotaOps on your computer](../tutorials/run-locally.md) instead of copying it.

## What you must set

| To get | Set |
| --- | --- |
| A local backend | `NEXT_PUBLIC_SUPABASE_URL` (the local stack's address), so that sign-in tokens are accepted |
| A local frontend | `NEXT_PUBLIC_SUPABASE_URL` and `NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY` |
| A hosted backend | The database address, user and password; the token settings; `CORS_ALLOWED_ORIGIN_PATTERNS` |
| Sign-in with Steam | The `STEAM_` variables; on https, a session secret of at least 32 bytes |
| Image uploads | `SUPABASE_SERVICE_ROLE_KEY` |
| Email or Discord | The channel's switch and its key; a channel with incomplete settings stays off |

## Frontend

| Variable | Default | Sent to the browser | Purpose |
| --- | --- | --- | --- |
| `NEXT_PUBLIC_SUPABASE_URL` | none | Yes | Address of the Supabase project |
| `NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY` | none | Yes | Public key of the project |
| `NEXT_PUBLIC_SUPABASE_ANON_KEY` | none | Yes | Older name of the public key; read when the other is not set |
| `NEXT_PUBLIC_API_URL` | none | Yes | Address of the backend API for the browser |
| `NEXT_SERVER_API_URL` | none | No | Address of the backend API for the frontend server |
| `INTERNAL_API_URL` | none | No | Older name of `NEXT_SERVER_API_URL` |
| `NEXT_PUBLIC_APP_RELEASE` | none | Yes | Build name that browser error reports carry |
| `DOTAOPS_PROXY_KEY` | empty | No | **Secret.** Must equal the backend's value; see the core list |
| `STEAM_SESSION_COOKIE_NAME` | `dotaops_steam_session` | No | Must equal the backend's value |
| `DOTAOPS_DRAFT_MODEL_PATH` | none | No | Another location of the draft model file |

`COMPOSE_NEXT_SERVER_API_URL` is read only by `docker-compose.yml`: the backend's address inside the Docker network.

## Tests and tools

| Variable | Read by | Purpose |
| --- | --- | --- |
| `CYPRESS_DEMO_PLAYER_EMAIL`, `CYPRESS_DEMO_ORGANIZER_EMAIL`, `CYPRESS_DEMO_PASSWORD` | `frontend/cypress.config.ts` | Logins for the specs that sign in. The defaults are the local demo seed |
| `CYPRESS_DEMO_ADMIN_EMAIL` | `frontend/cypress.config.ts` | Admin login. Empty: the admin specs skip themselves |
| `CYPRESS_HOSTED_SMOKE` | `frontend/cypress.config.ts` | `true` for the sign-in smoke on the hosted app |
| `DOTAOPS_RECOMPUTE_TOKEN` | `tools/replay/recompute.py` | **Secret.** Bearer token for the organizer analytics check |
| `DOTAOPS_LATENCY_TOKEN`, `DOTAOPS_LATENCY_PLAYER_TOKEN` | `tools/replay/latency.py` | **Secret.** Bearer tokens for the protected routes |
| `DOTAOPS_LATENCY_REMOTE_BASE` | `tools/replay/latency.py` | Address of a hosted backend to measure |
| `DOTAOPS_HOSTED_DB_URL`, `DOTAOPS_HOSTED_DB_USER`, `DOTAOPS_HOSTED_DB_PASSWORD` | `scripts/hosted-demo.ps1` | **Secret.** The hosted database, for loading the demo |
| `DATABASE_URL` | `scripts/seed-demo.ps1` | The database that gets the demo seed |
| `SUPABASE_PROJECT_REF` | Nothing in the code | A note in `.env.example` for the Supabase command line |

## Rules

- Never commit `.env` or `frontend/.env.local`. Both are ignored by Git.
- A new backend setting gets a default in `application.properties` and a line in `.env.example`.
- A new secret is also added to [Rotate a secret](../how-to/rotate-a-secret.md).

## How this page was built

Every `${NAME}` in `application.properties` and `application-replay.properties`, every `process.env` read under
`frontend/`, and every name in `.env.example` was listed by a script and compared with these three pages.
