# Session handoff: analytics data strategy (4–6 December 2026)

> **Status:** historical · working notes of 4–6 December 2026 · not updated. Start at the
> [documentation index](../../README.md).

Notes for picking this work up in a new session. They hold machine-specific paths but no passwords or keys. The
analytics plan itself stays in [`docs/plans/analytics-data-plan.md`](../../plans/analytics-data-plan.md); read this file next to it.

## 1. Status at a glance

| | |
| --- | --- |
| Branch | `dev/bizzo` at `52618b0`, **17 commits ahead of `origin/dev/bizzo`; nothing is pushed** |
| Plan | Phases 0–4 complete; phase 5 mostly complete (what is left: section 4) |
| Working tree | Clean, apart from three untracked items left alone on purpose (section 4.3) |
| Backend tests | 792 run, 0 failures, 0 skipped (6 December, after the last backend change) |
| Frontend checks | `tsc` and ESLint pass |
| Cypress | `analytics-compare` 7 of 7 (5 with the player login, 2 with the organizer login, see 5.2); `team-analytics` 4 of 4; `player-personal-analytics` 11 of 11 |

## 2. What the session did

It started from "we have no users, so there is no analytics data". The plan replays the public 2026 pro season
from OpenDota through the real importer and adds an opt-in "Import my recent matches" for a player's own games.

| Commit | Phase | What it did |
| --- | --- | --- |
| `7889e83` | 0–1 | Scoped analytics (#146, core of #161); background import worker with expiring claims (#159); linked imports and the organizer import UI (#157); the replay of the 2026 season (8 events, 905 games) from a raw cache, with recompute checks |
| `24d80e0` | 2 | Advanced match metrics (#170, V39: positions, laning, vision, draft, objectives; `null` for unparsed games) and "Import my recent matches" with parse requests |
| `ac1477a` | 3 | Personal snapshot (#163), recent form (#164), stale-response handling (#162) and the rebuilt `/analitika` page |
| `47f4432`, merge `2d79e11` | 4 | Compare V2 (#167): separate A and B series, per-team hero comparison |
| `0ccd4fe` | 4 | Team Analytics V1 (#169) with historical rosters |
| `543444f`, merge `563a1a1` | 5 | Documentation amendments (plan section 8) |
| `32dbb04`, merge `d301628` | 5 | Validation suite: recompute checks, edge cases, a latency script; fixed two filter bugs (cancelled games, games without a start time) |
| `bcbb927`, merge `7c2096a` | 5 | Hosted demo preparation: size, load script and checklist ([`hosted-demo.md`](../../how-to/hosted-demo.md)) |
| `3635604` | 5 | Benchmarks (#165): OpenDota percentiles for a player, position cohorts for a team |
| `16ba822` | 5 | Docs: endpoint inventory, phase 5 progress |
| `4222148` | 5 | Steam and OpenDota account IDs removed from public profile and compare-candidate responses |
| `46f9e49` | 5 | Nine participants (#170): team metrics count only games with all ten player rows |
| `52618b0` | 5 | Compare any two players, a new player picker, hero pictures, a full-width page, tables that fit, green/red A − B values |

## 3. Decisions already made (don't ask again)

The 19 plan decisions are in section 2 of the plan. Decided during this session on top of those:

- **Scope and dates:** the date moves, nothing is cut. No user study, technical evaluation only (decision 19).
- **Benchmarks:** ties are split (mid-rank percentile); the personal value is the median of per-game percentiles;
  at least 5 games per player and 8 players per cohort.
- **Account IDs** are never shown publicly. Candidate search matches an account ID only in full.
- **Team metrics** count only complete games (ten player rows); the team view reports the rest as incomplete.
- **Player compare:** any player can compare any two players over public tournament games. A player who shares a
  team with both gets that team's games (protected scope). Team-vs-team compare is unchanged: outsiders are still
  refused.
- **Picker:** one search box per side (it searches player and team names), teammate quick picks, Player A starts
  as you, and a swap button. The team dropdown is gone, because 182 teams have public games.
- **Comparison tables** fit without sideways scrolling: Recent/Best is dropped, W-L and win rate sit under Games,
  and Shared Heroes and Shared Match History are stacked at full width.
- **Shared heroes A − B:** colored text, no boxes. Green means A is better, red means B is better, and the color
  gets stronger with the gap (full color at a 50 % relative gap, or 40 win-rate points). Fewer deaths counts as
  better. The labels take the color too, and all four columns are the same width.

## 4. What is left

### 4.1 Phase 5 (plan section 6)

- **Hosted demo: each step needs your approval** ([`hosted-demo.md`](../../how-to/hosted-demo.md) section 6): create or resume
  the project, load the replay, register the organizer login and set the backend secrets, and optionally publish
  the raw cache. Still open: where the backend runs during the defense.
- **Demo script:** not written yet.
- **Hosted checks:** the latency table in [`analytics-validation-results.md`](../../evidence/analytics-validation-results.md)
  has only a local run, and the phase exit check ("every validation check passes") has to run on the hosted project.
- **Defense player login:** your Steam account has no Dota games, so "log in with your own Steam as PLAYER" does not
  work as planned. Locally, a test player is linked to a public pro account instead (5.3).

### 4.2 Known gaps (documented, not fixed)

- Advanced metrics (V39) are stored, but no analytics endpoint returns them yet
  ([`backend-analytics-api.md`](../../reference/backend-analytics-api.md), "Znane omejitve").
- `/api/me/analytics/heroes` and hero mastery read only tournament games and turn missing K/D/A into 0.
- Organizer operational counts keep their own wider time fallback (#161).
- Hero pictures: `HeroIcon` tries a bundled file first, so heroes without one (Hoodwink, Dark Willow, Mars,
  Pangolier, Dawnbreaker, Ringmaster and others) log a harmless 404 before the CDN picture loads. Fix: use
  `iconUrl` first, or add the missing files.
- Team-vs-team compare still refuses outsiders. Decide whether it should follow the new player rule.
- Doc drift: the plan's phase 5 progress note does not mention the 6 December compare changes, and section 6 item 2
  of `hosted-demo.md` says `release-baseline.md` still needs its amendment, which is already in (section 9.1).
- Optional: cap the analytics page at about 1440 px if very wide screens look stretched.

### 4.3 Cleanup (each needs your OK)

- Four merged side branches and their worktrees in `.claude/worktrees/`: `compare-v2-f648b7`,
  `hosted-demo-prep-c3ac19`, `phase5-docs-d3d03b` and `validation-suite-388b79`.
- Local database: a `dotaops_reference` database (about 130 MB) in the Supabase container, safe to drop; 19
  "Policy Hero …" test rows in `public.heroes` and leftover test teams. The hosted demo is loaded from a clean
  replay, so these only affect the local stack.
- A stray `F:\c` folder from the compare review.
- Untracked and left alone: `.claude/`, `docs/reports/DotaOps-project-review-2026-12-04.md`,
  `tools/replay/reports/recompute-2026.json`.
- The local organizer test password appeared in a command output on 6 December. The account exists only on the
  local stack; change its password if you like.

## 5. Local setup

### 5.1 Servers

- **Supabase (local, Docker):** database `127.0.0.1:54322` (the local default user `postgres`), API and auth
  `127.0.0.1:54321`. Setup: [`local-supabase-development.md`](../../how-to/local-supabase-development.md) and
  `supabase/README.md`.
- **Backend:** `127.0.0.1:8095`, the launch entry `own-imports-backend` in `.claude/launch.json`. It is up when
  `curl http://127.0.0.1:8095/api/me` answers 401.
- **Frontend:** `http://127.0.0.1:3005/analitika` serves a **copy** in `.claude/tmp-frontend-check`, not
  `frontend/`. After editing `frontend/`, copy the changed files over. That copy's `analytics.css` also holds another
  session's stats-layout edits, so patch CSS changes in instead of overwriting the file.
- Use `127.0.0.1`, not `localhost`.

### 5.2 Tests

Backend, from `backend/` (the local stack's default credentials):

```bash
export SUPABASE_DB_URL="jdbc:postgresql://127.0.0.1:54322/postgres" SUPABASE_DB_USER=postgres SUPABASE_DB_PASSWORD=postgres
./mvnw -o -q test   # results in target/surefire-reports
```

Don't run two Maven builds on the same `target/` at once; a parallel run broke the compiled classes once.

Frontend, from `frontend/`:

```bash
npx tsc --noEmit -p . && npx eslint src
npx cypress run --config baseUrl=http://127.0.0.1:3005,video=false --spec cypress/e2e/analytics-compare.cy.ts
```

The specs share one `CYPRESS_DEMO_PASSWORD`. Run the player tests with the player login and the organizer tests
with the organizer login; the other half fails at login by design.

- **Player:** `CYPRESS_DEMO_PLAYER_EMAIL` and `CYPRESS_DEMO_PASSWORD` from the `email=` and `password=` lines of
  `C:\Users\VidBe\AppData\Local\Temp\claude\s\403740312122\scratchpad\local-test-player.txt`.
- **Organizer:** `CYPRESS_DEMO_ORGANIZER_EMAIL=replay.organizer@dotaops.local`, password on the single line of
  `C:\Users\VidBe\AppData\Local\Temp\claude\s\183557821212\scratchpad\linkui-organizer-password.txt`.

Both files sit in temporary folders that a cleanup can empty. If they are gone, set new passwords for these local
accounts.

### 5.3 Logins (local stack only)

- **273 replayed pro players:** `<nickname-slug>@replay.dotaops.local` with one shared password. The list and the
  password are in `supabase/.temp/replay-player-logins.md` (gitignored). Boxi, m1CKe, Malr1ne, tOfu and Wisper are
  the current Team Liquid roster.
- **Organizer:** `replay.organizer@dotaops.local`.
- **Personal analytics test player:** `own.import.player@dotaops.local`, linked to a public pro account so that
  "Import my recent matches" finds games.

### 5.4 Replay data

Manifest, fetch, replay, recompute and latency tools: [`tools/replay/README.md`](../../../tools/replay/README.md).
The OpenDota key, if used, comes only from the `OPENDOTA_API_KEY` environment variable.

## 6. Working agreements

- Commit or push only when asked. Merging a side branch needs an explicit OK; side branches are never pushed.
- No tests or data loads against the remote Supabase projects. Every hosted-demo step needs approval first.
- Never print passwords, never read `.env`, never hardcode secrets or expose privileged keys to the frontend.
- Use `127.0.0.1`. Don't stop servers that other sessions started. Never `rm -rf` through a `node_modules` junction.
- Don't overwrite files without asking.
- Keep reports short and in plain words. Work in parallel where it makes sense.
- Don't ask again a question that was passed over.

## 7. Further reading

| Topic | Document |
| --- | --- |
| Plan, decisions, phases, progress | [`analytics-data-plan.md`](../../plans/analytics-data-plan.md) |
| Sources, scope, retention rules | [`analytics-source-and-scope.md`](../../reference/analytics-source-and-scope.md) |
| Metric definitions and `null` rules | [`analytics-metric-dictionary.md`](../../reference/analytics-metric-dictionary.md) |
| Benchmarks method | [`analytics-benchmarks.md`](../../reference/analytics-benchmarks.md) |
| Validation results and latency | [`analytics-validation-results.md`](../../evidence/analytics-validation-results.md) |
| Analytics endpoints, compare rules | [`backend-analytics-api.md`](../../reference/backend-analytics-api.md) |
| Team analytics contract | [`team-analytics-api.md`](../../reference/team-analytics-api.md) |
| Personal snapshot and form contract | [`personal-analytics-snapshot-api.md`](../../reference/personal-analytics-snapshot-api.md) |
| Roles and access rules | [`security-and-role-model.md`](../../reference/security-and-role-model.md) |
| Release rules, demo data | [`release-baseline.md`](../release-baseline.md) |
| Hosted demo and defense checklist | [`hosted-demo.md`](../../how-to/hosted-demo.md) |
