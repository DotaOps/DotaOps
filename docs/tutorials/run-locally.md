# Run DotaOps locally

In about 30 minutes you will have DotaOps running on your machine with demo data, and you will be signed in as a
demo player.

> **Status:** current · **Verified:** 9 December 2026 on Windows 11, on a fresh clone of `f24a113` with the demo
> seed fix that came with this page

Everything runs on your machine: a local Supabase stack in Docker (the database and the sign-in service), the
backend and the frontend. Nothing here touches the hosted demo.

## Before you start

| Tool | Version used for this page | Note |
| --- | --- | --- |
| Git | 2.48 | |
| Docker Desktop | Docker Engine 29.1 | It must be running |
| Node.js with npm | 22.14 with npm 11.2 | CI builds with Node.js 24 |
| JDK | 23 | The code targets Java 21, so use JDK 21 or newer |

You also need an internet connection. The first run downloads Docker images, Maven packages and npm packages, and
the backend reads the hero list from OpenDota when it starts.

Ports 3000, 8080, 54321 and 54322 must be free.

The commands are written for PowerShell. On macOS or Linux, use `./mvnw` in place of `.\mvnw.cmd` and `cp` in place
of `Copy-Item`. That path was not tested for this page.

## 1. Get the code

```powershell
git clone https://github.com/DotaOps/DotaOps.git
```

```powershell
cd DotaOps
```

## 2. Start the local Supabase stack

```powershell
npx --yes supabase@2.122.1 start -x edge-runtime,realtime,imgproxy,vector,logflare,supavisor,postgres-meta,studio,mailpit,inbucket
```

The first run downloads the images. After that, the stack is up in under a minute. Check it:

```powershell
npx --yes supabase@2.122.1 status -o env
```

You should see these lines among the output:

```text
API_URL="http://127.0.0.1:54321"
DB_URL="postgresql://postgres:postgres@127.0.0.1:54322/postgres"
PUBLISHABLE_KEY="sb_publishable_..."
```

Keep the value of `PUBLISHABLE_KEY` for step 6.

The CLI version is pinned on purpose: version 3 of the CLI does not read this project's `supabase/config.toml`.

## 3. Tell the backend where sign-in tokens come from

Create a file named `.env` in the repository root with one line:

```properties
NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321
```

In PowerShell, this command creates it. It refuses to overwrite a `.env` that already exists:

```powershell
New-Item .env -Value "NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321"
```

The backend checks every sign-in token against this address. Write `127.0.0.1`, not `localhost`, because the
address must equal the one inside the token.

The database needs no setting. The backend's default is the local stack: `127.0.0.1:54322`, user `postgres`,
password `postgres`.

Do not copy `.env.example` for this tutorial. It is written for a hosted Supabase project: its empty
`SUPABASE_DB_URL=` line replaces the default address with nothing, and its user name is a placeholder.

## 4. Start the backend

```powershell
cd backend
```

```powershell
.\mvnw.cmd spring-boot:run
```

The first start downloads the dependencies and compiles the code, which takes a few minutes. The backend then
creates the whole schema in the empty database and reads the hero list. You should see these lines (the counts are
those of 9 December 2026):

```text
Successfully validated 56 migrations
Started BackendApplication in 7.043 seconds
Hero catalog synced from OpenDota: 127 heroes, 127 inserted, 0 updated, 0 deactivated [], duplicates in the source [].
```

Leave it running. Open a second terminal in the repository root and check the health endpoint:

```powershell
curl.exe http://localhost:8080/api/health
```

```json
{"status":"ok","timestamp":"2026-12-09T09:11:56.253660200+01:00","service":"dotaops-backend"}
```

## 5. Load the demo data

In the second terminal, copy the seed script into the database container and run it:

```powershell
docker cp backend/src/main/resources/db/demo/demo-seed.sql supabase_db_dotaops:/tmp/demo-seed.sql
```

```powershell
docker exec supabase_db_dotaops psql -U postgres -v ON_ERROR_STOP=1 -f /tmp/demo-seed.sql
```

The output ends with `COMMIT`. You can run the script again at any time: it updates its rows and adds no copies.

Check the result:

```powershell
docker cp backend/src/main/resources/db/demo/verify-demo-seed.sql supabase_db_dotaops:/tmp/verify-demo-seed.sql
```

```powershell
docker exec supabase_db_dotaops psql -U postgres -f /tmp/verify-demo-seed.sql
```

Every one of the 18 rows must show `t` in the last column:

```text
                     check_name                      | actual | expected_min | ok
-----------------------------------------------------+--------+--------------+----
 analytics player data exists                        |     20 |           20 | t
 approved demo cup registrations exist               |      4 |            4 | t
 ...
 required demo login profiles map to seeded profiles |      5 |            5 | t
(18 rows)
```

The seed creates 32 profiles (30 players, an organizer and an admin), 6 teams, two public tournaments and 12 games
with their player statistics. [backend-demo-seed.md](../how-to/backend-demo-seed.md) lists all of it (in Slovenian).

## 6. Start the frontend

```powershell
cd frontend
```

```powershell
Copy-Item .env.example .env.local
```

Open `frontend/.env.local` and fill in two lines:

```properties
NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321
NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY=<the PUBLISHABLE_KEY value from step 2>
```

Then install the packages and start the development server:

```powershell
npm ci --ignore-scripts
```

```powershell
npm run dev
```

`--ignore-scripts` is what CI uses. It skips the download of the Cypress binary, which only the browser tests need.

## 7. Open the app and sign in

Open <http://localhost:3000>. The home page shows "12 games from 2 tournaments" and lists Ljubljana Summer Circuit
2026 and Adriatic Open Qualifier 2026.

Use that exact address. On `http://127.0.0.1:3000` the page loads but its buttons and forms do not react, because
the Next.js development server blocks its development resources for any other host name.

Select **Login** and sign in with a demo account:

| Field | Value |
| --- | --- |
| Email | `demo.player1@dotaops.local` |
| Password | `DotaOpsDemo123!` |

After a short transition, the dashboard opens. It shows the team Ljubljana Wardens with 5 of 5 players and one
tournament registration:

![The dashboard of the demo player after sign-in](../screenshots/tutorials/run-locally-dashboard.jpg)

> [!WARNING]
> The demo password is written in the seed script and is the same for every demo account. It is for a database on
> your own machine. Never load the seed into a database that other people can reach.

Other accounts of the seed:

| Account | Role |
| --- | --- |
| `demo.organizer@dotaops.local` | Organizer of both tournaments |
| `demo.player2@dotaops.local` to `demo.player30@dotaops.local` | Players of the six teams |

The seed has an admin profile but no sign-in account for it. You can also register a new account with
**Create account**: the local stack does not ask you to confirm the email address.

## 8. Stop everything

Press `Ctrl+C` in both terminals. Then, in the repository root:

```powershell
npx --yes supabase@2.122.1 stop
```

The data stays in a Docker volume, and the next `start` brings it back. Add `--no-backup` to delete it.

## What you have now

A complete local DotaOps: a database whose schema the backend created with Flyway, demo data, a sign-in service,
the backend on port 8080 and the frontend on port 3000.

Where to go next:

- [Run a tournament](run-a-tournament.md) is the next tutorial: it uses this setup.
- [backend/README.md](../../backend/README.md) and [frontend/README.md](../../frontend/README.md) show how to run
  the tests.
- The [documentation map](../../README.md) lists every other page.

This tutorial does not set up the following. Each needs more lines in `.env`; `.env.example` describes them.

| Feature | What it needs |
| --- | --- |
| Image uploads (avatar, team logo, team banner) | `SUPABASE_SERVICE_ROLE_KEY`; `status -o env` prints it as `SERVICE_ROLE_KEY` |
| Sign-in with Steam | The `STEAM_*` settings |
| Email and Discord notifications | The settings in [notifications.md](../reference/notifications.md) |

The local stack also leaves Flyway's history table readable through the Supabase REST API. That matters on a hosted
project, not on your machine; [supabase/README.md](../../supabase/README.md) has the command that closes it.

## If it fails

| What you see | Cause | What to do |
| --- | --- | --- |
| `supabase start` reports that a port is already allocated | Another local stack or program uses the port | Stop the other stack with `npx --yes supabase@2.122.1 stop` in its folder, or find the program with `docker ps` |
| The backend stops with a database connection error | The stack is not running, or `.env` overrides the default address | Run `docker ps` and look for `supabase_db_dotaops`. Remove any `SUPABASE_DB_*` line from `.env` |
| The backend reports that port 8080 is in use | Another program uses the port | Add `SERVER_PORT=8081` to `.env`, and set both API addresses in `frontend/.env.local` to the new port |
| The seed stops with `relation ... does not exist` | The backend has not created the schema yet | Start the backend once (step 4), then run the seed again |
| `docker exec` cannot find `/tmp/demo-seed.sql` in Git Bash | Git Bash rewrites the path to a Windows path | Run the commands in PowerShell, or set `MSYS_NO_PATHCONV=1` first |
| Sign-in succeeds, but the backend answers 401 to every request | The backend expects another token issuer | Set `NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321` in the root `.env`, exactly, and restart the backend |
| The frontend reports missing Supabase settings | `frontend/.env.local` is missing or incomplete | Fill in the two lines of step 6 and restart `npm run dev` |
| The page loads but nothing reacts to a click | The page was opened on `127.0.0.1` | Open `http://localhost:3000` |
| Port 3000 is in use | Another program uses the port | Run `npm run dev -- --port 3001` and add `CORS_ALLOWED_ORIGIN_PATTERNS=http://localhost:3001` to the root `.env`, then restart the backend |

## How this page was checked

The steps were run on 9 December 2026 on Windows 11 with PowerShell 7.7, on a fresh clone and an empty database.
The default ports were in use on that machine, so the test stack ran on ports 56321 and 56322 under another project
name, and the `.env` had a second line that pointed the backend to port 56322. Everything else was as written
above.

The sign-in of the demo player was checked in the browser, and the organizer's sign-in through the API. Registering
a new account was checked through the API only, not through the form.

Of the "If it fails" table, only the `127.0.0.1` row was reproduced. The other rows come from
`application.properties`, from the code that verifies tokens (`SupabaseJwtVerifier`) and from the troubleshooting
list of the earlier README.
