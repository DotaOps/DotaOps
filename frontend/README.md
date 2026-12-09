# DotaOps frontend

The Next.js web app of DotaOps: the public tournament and statistics pages, and the signed-in pages for players,
captains, organizers and admins. It reads and writes data through the Spring Boot API and uses Supabase only for
sign-in.

> **Status:** current · **Verified:** 9 December 2026 at `f24a113`

## Run it

You need Node.js and a running backend. [Run DotaOps locally](../docs/tutorials/run-locally.md) sets up everything.

From the repository root, in PowerShell:

```powershell
cd frontend
Copy-Item .env.example .env.local
npm ci --ignore-scripts
npm run dev
```

The app answers on `http://localhost:3000`. Open it by that name: on `http://127.0.0.1:3000` the page loads, but the
development server blocks its development resources for any other host name, and buttons and forms do not react.

`--ignore-scripts` is what CI uses. It skips the download of the Cypress binary; run `npx cypress install` once
before the first `npm run e2e`.

Fill in `.env.local` before the first start. Next.js reads it from this directory, not from the repository root.

| Variable | Value |
| --- | --- |
| `NEXT_PUBLIC_API_URL` | The API as the browser reaches it, `http://localhost:8080/api` |
| `NEXT_SERVER_API_URL` | The API as the Next.js server reaches it; the same value when both run on one machine |
| `NEXT_PUBLIC_SUPABASE_URL` | The Supabase API address |
| `NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY` | The publishable (anon) key of that Supabase project. `NEXT_PUBLIC_SUPABASE_ANON_KEY` is read when this one is empty. |
| `DOTAOPS_DRAFT_MODEL_PATH` | Server-only and optional: another draft model file. Empty uses `public/models/draft_best.json`. |
| `DOTAOPS_PROXY_KEY` | Server-only. Leave it empty unless the app runs on a host such as Vercel; `.env.example` explains it. |

Only values that may be public belong in a `NEXT_PUBLIC_` variable. Never put a service role key or a database
password in this file.

## Test it

Run these from `frontend/`. CI runs the first four on Node.js 24.

| Command | What it checks |
| --- | --- |
| `npm run lint` | ESLint |
| `npm run typecheck` | TypeScript, without emitting files |
| `npm test` | The unit tests in `src/**/*.test.ts`, with Node's own test runner |
| `npm run build` | The production build |
| `npm run e2e` | The Cypress specs in `cypress/e2e/`, against `http://localhost:3000` |

- `npm test` relies on Node's built-in TypeScript support, which Node.js 20 does not have.
- The Cypress specs that sign in expect the local demo seed and use its logins from `cypress.config.ts`. Override
  them with `CYPRESS_DEMO_PLAYER_EMAIL`, `CYPRESS_DEMO_ORGANIZER_EMAIL` and `CYPRESS_DEMO_PASSWORD`.
- The seed has no admin login. The admin-only specs skip themselves unless `CYPRESS_DEMO_ADMIN_EMAIL` is set.
- `npm run e2e:open` opens the interactive Cypress runner.

## Where things are

| Path | Contents |
| --- | --- |
| `src/app/` | Pages and route handlers (App Router). The page routes are Slovenian: `/turnirji`, `/ekipe`, `/analitika`, `/obvestila`, `/organizator`. |
| `src/app/api/steam/` | The route handler that carries Steam login, logout and Steam-session API calls to the backend |
| `src/components/` | Shared components |
| `src/lib/api.ts` | The client for the Spring Boot API |
| `src/lib/supabase/` | Supabase browser and server clients |
| `src/lib/route-access.ts` | Which pages need a login or a role. It only steers navigation; the backend enforces access. |
| `src/proxy.ts` | Refreshes the Supabase session cookies on each request |
| `cypress/e2e/` | End-to-end specs |

More documentation: the [documentation index](../docs/README.md).
