# Hosted demo: size, load procedure and defense checklist

Prepared on 4 December 2026 for phase 5 of [analytics-data-plan.md](../plans/analytics-data-plan.md), whose exit criterion is: "The full replay loads into the hosted demo within the free-plan size, and every validation check passes." Everything here was measured on the local Supabase stack. Nothing was sent to a hosted project; the steps that touch one wait for the owner's approval (section 6).

## 1. Verdict

**A clean replay fits the 500 MB free plan with room to spare.** A fresh database with all 42 migrations and the full 2026 season (8 events, 905 games, `stub` retention, the V42 game-page data) is **163 MB** on the local stack (rebuilt on 6 December 2026; 132 MB before V42). On a new hosted project, which starts at about 40–60 MB according to Supabase, expect roughly **190–215 MB**, plus about 0.5 MB per game the PLAYER account imports later. That is about 40% of the quota.

The local development database (335 MB) is not a good guide. Three quarters of it is test leftovers and the audit trail of repeated reprocessing (section 2.1).

If space ever gets tight, the audit rows written by the replay's game imports are the one large lever. Trimming them takes a clean load from 132 MB to 45 MB (section 2.4).

## 2. Measurements

Free-plan rule (Supabase docs, "Understanding Database and Disk Size"): the project goes **read-only when the database size passes 500 MB**. The database size is the sum of `pg_database_size` over every database in the cluster. WAL and disk size don't count. A new project already holds about 40–60 MB of extensions and Supabase schemas.

### 2.1 Local development database (as found)

`postgres` on 127.0.0.1:54322: **335 MB**. Of that, `public` is 320 MB, `auth` 2.5 MB and `storage` 0.4 MB.

| Table | Rows | Heap | TOAST | Indexes | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| `audit_log` | 73,690 | 102 MB | 136 MB | 15 MB | **253 MB** |
| `match_players` | 10,575 | 18 MB | 6 MB | 4 MB | 28 MB |
| `match_games` | 1,583 | 3.5 MB | 6.8 MB | 0.9 MB | 11 MB |
| `match_imports` | 1,573 | 1.5 MB | 6.8 MB | 0.9 MB | 9 MB |
| `match_game_objectives` | 22,902 | | | | 6 MB |
| `match_game_draft` | 21,672 | | | | 4.8 MB |
| `mv_*` (four views) | | | | | 0.6 MB |

What does not belong in a demo:

- 424 tournaments, of which only 8 are the season. The other 14 tagged `replay:*` come from tests.
- 1,583 games: 905 from the season, 42 in test replay tournaments and 347 standalone imports.
- 668 imports that kept full raw payloads, from before `stub` existed and from development.
- 1,410 auth users:
  - 1,135 `@integration.test`
  - 273 `@replay.dotaops.local` (local logins for replayed pros, with SQL-set passwords)
  - 2 `@dotaops.local`
- An audit log that recorded every reprocessing of the season (hero sync, normalizer v2) and every development import with its full raw rows.

Development imports with full raw retention cost about **470 kB per game**, measured over 177 such games:

| Where | Per game |
| --- | ---: |
| `match_imports` | 37 kB |
| `match_games` | 37 kB |
| `match_players` | 39 kB |
| Audit copies of those rows | 360 kB |

Use this figure for the PLAYER account's own imports, which use `live` + `full`.

### 2.2 Clean load (what the hosted demo would hold)

Measured on a throwaway database in the local container, built like a new project:

1. Supabase's own schemas (`auth`, `storage`, `extensions`, …) restored without the app's schemas.
2. Flyway V1–V39 (V1–V42 since the rebuild of 6 December 2026, below).
3. The full replay.

`scripts/hosted-demo.ps1 -Action Reference` repeats exactly this (section 4.1). Three independent loads gave the same result.

- **Database: 132 MB**, of which `public` is 119 MB. The empty Supabase schemas account for 11 MB of it locally.
- Time: 69–93 s locally. That includes the 39 migrations, which take 1.7 s. Exit code 0 every time.
- Replay report:
  - 163 profiles, 38 teams, 240 memberships, 121 registrations, 427 series.
  - 905 games linked and 905 imported, with 0 winner mismatches.
  - The 10 known series with games missing from OpenDota are stored without a winner.
- Validation on the clean load:
  - `recompute_db.py`: 50,413 of 50,413 values match.
  - `recompute_advanced.py`: 185,525 of 185,525 values match.

**Rebuilt on 6 December 2026** with V40–V42 and the public analytics work (phases 0–5): the replay took 85 s, the
database is **163 MB** (`audit_log` 82 MB, `match_players` 18 MB, `match_player_timelines` 18 MB, `match_game_kills`
11 MB), `recompute_db.py` matches 50,413 of 50,413 values and `recompute_advanced.py`, now with the V42 data,
253,400 of 253,400. The table below is from the 132 MB load before V42.

| Table | Rows | Heap | TOAST | Indexes | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| `audit_log` | 33,578 | 53 MB | 21 MB | 5.9 MB | **81 MB** |
| `match_players` | 9,050 | 17 MB | – | 3.6 MB | 21 MB |
| `match_game_objectives` | 22,902 | 2.7 MB | – | 2.8 MB | 5.5 MB |
| `match_game_draft` | 21,672 | 2.1 MB | – | 2.2 MB | 4.4 MB |
| `match_games` | 905 | 1.7 MB | – | 0.6 MB | 2.4 MB |
| `match_imports` | 905 | 1.1 MB | – | 0.5 MB | 1.6 MB |
| `match_import_events` | 2,715 | | | | 0.7 MB |
| `matches`, `match_slots`, registrations, profiles, teams, members | | | | | 1.8 MB together |
| `mv_hero_metrics`, `mv_player_metrics`, `mv_team_metrics`, `mv_tournament_metrics` | 798 / 609 / 121 / 8 | | | | 0.5 MB together |

Where the space goes:

- **`audit_log` is 61% of the load.** The audit triggers store the whole old and new row as JSON. Per game, the import writes:
  - one insert and one update of each of the 10 player rows (17 MB + 26 MB over the season);
  - ten updates of the game row (16 MB);
  - four updates of the import row (6.5 MB).

  The structure audit (tournaments, series, profiles, teams) is under 1.5 MB.
- **Raw payloads are already negligible** with `stub` retention:
  - `match_games.raw_response`: 0.2 MB
  - `normalized_payload`: 0.3 MB
  - `match_players.raw_player`: 0.9 MB

  The largest JSON in `match_players` is `benchmarks` (7.1 MB), which the benchmark cohorts use, then `items` (2.2 MB).
- Indexes are about 16 MB across `public`. Dropping any of them would save little and slow the analytics.

### 2.3 Hosted estimate and headroom

| Item | Size |
| --- | ---: |
| New project, empty (Supabase docs) | 40–60 MB |
| Clean replay with the V42 game-page data, without the local Supabase schemas (163 − 11; rebuilt 6 December 2026) | ~152 MB |
| **Total after the load** | **~190–215 MB** |
| Own imports of the PLAYER account, full retention | ~0.5 MB per game (50 games ≈ 25 MB) |
| A second load run (organizer staff, section 4.3) | under 1 MB |
| Free-plan limit | 500 MB |

Headroom after the load and 50 own games: about 260 MB. One thing to avoid on the hosted demo: `DOTAOPS_REPLAY_REIMPORT=true`. A reimport reprocesses all 905 games and adds about another 60–80 MB of audit rows each time. That is how the local database grew.

### 2.4 Options if it gets tight

All three were measured on the throwaway clean load (132 MB):

| Option | Result | Cost |
| --- | --- | --- |
| `vacuum full` on `audit_log`, `match_players`, `match_games`, `match_imports`, `match_game_objectives`, `match_game_draft` | 132 → 122 MB | Locks each table while it runs; run before the demo opens. |
| Delete the audit rows of the replay's game imports, then `vacuum full public.audit_log` | 132 → **45 MB** | Removes the per-row audit of a machine load. The audit of structure writes (tournaments, series, profiles, teams) stays. Rows: `table_name in ('public.match_players', 'public.match_games', 'public.match_imports')`, 32,580 rows, 66 MB. Since V53 the log is append-only: run the delete in a transaction that first calls `select set_config('dotaops.audit_maintenance', 'on', true);`. New rows are smaller too, because V53 redacts the raw payloads. |
| Drop indexes | Not worth it: about 16 MB in total | Slower analytics. |

Raw payload columns can't be dropped for more space: with `stub` they hold under 2 MB. The audit trim is the only lever that matters, and it is not needed at the projected size.

## 3. Assumptions that differ on hosted Supabase

| Topic | Local stack | Hosted free plan | What the procedure does |
| --- | --- | --- | --- |
| Connection | `127.0.0.1:54322`, user `postgres` | The direct host `db.<ref>.supabase.co` is IPv6-only on the free plan. The shared pooler `aws-<n>-<region>.pooler.supabase.com` is IPv4: session mode on 5432, transaction mode on 6543. The user is `postgres.<ref>`. | Use the **session pooler, port 5432**. Transaction mode does not support the prepared statements pgjdbc uses, and Flyway needs a session. The script refuses 6543. |
| SSL | Off | Expected | `?sslmode=require` on the JDBC URL, which the script requires. psql in the local container has libpq with SSL (checked). The Python recompute scripts use `pgwire.py`, which has no TLS and refuses remote hosts. They are never pointed at the hosted database; the fingerprint carries their result over (section 4.4). |
| Statement timeout | None | The `postgres` role is capped by the global 2-minute timeout (`anon` 3 s, `authenticated` 8 s). | No effect. The slowest of the load's ~107,000 statements took **79 ms**, the analytics refresh 68 ms. The structure transaction is long, but the timeout applies per statement. |
| Round trips | ~0.1 ms | ~20–50 ms per statement over the pooler | The first load issues about 107,000 statements, so expect **35–90 minutes**. A rerun issues about 11,000 statements (5–10 minutes). V42 adds six per game (three deletes and three batched inserts) and three batched catalog upserts, about 5,500 more round trips (2–5 minutes). The load is idempotent: if it breaks off, run it again. Imports left `processing` are reclaimed when their 2-minute lease expires. |
| Connections | Plenty | The session pooler's pool is small on the free plan. | The script runs the replay with `DB_POOL_MAX_SIZE=3`. |
| **Other import workers** | None | Any backend connected to the hosted database with the worker on (the default) claims queued imports. The claim does not look at the payload source (`MatchImportRepository`, `for update skip locked`). | **Stop every backend that points at the hosted database during the load**, or run it with `DOTAOPS_IMPORT_WORKER_ENABLED=false`. Otherwise a live worker can take replay games and fetch them from OpenDota with **full** raw retention, which costs size and API quota. |
| Auth schema | `postgres` is not a superuser locally either (same Supabase image) | Same role model | Migrations write to Supabase's schemas in three places: V12 creates `dotaops_create_profile_on_auth_user` on `auth.users`, and V15 and V32 insert storage buckets and create storage policies. They ran as `postgres` on the local stack, which has the same restrictions. **Not yet verified on a hosted project.** If one fails, the load stops at that migration before any data is written. |
| pgcrypto | In `extensions` | Preinstalled in `extensions` | V1's `create extension if not exists "pgcrypto"` is a no-op. The migrations use only the built-in `gen_random_uuid()`. No migration or loader calls `crypt()`, and no password is set by SQL on the hosted demo: GoTrue hashes the organizer's password, and the PLAYER login has none (section 5). |
| Postgres version | 15.19 | New projects may get a newer major version | The migrations are tested on 15 only. The load applies them first and stops at the first failure. To check before loading, set `[db] major_version` in `supabase/config.toml` to the hosted version on a scratch stack and run `-Action Reference`. |
| Remote guard | – | – | The replay refuses non-local hosts unless `DOTAOPS_REPLAY_ALLOW_REMOTE_DATABASE=true`. The script sets it only for `-Action Load`, and only for that process. |
| `.env` | Root `.env` is read by the backend | – | The script sets every `SUPABASE_DB_*` and `DOTAOPS_REPLAY_*` variable for the replay process, so values in `.env` or the shell cannot leak into the load. |

## 4. Load procedure

### 4.1 Tools

`scripts/hosted-demo.ps1` (PowerShell 5.1 or 7) has three actions:

- **Reference** builds the clean load locally in its own database `dotaops_reference` on the local stack, as in section 2.2, and applies the season's demo content (`tools/replay/content/<season>.sql`). It then runs `recompute_db.py` and `recompute_advanced.py` and writes the fingerprint to `tools/replay/reports/fingerprint-<season>-reference.txt`. It touches only that database.
- **Load** runs the replay against the hosted database, applies `supabase/post_flyway_hardening.sql` and the season's demo content, then runs Check. It needs `-ConfirmHostedLoad`.
- **Check** is read-only. It prints the hosted database's size and largest tables, and compares the fingerprint with the reference. It exits 1 on a mismatch or when the size exceeds `-SizeLimitMb` (default 450).

`tools/replay/fingerprint.sql` prints a row count and an MD5 per part:

- tournaments, series, games, player rows, draft, objectives, teams, memberships, pro profiles;
- the V42 game-page data: the patch and both curves per game, player timelines, kills, teamfights, and the heroes, items, abilities and patches catalogs;
- the four `mv_*` views.

The hashes cover business columns only: no generated ids, load timestamps or `refreshed_at`. Two loads from the same manifest, cache and backend version give equal fingerprints. The views count only tournament games, so the PLAYER account's own imports don't change them. A manual hero sync from OpenDota (`HeroSyncController`) can change the heroes part; the replay itself syncs heroes from the cache. So can the startup bootstrap (#158): the backend syncs from live OpenDota when the catalog is empty or was last confirmed more than `DOTAOPS_HERO_BOOTSTRAP_MAX_AGE` ago (7 days). It changes the fingerprint only if OpenDota's list differs from the cache, for example after a new hero. Set `DOTAOPS_HERO_BOOTSTRAP_ENABLED=false` on the backend host to keep the catalog exactly as loaded.

All actions need the local stack running: psql runs inside the `supabase_db_dotaops` container. The hosted connection comes only from the environment. Set it in the shell for the session, never in a file:

```powershell
$env:DOTAOPS_HOSTED_DB_URL = "jdbc:postgresql://aws-<n>-<region>.pooler.supabase.com:5432/postgres?sslmode=require"
```

```powershell
$env:DOTAOPS_HOSTED_DB_USER = "postgres.<project-ref>"
```

```powershell
$env:DOTAOPS_HOSTED_DB_PASSWORD = Read-Host "Database password"
```

The cache defaults to `replay-cache/` at the repository root. From a worktree, pass `-CacheDir` or set `DOTAOPS_REPLAY_CACHE_DIR`. The replay runs with `mvnw spring-boot:run` in `backend/` and compiles into `backend/target`; if another backend runs from that folder, pass `-BackendDir` with a separate copy of `backend/`.

### 4.2 Before the load (local)

1. Start the local stack (`supabase/README.md`) and build the reference from the commit that will run the demo:

   ```powershell
   .\scripts\hosted-demo.ps1 -Action Reference
   ```

   It must end with both recompute checks at 100% and write the reference fingerprint. Rebuild it after any change to migrations, the importer or the manifest.
2. Stop any backend that points at the hosted project (section 3, "Other import workers").

### 4.3 Load the hosted project

The project is new and empty, or one that may be wiped (section 6).

1. **First load.** This applies V1–V43 (V43 adds the tournament photo column), loads the season and refreshes the views:

   ```powershell
   .\scripts\hosted-demo.ps1 -Action Load -ConfirmHostedLoad
   ```

   It warns that no organizer exists yet; that is expected. Expect 35–90 minutes. If it breaks off, run it again.
2. **Start the backend against the hosted project**, with the worker on. Point the frontend at the hosted project: the Vercel environment holds `NEXT_PUBLIC_SUPABASE_URL` and the publishable key. The backend needs:
   - `SUPABASE_DB_*` from the variables above;
   - the project's `SUPABASE_JWT_ISSUER` / `SUPABASE_JWKS_URI`;
   - `SUPABASE_SERVICE_ROLE_KEY`;
   - the Steam settings in section 5;
   - the client-address settings for the public API rate limit: `DOTAOPS_TRUSTED_PROXIES` with the host's load balancer range, if the backend runs behind one, and, if the frontend runs on Vercel and the backend somewhere else, the same `DOTAOPS_PROXY_KEY` (32+ random characters) on the backend and in the Vercel environment (server-only, no `NEXT_PUBLIC_` prefix). Without the key, every server-rendered page counts against Vercel's address and guests share one budget ([security model](../reference/security-and-role-model.md) §12, rule 9).
   - monitoring ([observability.md](../reference/observability.md) §9): the host's health check path set to `/actuator/health/readiness`, and `DOTAOPS_METRICS_SCRAPE_TOKEN` (32+ random characters) if a Prometheus-compatible service scrapes the metrics. Without the token `/actuator/prometheus` stays closed. The Docker image logs JSON (`DOTAOPS_LOG_FORMAT=ecs`).

   If the host puts idle services to sleep, as Render's free plan does, also set up the keep-alive job in section 4.5.
3. **Create the organizer login** (section 5) and look up its profile id in the SQL editor:

   ```sql
   select p.id, p.role from public.profiles p join auth.users u on u.id = p.auth_user_id where u.email = '<organizer email>';
   ```

4. **Second load**, which adds the organizer as staff of the 8 tournaments. Stop the backend first, or start it with `DOTAOPS_IMPORT_WORKER_ENABLED=false`:

   ```powershell
   $env:DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID = "<profile id>"
   ```

   ```powershell
   .\scripts\hosted-demo.ps1 -Action Load -ConfirmHostedLoad
   ```

   Locally this rerun took 12 s and changed nothing but the 8 staff rows. Over the pooler, expect 5–10 minutes.
5. **Validate.**
   - `Check` must report a matching fingerprint (21 parts) and a size under 450 MB. This carries the reference's recompute results (50,413 and 253,400 values) over to the hosted copy.
   - Then run the API-level recompute against the backend that serves the hosted data. It reads only the cache and the API, so it needs no database access. Set the token first:

   ```powershell
   $env:DOTAOPS_RECOMPUTE_TOKEN = "<bearer token of the organizer, from the browser session>"
   ```

   ```powershell
   python -I tools/replay/recompute.py --season 2026 --api <backend url>
   ```

   It should match 12,505 of 12,505 values, as on the local stack.
   - Then the public analytics checks (public analytics plan, phase 6). They need no token and read only the cache and
     the API. The hosted database holds only the season, so `--unscoped` checks the season-wide scopes too. They go
     through the public rate limit (600 requests a minute) and wait when they reach it: about 250, 1,030 and 3,950
     requests, so roughly 15 minutes in all.

   ```powershell
   python -I tools/replay/recompute_stats.py --season 2026 --api <backend url> --unscoped --allow-remote-api
   ```

   ```powershell
   python -I tools/replay/recompute_games.py --season 2026 --api <backend url> --unscoped --allow-remote-api
   ```

   ```powershell
   python -I tools/replay/recompute_details.py --season 2026 --api <backend url> --unscoped --allow-remote-api
   ```

   On the clean local reference they matched 248,679, 2,426,814 (with all 40,725 win probability minutes) and
   331,273 values ([analytics-validation-results.md](../evidence/analytics-validation-results.md)); the hosted copy must match
   all of them too.
   - The guest Cypress specs against the hosted frontend, from `frontend/` (`API_URL` is the backend the frontend
     calls, with `/api`):

   ```powershell
   npx cypress run --spec "cypress/e2e/public-stats*.cy.ts" --config baseUrl=<frontend url> --env API_URL=<backend url>/api
   ```

   - Latency of the public endpoints, for the thesis table: `tools/replay/latency.py` with `--tournament`, `--game`,
     `--hero-slug` and `--team-slug` as in [analytics-validation-results.md](../evidence/analytics-validation-results.md)
     section 3, but with `--remote` instead of `--base` and the hosted backend's URL in
     `DOTAOPS_LATENCY_REMOTE_BASE` (the tokens go only to a URL from the environment).
6. **Smoke test in the browser**, against the hosted frontend:
   - Logged out: the public tournaments list shows the 8 replayed events with finished series. `/stats` shows the
     tables, and the TI 2026 grand final's game 5 (`/stats/matches/8960991322`) opens with its win chance line. The
     walk-through is [demo-script.md](demo-script.md), part 1.
   - As the organizer: organizer analytics lists the 8 events. Team analytics for Team Liquid at The International 2026 shows 21 games (11–10), 5–3 in series, and Ace and Nisha as former players.
   - As the PLAYER (Steam): the personal page loads, and "Import my recent matches" queues games that become ready.
   - Run `Check` once more after the own imports, to see the size.

### 4.4 Why a fingerprint and not the DB recompute on hosted

`recompute_db.py` and `recompute_advanced.py` connect with `pgwire.py`, which has no TLS. Sending the hosted password and data over an unencrypted connection is not acceptable. So they run on the local reference. The fingerprint then shows that the hosted rows are identical, column for column, in every part those scripts read. `recompute.py` runs against the hosted copy directly, through the API.

### 4.5 Keep the backend awake

The demo's backend runs on Render's free plan, which puts a web service to sleep after 15 minutes without a request. The next request then waits about 2.5 minutes while the backend starts again (Spring Boot reported 126–137 s on 6 December 2026). The frontend renders its pages on the server and waits for the backend, so during those minutes the site seems not to load.

A cron job in the hosted database prevents this. Every 10 minutes it calls the backend's health endpoint, so the backend never sleeps. It uses Supabase's `pg_cron` and `pg_net` extensions and needs no other account. The demo project has had it since 6 December 2026. To set it up, run this in the SQL editor with the backend's URL:

```sql
create extension if not exists pg_cron with schema pg_catalog;
create extension if not exists pg_net with schema extensions;
grant usage on schema cron to postgres;
grant all privileges on all tables in schema cron to postgres;
select cron.schedule(
  'dotaops-keep-backend-awake',
  '*/10 * * * *',
  $$select net.http_get(url := '<backend url>/actuator/health', timeout_milliseconds := 180000)$$
);
```

The 3-minute timeout lets a ping that finds the backend asleep wait until it has started. The job may keep calling `/actuator/health`; Render's own health check uses `/actuator/health/readiness` ([observability.md](../reference/observability.md) §3). Scheduling the same name again replaces the job. To check it, look for successful runs and `200` responses in the last 10 minutes:

```sql
select status, return_message, start_time from cron.job_run_details
 where jobid = (select jobid from cron.job where jobname = 'dotaops-keep-backend-awake')
 order by start_time desc limit 5;
```

```sql
select status_code, timed_out, error_msg, created from net._http_response order by id desc limit 5;
```

- The job lives only in the hosted database, not in the migrations, so a new or wiped project needs it again. The load leaves it alone, and the fingerprint does not read it.
- `pg_net` deletes its responses after 6 hours. `cron.job_run_details` keeps one row per run: 144 a day, about 1 MB a month.
- Render gives each workspace 750 free instance hours a month, and a backend that never sleeps uses up to 744. So this works only while the backend is the workspace's only free service. When the hours run out, Render suspends the free services until the next month.
- To remove the job: `select cron.unschedule('dotaops-keep-backend-awake');`

## 5. Logins without a shared password

Plan section 9 asks for two logins and no shared-password logins. None of the repository's demo accounts (`@dotaops.local`, `@replay.dotaops.local`, `@integration.test`) exist on the hosted demo, because the load writes no `auth.users` rows at all. The replay's 163 pro profiles have no login.

- **Organizer (ORGANIZER).** Register through the hosted app's own sign-up as an organizer, with an email you control and a password from your password manager. The backend's profile flow grants ORGANIZER. Since V36, sign-up metadata alone never does: the auth trigger always creates a PLAYER profile. Confirm the email from the inbox, or mark the user confirmed under Dashboard → Authentication → Users.

  Fallback: Dashboard → Authentication → Add user with "Auto confirm", then in the SQL editor:

  ```sql
  update public.profiles set role = 'organizer', updated_at = now() where auth_user_id = (select id from auth.users where email = '<organizer email>');
  ```

  The password never enters the repository, a script or the database in plain text.
- **PLAYER (your Steam account).** Steam OpenID through the backend. The backend creates or links the profile with `private.upsert_steam_profile` and issues its own session cookie. There is no Supabase password. The backend needs:
  - `STEAM_WEB_API_KEY`;
  - a freshly generated `STEAM_SESSION_JWT_SECRET` (32+ random bytes, not the Supabase JWT secret). Since #147 there is no fallback: with an `https` return URL the backend refuses to start without it, with the Supabase secret, or without `STEAM_SESSION_COOKIE_SECURE=true`;
  - `STEAM_OPENID_REALM` set to the frontend origin, and `STEAM_OPENID_RETURN_URL` set to that origin plus `/api/steam/callback`;
  - `FRONTEND_AUTH_REDIRECT_URL` set to the frontend profile URL and the frontend origin permitted in `CORS_ALLOWED_ORIGIN_PATTERNS`;
  - `STEAM_SESSION_COOKIE_SECURE=true` behind HTTPS.

Rate-limit counters live in the database (`private.rate_limit_counters`, V49), so every backend instance shares them; `DOTAOPS_RATE_LIMIT_STORE=memory` keeps them in one instance's memory instead. Logout revokes the Steam session in `private.steam_session_revocations`, so a copied cookie stops working too.

The Next.js Steam routes keep the session cookie on the frontend's origin, including when Render and Vercel use different domains. Keep the cookie name at its default, or set the same `STEAM_SESSION_COOKIE_NAME` on both services. For email sign-ups, add the frontend origin plus `/auth/confirm` to the Supabase Auth redirect allowlist.

Email and Discord notifications ([notifications.md](../reference/notifications.md)) are optional and off by default. To switch them on, the backend needs:

- `DOTAOPS_FRONTEND_BASE_URL` set to the frontend origin, for the links in the messages;
- email: `RESEND_API_KEY` (a sending-only key), `DOTAOPS_NOTIFICATION_EMAIL_FROM` and `DOTAOPS_NOTIFICATION_EMAIL_ENABLED=true`. With Resend's test sender only the Resend account's own address gets mail;
- Discord: `DISCORD_BOT_TOKEN`, `DISCORD_OAUTH_CLIENT_ID`, `DISCORD_OAUTH_CLIENT_SECRET`, `DISCORD_GUILD_ID`, `DOTAOPS_NOTIFICATION_DISCORD_ENABLED=true`, and `DISCORD_OAUTH_REDIRECT_URL` set to the frontend origin plus `/auth/discord/callback`. Add the same URL under OAuth2 > Redirects in the Discord application. The bot must be in the DotaOps server with the Create Invite permission.

The startup log names the state of both channels in one line. A switch that is on without its keys is logged as a warning and sends nothing.

  Personal analytics need public Dota games on the account. Phase 2 noted that the author's account had none, so play and import a few games in the week before the defense (plan section 9).

## 6. What needs your approval

Nothing below has been done. Each step reaches an outside system.

1. **The hosted project.** Either create a new free project, or resume and wipe one of the three paused ones.
   - The free plan allows two active projects, so resuming or creating may require pausing another.
   - Paused projects can be restored for 90 days after pausing.
   - Also choose the project's region, close to where the backend will run, because the load is latency-bound.
2. **Loading the data** (`-Action Load`, twice). This writes public OpenDota pro data under real handles to the hosted database. Decision 4 of the plan allows it, and `release-baseline.md` §9.1 records it (amendments of 4 and 6 December 2026: real handles, and the season public to guests on `/stats`).
3. **The two logins.** Registering the organizer account, and setting the backend's Steam and Supabase secrets wherever the backend runs. Also point the Vercel frontend at the demo project.
4. **Publishing the raw cache** as a GitHub Release asset (plan section 2, defaults). The hosted load does **not** need it: the load runs from your machine, which has the cache.
5. Optional, only if space gets tight: the audit trim in section 2.4. It deletes audit rows.

Open item, not covered here: where the backend runs during the defense. The frontend is on Vercel (README), but the repository names no backend host. Running it on the defense laptop against the hosted database works with the settings above.

## 7. Day-before-defense checklist

1. **Wake the project.** In the dashboard, resume the project if it is paused. Free projects pause after about a week of low activity, and Supabase emails a warning first. Any visit or API traffic in the week before keeps it awake.
2. **Start the backend** against the hosted project and check `GET /actuator/health/readiness`. On Render's free plan, also check that the keep-alive job ran in the last 10 minutes (section 4.5).
3. **Hero catalog:** the backend log at startup says either `Hero catalog has N active heroes` or `Hero catalog synced from OpenDota`. A warning that the sync failed means OpenDota was unreachable; the catalog keeps what it had, and `POST /api/admin/heroes/sync` as an admin retries. That resync is safe to repeat: a second run changes nothing.
4. **Size and data:** run `.\scripts\hosted-demo.ps1 -Action Check`. It needs the local stack running for its psql. It should show a matching fingerprint and a size under 450 MB, far from the 500 MB read-only limit.
5. **Smoke test**, as in section 4.3, step 6: public tournaments, `/stats` and a game page as a guest, the organizer's team analytics for Team Liquid at TI 2026, and the PLAYER's personal page. Import the latest games, and check that the import list shows them as full or basic. Then walk through [demo-script.md](demo-script.md) once.
6. **Keep the logins at hand:** the organizer password is in your password manager, and you are signed in to Steam on the defense machine.
7. If anything fails: the load is idempotent, so `-Action Load -ConfirmHostedLoad` repairs a partial load in 5–10 minutes. A project that went read-only needs the steps in section 2.4.
