# DotaOps

DotaOps is a web app for running Dota 2 tournaments (teams, registrations, brackets, results) and for analyzing the
games played in them with data from OpenDota.

![A game page of the hosted demo: the series header, the score and the draft](docs/screenshots/readme/game-page.jpg)

**Live demo:** <https://dotaops-frontend.vercel.app> · **API health:** <https://dotaops.onrender.com/api/health>

## What it does

- **Visitor.** Browses public tournaments with their matches, standings and brackets. Reads statistics of heroes,
  players, teams and games, and opens a page for each game with its draft, scoreboard and timeline. Tries the draft
  simulation.
- **Player.** Signs in with email or Steam, keeps a profile, sees personal statistics, queues an import of recent
  games and receives notifications.
- **Team owner.** Creates a team, manages its roster, invitations and join requests, and registers the team for a
  tournament.
- **Organizer.** Creates a tournament, reviews registrations, seeds teams, generates groups and brackets, schedules
  matches, reports results and links OpenDota games to a series. A reported result moves the winner to the next
  match.
- **Admin.** Reads the audit log and runs maintenance actions through the admin API.
- **In the background.** A worker imports games from OpenDota and stores them as rows that the statistics read. A
  second worker delivers notifications in the app, by email and as Discord messages.

## How it is built

```mermaid
flowchart LR
    user([Visitor, player, organizer, admin]) --> web[Next.js frontend]
    web -->|REST and JSON| api[Spring Boot backend]
    web -->|email sign-in| auth[Supabase Auth]
    api -->|SQL| db[(Supabase PostgreSQL)]
    api -->|images| storage[Supabase Storage]
    api -->|games and heroes| opendota[OpenDota API]
    api -->|Steam sign-in| steam[Steam OpenID]
    api -->|notifications| notify[Resend and Discord]
```

- **Frontend:** Next.js with React and TypeScript, in [frontend/](frontend/README.md). The demo runs on Vercel.
- **Backend:** Spring Boot on Java 21, in [backend/](backend/README.md). It makes every business write, owns the
  database schema through Flyway migrations and runs the background jobs. The demo runs on Render.
- **Data:** Supabase provides PostgreSQL, the sign-in service and file storage.
- **CI:** GitHub Actions build and test both parts on every pull request to `main` and `development`; see
  [.github/workflows/](.github/workflows/README.md).

## Run it locally

You need Git, Docker Desktop, Node.js 22 or newer and JDK 21 or newer. The commands are for PowerShell.

Start the local Supabase stack and the backend:

```powershell
git clone https://github.com/DotaOps/DotaOps.git
cd DotaOps
npx --yes supabase@2.122.1 start -x edge-runtime,realtime,imgproxy,vector,logflare,supavisor,postgres-meta,studio,mailpit,inbucket
New-Item .env -Value "NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321"
cd backend
.\mvnw.cmd spring-boot:run
```

When the log shows `Started BackendApplication`, open a second terminal in the repository root and load the demo
data:

```powershell
docker cp backend/src/main/resources/db/demo/demo-seed.sql supabase_db_dotaops:/tmp/demo-seed.sql
docker exec supabase_db_dotaops psql -U postgres -v ON_ERROR_STOP=1 -f /tmp/demo-seed.sql
```

Then start the frontend:

```powershell
cd frontend
Copy-Item .env.example .env.local
```

In `frontend/.env.local`, set `NEXT_PUBLIC_SUPABASE_URL=http://127.0.0.1:54321` and set
`NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY` to the `PUBLISHABLE_KEY` value that
`npx --yes supabase@2.122.1 status -o env` prints. Then:

```powershell
npm ci --ignore-scripts
npm run dev
```

Open <http://localhost:3000>. The home page lists two demo tournaments.

The tutorial [Run DotaOps locally](docs/tutorials/run-locally.md) has the same steps with the expected output of
each one and a table of what to do when a step fails.

## Try it

Sign in on the local app with a demo account of the seed:

| Field | Value |
| --- | --- |
| Email | `demo.player1@dotaops.local` |
| Password | `DotaOpsDemo123!` |

This password works only in a database that you seeded yourself. It is not a login of the hosted demo.

Three things to open:

1. **Tournaments**, then Ljubljana Summer Circuit 2026: the matches, the standings and the playoff bracket.
2. **Stats**: the tables of heroes, players, teams and matches, computed from the demo games.
3. **Dashboard** after sign-in: the team Ljubljana Wardens and its tournament registration.

The API answers without a login for public data:

```powershell
curl.exe http://localhost:8080/api/public/tournaments
```

## Documentation

Start at the [documentation map](docs/README.md). Every page covers one topic and is short.

| Section | What it answers |
| --- | --- |
| [Run DotaOps locally](docs/tutorials/run-locally.md) | How do I get a working copy with demo data? |
| [Architecture](docs/architecture/README.md) | How is the system put together? |
| [Features](docs/features/README.md) | What does each part of the application do? |
| [Decisions](docs/decisions/README.md) | Why is it built this way? |
| [Reference](docs/reference/README.md) | Which endpoints, fields and rules exist exactly? |
| [Evidence](docs/evidence/README.md) | How do you know that it works? |

## Status and limits

The app is deployed as a demo and is under development. No release has been tagged yet.

- The pull-request checks of the backend and the frontend are required on `main`.
- The admin console, the operations overview for organizers and the admin view of notifications are not built yet.
- The demo seed is fictional. The hosted demo shows professional games that were imported from OpenDota.
- The statistics depend on OpenDota. A game that OpenDota has not parsed has no advanced data, and the app shows
  that data as missing, not as zero.

Every known limit is listed in [docs/evidence/limits.md](docs/evidence/limits.md).

The open work is listed in the [GitHub issues](https://github.com/DotaOps/DotaOps/issues) and planned in
[docs/open-issues-plan.md](docs/open-issues-plan.md). The latest full review of the project is the
[audit of 7 December 2026](docs/FINAL_PROJECT_AUDIT_2026-12-07_65dd464.md).

## Project

DotaOps is a diploma thesis project at the Faculty of Electrical Engineering and Computer Science of the University
of Maribor (UM FERI), 2026. The commit history shows who contributed.

The repository has no license file, so no license for reuse is granted. Dota 2 and its hero art are the property of
Valve Corporation. DotaOps is not affiliated with Valve.

## Povzetek

DotaOps je spletna aplikacija za organizacijo turnirjev v igri Dota 2 (ekipe, prijave, žrebi, rezultati) in za
analizo odigranih iger s podatki iz storitve OpenDota. Sestavljajo jo odjemalec Next.js, zaledje Spring Boot in
podatkovna baza Supabase PostgreSQL. Dokumentacija je v angleščini; starejše strani v slovenščini so označene v
[kazalu dokumentacije](docs/README.md).
