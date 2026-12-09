# DotaOps analytics plan: data sources and scope

Agreed in a planning session on 4 December 2026. This document records the decisions about where analytics data comes from and the order of the analytics work. [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) remains the canonical analytics contract and [security-and-role-model.md](../reference/security-and-role-model.md) the canonical role model. Section 8 lists the amendments those documents need.

## 1. Goal and constraints

- **Goal:** player and team analytics that look convincing and compute correctly on realistic data at the thesis defense. Real users are a bonus, not a requirement.
- **Time:** 1–3 months, one developer close to full-time. The scope below is fixed. If the work is not ready in time, the defense date moves; no feature is cut.
- **Starting point:** the demo seed has 12 synthetic games and 120 player rows. That is too few for recent form, trends or percentiles. No real users exist.

## 2. Decisions

| # | Topic | Decision | Consequence |
| ---: | --- | --- | --- |
| 1 | Primary dataset | Replay a real tier-1 pro season from OpenDota | Real teams, stable rosters, Bo3 series and the current patch. Requires #157 first. |
| 2 | Replay size | The full 2026 tier-1 year: eight finished events from May to November (section 3.1) | 905 games. Most players get 40–100+ games, enough for recent form, trends and tournament splits, and the post-TI roster shuffle exercises roster history. |
| 3 | Event structure | Keep every real series and game; simplify the bracket | Series are loaded as finished, locked matches labeled with the real stage and round names. No double-elimination or Swiss support is added. The bracket view is approximate; analytics are exact. |
| 4 | Identities | Real player handles and team names everywhere | `release-baseline.md` must be amended: the demo environment will hold public pro data under real names (section 8). |
| 5 | Ingestion | The real importer, fed from a raw-payload file cache | Every replayed game passes through the production normalizer. Rebuilds need no API calls. |
| 6 | Environments | Local Supabase for development; a dedicated hosted demo project for the defense | The hosted demo uses the free plan, so database size matters (decision 7). |
| 7 | Raw payloads of replayed games | Raw JSON stays in the gzipped cache; the database keeps a provenance stub | Production imports keep full raw. The importer gets a raw-retention setting. |
| 8 | Demo logins | Two accounts: your own Steam account (PLAYER) and a separate organizer account (ORGANIZER) | One profile holds one global role and ORGANIZER does not inherit PLAYER (security model lines 41 and 237). No login accounts are created for real pros. |
| 9 | Your own match history | Opt-in "Import my recent matches" button; full imports through a background worker | Needs #159. Gives the PLAYER account real standalone games for personal analytics. |
| 10 | Parsing of own games | Request OpenDota parsing for recent unparsed games | Games older than Valve's replay window stay basic-only and are labeled partial. |
| 11 | Rosters | Model roster history faithfully | Per-event registration and roster snapshots, `team_members` with `joined_at`/`left_at`, stand-ins recorded as substitutes. |
| 12 | Must-have features | #163, #164, #165, #167, #169, #170 | Nothing is cut; the date moves instead (section 1). |
| 13 | Foundations | Fix #146 and build a shared `AnalyticsScope` validator first; fold #161 and #162 into the features | Every new endpoint uses one scope, filter and visibility path from day one. |
| 14 | Positions | Infer pos 1–5 per game from `lane_role` and farm, with a confidence flag | No second data provider. Position is `null` for unparsed games. |
| 15 | Benchmark cohorts | Two labeled cohorts | Personal view: OpenDota's per-hero benchmarks from the payload. Team and event views: DotaOps cohorts by event and position. Both satisfy contract §20.2. |
| 16 | Dates | Keep real dates; replay the most recent events | Time filters default to the data's own range rather than "last 30 days". |
| 17 | #170 metric groups | Positions, benchmarks, draft, laning, vision and support, fights and objectives | Typed columns or child fact tables; all fields are `null` for unparsed games. |
| 18 | Validation | Independent recompute from the raw cache, plus a hand-built edge-case fixture | Also provides the evidence for the thesis evaluation chapter. |
| 19 | User study | No; technical evaluation only (decided 4 December 2026) | The thesis evaluation is the recompute match rate, the root cause of every mismatch, and endpoint latency on the full replay (section 7). No participants, so no consent forms or personal data to delete. |

Defaults chosen without a separate decision, open to change:

- The replay loader is a Spring Boot command in the backend (profile `replay`) that calls the existing services, not a script calling the REST API.
- The raw cache is published as a versioned GitHub Release asset with a SHA-256 manifest. Five to ten games are committed as test fixtures.
- Replayed tournaments carry `settings.dataset = "replay:<season-id>:v<n>"`, so reset scripts can remove exactly that dataset.
- The old synthetic demo seed stays for local development and tests. It is not loaded into the hosted demo, whose logins must not use the shared password documented in the repository.
- No materialized views or caches. About 10,000 player rows is small for live SQL; latency is measured instead (contract §21).

## 3. Data sources

### 3.1 Pro season replay (primary)

Event selection criteria, resolved at the start of phase 1:

1. Recent tier-1 events. The full 2026 year was chosen over a 4–6 month window, so the post-TI roster changes are included.
2. At least 8 teams that appear in most of the selected events.
3. At least 95% of games parsed on OpenDota (lane, draft and benchmark data present).
4. Each core team plays at least 25 games across the season.

**Selected season (season id `2026`), checked against the OpenDota explorer on 4 December 2026:**

| Load order | League id | Event | Dates (2026) | Games | Parsed | Teams | TI 2026 teams |
| ---: | ---: | --- | --- | ---: | ---: | ---: | ---: |
| 1 | 19719 | The International 2026 | 13–23 Aug | 147 | 147 | 16 | 16 |
| 2 | 19696 | DreamLeague Season 29 | 13–24 May | 185 | 183 | 17 | 11 |
| 2 | 19101 | BLAST SLAM VII | 26 May – 7 Jun | 102 | 102 | 12 | 10 |
| 2 | 19785 | Esports World Cup 2026 | 7–19 Jul | 157 | 157 | 24 | 12 |
| 2 | 20009 | 1win Essence II | 30 Jul – 5 Aug | 60 | 60 | 10 | 8 |
| 2 | 19102 | BLAST SLAM VIII | 29 Sep – 11 Oct | 87 | 87 | 16 | 8 |
| 2 | 20395 | PARI UNIVERSE by FISSURE | 22 Oct – 1 Nov | 84 | 84 | 10 | 6 |
| 2 | 20208 | BLAST SLAM IX | 20–29 Nov | 83 | 83 | 16 | 7 |
| | | **Total** | | **905** | **903** | | |

TI 2026 is the first local load (phase 1 exit check), the other seven follow once it passes. The two unparsed DreamLeague S29 games are imported basic-only and labeled partial. DreamLeague Season 30 (league 20635) is still running and is not part of season `2026`. Criteria 2 and 4 are rechecked by the manifest builder, which fails loudly if a core team falls under 25 games.

### 3.2 Own-match import (secondary, also a product feature)

1. The user presses "Import my recent matches" on the profile or personal analytics page.
2. The backend calls `/players/{account_id}/matches?limit=50`. `OpenDotaClient.fetchRecentMatches` already exists and is currently unused.
3. Each match is queued as a standalone import in the background worker (#159) and normalized like any other game.
4. For unparsed games still inside Valve's replay window, the worker requests a parse (`POST /request/{match_id}`), waits for it to finish, and re-normalizes the game.
5. A profile with public match data disabled returns no matches. The UI shows an empty state that explains the Dota client setting.
6. A game that later gains an application link is deduplicated by `dota_match_id` (contract §3.2).

At the defense: play and import a few games in the week before, so the parsed, advanced metrics appear in the personal view.

### 3.3 Edge-case fixture (tests only)

Pro data is too clean to trigger the contract's `EMPTY`, `PARTIAL` and `INSUFFICIENT_DATA` states. A small hand-built fixture covers them (section 7).

### 3.4 Considered and not used

| Source | Why not |
| --- | --- |
| Kaggle archive in `DotaOps-prediction/archive` | 50,000 ranked matches from 5–18 November 2015 only, 36% anonymous player rows, 745 accounts with 20+ games, no teams. Useful for draft modeling, not for team or trend analytics. |
| A synthetic generator as the demo dataset | Full control, but the numbers are not real. Kept only for the edge-case fixture. |
| Running a real league | The most authentic, but slow and small. Covered instead by the optional user study (decision 19). |

## 4. Replay pipeline

```text
manifest builder ──► event manifest (JSON, committed)
fetcher          ──► raw cache: one gzipped /matches/{id} payload per game + SHA-256 manifest
replay command   ──► teams, profiles, rosters, tournaments, series
                 ──► one linked import per game (#157), payload read from the cache
recompute script ──► expected aggregates, compared with the API (section 7)
```

**Manifest builder.** A Python script in `tools/replay/`. Uses OpenDota's league endpoints for the selected events to list games, series and teams. A short hand-written stage calendar per event (date ranges for group stage, upper bracket, lower bracket, grand final) supplies stage and round labels, because OpenDota does not provide them. Rosters are derived from who actually played. A player's `joined_at`/`left_at` for a team are their first and last appearance for it, documented as derived values. A player who played under 20% of a team's games in an event is recorded as a substitute. At the end of the season, the lineup from each team's most recent replayed event stays active (`is_active = true`, `left_at = null`); every earlier stint closes at the player's last appearance before the lineup changed. Without that, no membership would be active and the active-membership checks (teammate comparison scope, #169 member path) would have no data.

**Fetcher.** A Python script in `tools/replay/`. Resumable, at most one request per second, and it never fetches a game that is already cached. It records the SHA-256, fetch time and OpenDota payload version per game. The current free-tier limits could not be confirmed from an official source: third-party documentation cites 60 calls a minute and 2,000 a day, and OpenDota's own 2018 post said 50,000 a month. Fetching a season can therefore take more than one day, which the resumable design absorbs.

**Replay command.** Runs in the backend with the `replay` profile, reading the manifest and the cache:

1. Teams: keyed by OpenDota team id (stored in the new `teams.opendota_team_id`), with the team's latest name, tag, slug and logo from OpenDota team data; the captain is the player with the most games, documented as arbitrary.
2. Player profiles: placeholder profiles keyed by `opendota_account_id`, with the pro handle as nickname. Duplicate or over-long handles get a deterministic suffix to satisfy the nickname constraints.
3. Tournaments: real dates, `is_public = true`, status `finished`, format `groups_playoff` (the closest supported one), owned by the `replay-bot` profile, with the demo organizer account added as `tournament_staff` (organizer).
4. Registrations and roster snapshots per event, from the manifest.
5. Series as finished matches with locked `manual` match slots and the real stage and round labels.
6. One import per game through the worker, linked to its match, game number and sides (#157). Sides come from the payload's Radiant and Dire team IDs; a mismatch with the manifest rejects that game.

The command runs sequentially until #159's claim fix is in place. It is idempotent: rerunning it creates no duplicates.

**Raw retention.** A payload-source abstraction (`live` or `cache`) and a raw-retention setting (`full` or `stub`) are added to the importer. Production uses `live` and `full`. Replay uses `cache` and `stub`: the database keeps the cache key, SHA-256 and source version instead of the payload. Today the importer writes the payload into `match_imports` (`raw_response`, `normalized_payload`), `match_games` (`raw_response`, `normalized_payload`, `raw_summary`) and `match_players.raw_player`. No analytics, dashboard, team or tournament code reads those columns.

### 4.1 Phase 1 design

Agreed in a second planning session on 4 December 2026.

| Topic | Decision | Notes |
| --- | --- | --- |
| Local database | Supabase local stack (`npx supabase start`, Docker) | Real `auth` schema, roles and RLS. Flyway applies the migrations on top. The replay and the integration tests (including the phase 0 `canRead` tests) target it; the remote project is never touched by a reset. Connection settings come from env, not from committed files. |
| Import worker (#159) | `@Scheduled` database poller | Claims queued rows with `FOR UPDATE SKIP LOCKED`, sets `locked_at` and a lease expiry, and reclaims expired leases. `attempt_count` increments on claim, with a max-attempts cap after which the import is `failed` with its `error_code`. Every transition writes a `match_import_events` row. Live OpenDota calls share one throttle. The replay command uses the same claim-and-process code. The poller can be switched off by a property (tests, replay). |
| Side resolution (#157) | OpenDota team id, then roster, then the organizer | 1) The payload's Radiant/Dire team ids against the new nullable, unique `teams.opendota_team_id`. 2) Otherwise at least 3 of 5 payload account ids overlapping the registration roster snapshot. 3) Otherwise the import fails with a clear message and the organizer picks sides. An explicit pick that contradicts conclusive id evidence is rejected. The replay always takes path 1, and a mismatch with the manifest rejects the game. |
| Game numbering | Unique per match | Already enforced: V2 created `match_games` with `unique (match_id, game_number)` (verified on the migrated local database), so no migration is needed. Without an explicit number, a linked game becomes the next game of the series, and a bulk link numbers games in the order given. |
| Replay actor | Dedicated `replay-bot` profile with role `admin`, no login | It owns the replayed tournaments, and every row the replay writes is credited to it (`requested_by`, `created_by`, audit actor). The demo organizer is `tournament_staff` (organizer) on each tournament, which gives it organizer analytics. The audit trail shows what was machine-loaded. |
| Organizer import UI | Full, in phase 1 | On the organizer's match detail: link an OpenDota game (match id and game number), bulk-link a whole series (numbered in the order given), a status badge per game, a sides picker shown only when resolution is inconclusive, retry for failed imports with a readable failure reason per `error_code`, and the import event timeline from `match_import_events`. |
| Tooling | Python in `tools/replay/` | `manifest.py`, `fetch.py` and `recompute.py`, standard library only. The optional OpenDota key is read from the `OPENDOTA_API_KEY` environment variable and never committed. The recompute reads only the raw cache, never the database or the Java code, so a normalizer bug cannot hide in both. |
| Current rosters | The last event's lineup stays active | See the manifest builder above. |

**Recompute, first version (phase 1 exit check).** Per team per event: series won and lost, games won and lost. Per player per event: games, kills, deaths, assists, GPM and XPM averages. The script compares these with the organizer and public analytics endpoints for the replayed tournaments and lists every mismatch.

**Schema changes in phase 1** (forward-only Flyway migrations, Supabase types regenerated afterwards): V37 adds `teams.opendota_team_id`, `match_games.side_source`, the worker's `next_attempt_at`, `lease_expires_at` and `claim_token`, and three error codes (`SIDE_RESOLUTION_FAILED`, `SIDE_CONFLICT`, `PROCESSING_ABANDONED`). Payload source and raw retention need no migration: the provenance (`rawRetention`, `payloadSource`, `cacheKey`, `sha256`, `payloadVersion`, `fetchedAt`) is merged into `match_imports.metadata`, and under `stub` it replaces `match_games.raw_response` and each `match_players.raw_player`.

**Progress (4 December 2026):** local stack running (setup in `supabase/README.md`); V37 applied; #159 worker and #157 linked-import API done, with unit tests and integration tests on the local stack. Payload source (`live`/`cache`) and raw retention (`full`/`stub`) done. Manifest builder and fetcher done in `tools/replay/` (usage and cache contract in its README); the TI 2026 manifest is built (147 games, 58 series, 16 teams) all 147 games are cached (8.3 MB, all parsed, checksums verified) and the rosters derived (16 teams, 5 starters each, no substitutes; 80 active memberships). Two OpenDota gaps found in TI: a game without a series id, joined to its series by team pair and time, and one Bo3 (`s1132773`) with only one listed game, flagged in the manifest's `problems`. Replay command done (`replay` profile; usage and rules in `tools/replay/README.md`), and TI 2026 is loaded on the local stack: 80 profiles, 16 teams, 58 series, 147 games, all imported through the worker from the cache with `stub` retention, 1,470 player rows linked to profiles and teams, games played and won per team in `mv_team_metrics` equal to the manifest for all 16 teams, and a rerun changes nothing. The incomplete Bo3 is stored without a winner (the manifest builder no longer names a winner before a team reaches the majority of the best-of). Deviation from "calls the existing services": the season structure is written by a dedicated repository under the `replay-bot` actor context, because the services are built around a logged-in HTTP user; the games go through the real linked-import path (`LinkedMatchImportService.linkTrusted`) and the worker's processor. Found on the way: a queued import with a non-numeric Dota match id blocked the worker's queue (now skipped by the claim and failed as `MATCH_NOT_FOUND`), and a relative `Path` setting did not bind in the servlet context (now bound as text). Recompute, first version, done (`tools/replay/recompute.py`, reading only the manifest and the cache): on TI 2026 all 1,880 compared values match the API (100%): series results, public team, player and tournament analytics, and the organizer analytics as a local staff account. Its first run found that the replay had no hero catalog, so every player row had no hero; the replay now syncs heroes from `heroes.json` in the cache, checks that every player row has a hero, and can requeue imported games (`DOTAOPS_REPLAY_REIMPORT`). The remaining seven events are in the manifest and cached: 905 games in the season (51 MB), all parsed. Rosters cover 163 players in 240 membership stints, 133 of them active. OpenDota gaps across the season: 13 games without a series id (joined by team pair and time), 21 series ending 1-1 after two games (Bo2 group-stage draws, which OpenDota lists as Bo3; stored as draws), and 10 series with games missing from OpenDota (stored without a winner). Stage calendars in `tools/replay/seasons/2026.json` are still empty, so every series is labelled "Main event" until they are filled in. Full season loaded on the local stack with the replay command: 8 tournaments, 163 profiles, 38 teams, 240 memberships, 121 registrations, 427 series and 905 games, all imported from the cache with no winner mismatches. Both recompute checks pass on the whole season: `recompute_db.py` (base tables against the `mv_*` views, after V38) 50,413 of 50,413 values, and `recompute.py` (raw cache against the public API) 12,505 of 12,505. Organizer import UI done and checked in the browser against the local stack. Stage calendars filled for all eight events from the organizers' and press schedules, checked against the games per UTC day (`stage_sources` in `tools/replay/seasons/2026.json`); every series now has a stage and a day-based round, and the reload changed nothing else. Nine real games are committed as a miniature raw cache in `backend/src/test/resources/opendota/replay-fixtures/` with `ReplayFixtureCacheTest` (checksum, normalization, stub retention). Phase 1 is complete on the local stack. Deferred: publishing the raw cache as a GitHub Release asset (an outward-facing step, needed for the hosted demo in phase 5).

**Phase 1 order:** local stack → migrations → #159 worker → #157 linked-import API → payload source and raw retention → manifest and fetcher (run the TI fetch early, it can take more than a day) → replay command → first local load (TI 2026) → recompute → organizer import UI → remaining seven events.

**Phase 2 progress (4 December 2026):** #170 advanced metrics done. V39 adds typed, nullable per-player columns (position and confidence, lane and lane role, laning at minute 10, lane efficiency, wards placed and killed, camps stacked, stun seconds, teamfight participation, tower and Roshan kills, first blood), `match_games.opendota_parse_version`, `analytics_normalizer_version` and `first_blood_seconds`, and the child tables `match_game_draft` and `match_game_objectives`, with the `match_games` read rule. Definitions, units and null rules are in `docs/reference/analytics-metric-dictionary.md`. The importer (normalizer version 2) fills them idempotently; values outside their valid range and every advanced value of an unparsed game are `null`. The season was reprocessed from the cache: all 905 games parsed, all 9,050 player rows positioned (57% `high`, 40% `medium`, 3% `low` confidence), 21,672 draft rows and 22,902 objectives. `tools/replay/recompute_advanced.py` recomputes every value from the cache with its own position code: 185,525 of 185,525 match. Own-match import (section 3.2) done: "Import my recent matches" on the player's analytics overview calls `POST /api/me/match-imports/recent`, which queues the last 50 public games of the player's linked account (failed ones are queued again, known ones skipped). For an unparsed game fetched live within the replay window (default 7 days), the worker asks OpenDota to parse it and checks again every minute, up to 10 times, without using the import's attempt budget; then it stores the game with or without the parse. The outcome (`parsed`, `timeout`, `request_failed`) is kept in `match_imports.metadata.parse`, and `GET /api/me/match-imports` shows each game as full, basic or waiting. Settings: `DOTAOPS_IMPORT_PARSE_*`. A player with no public games gets an empty state that explains the Dota client setting. The "last 50 games" criterion was checked with a local test player linked to a public pro account, because the author's Steam account has no Dota games; the defense login is settled in phase 5. Decision 19: technical evaluation only. Phase 2 is complete; next is phase 3.

**Phase 3 progress (4 December 2026):** `GET /api/me/analytics/snapshot` (#163) and `GET /api/me/analytics/form` (#164) read one population, the player's own games, standalone imports included, through `PersonalAnalyticsRepository`, in one repeatable-read transaction. The snapshot gives coverage (linked, standalone, parsed, excluded rows, pending and failed imports), summary, top heroes, time context and the last 20 games; the form gives windows of 5, 10 and 20 games against the previous window of the same size and Radiant/Dire and application/standalone splits. States `EMPTY`, `INSUFFICIENT_DATA`, `PARTIAL` and `OK`; values that cannot be computed are `null`. Contract: `docs/reference/personal-analytics-snapshot-api.md`. Frontend done too: the player overview shows a personal snapshot panel and a recent form panel (5, 10 or 20 games, change shown only when both windows are full, side and context splits with a "Not enough games" label), with distinct empty, insufficient and partial states. Each panel loads on its own, cancels stale requests when the filters change and has its own error and retry (#162); the older personal requests run only when the Personal tab is open. Checked on the local test player: 50 standalone games, state `OK`, all three windows comparable. Phase 3 is complete; next is phase 4.

**Phase 4 progress (4 December 2026):** #169 Team Analytics V1 done. `GET /api/teams/{teamId}/analytics` (contract: `docs/reference/team-analytics-api.md`) gives a team's summary, game and series record, recent form, series, hero pool, player contributions and tournament splits from application-linked games only. A player counts for the team recorded on their player row in that game, so a roster change does not rewrite history; former players are marked. Members read their own team; organizers read a team only inside a tournament they manage, from a team picker in the tournament drilldown. Checked on the replayed season as the demo organizer: Team Liquid at TI 2026 shows 21 games (11–10) and 5–3 in series, matching a direct SQL count, with Ace and Nisha marked as former players. #167 Compare V2 done: player and team comparisons keep A and B as separate series with their own denominators, return the server-derived scope and each side's sample with `EMPTY`, `NOT_COMPARABLE`, `INSUFFICIENT_DATA` and `COMPARABLE` states, and team compare has per-team hero pools and a shared-hero table; a missing value is `null`, never `0`. Checked on the replay: Team Liquid against Team Spirit at TI 2026 gives 21 and 29 games, matching Team Analytics. Phase 4 is complete; next is phase 5.

**Phase 5 progress (4 December 2026):** #165 benchmarks done. Method and contract in [analytics-benchmarks.md](../reference/analytics-benchmarks.md). `GET /api/me/analytics/benchmarks` gives the median of OpenDota's per-game percentiles over the newest 10, 20 or 50 own games, per metric, with a "Not enough data" state under 5 games. `GET /api/teams/{teamId}/benchmarks` ranks each of the team's players against every player at the same inferred position (`medium` or `high` confidence) in the scope, with mid-rank percentiles, time-weighted per-minute values, at least 5 games per player and 8 players per group; only the team's own players and each group's size and median are returned. It uses the Team Analytics access rules. Both show on the analytics page (the personal panel on the overview, "Benchmarks by position" in the team view). Checked on the replay: Team Liquid's players at TI 2026 against groups of 16 per position, and across every visible tournament against 29–38 per position; the stored OpenDota keys showed that tower damage is `tower_damage` (a game total) and that deaths are already inverted at the source. Validation suite done ([analytics-validation-results.md](../evidence/analytics-validation-results.md)): 276,617 recomputed values match on the season, 8 of the 9 edge cases are tested, and two bugs were fixed (cancelled games counted as played; time filters placing untimed games by their scheduled or created time). Nine participants done (6 December, #170): team analytics, public team analytics and team compare count only games with all ten player rows, and the team view reports the rest as incomplete. Documentation amendments (section 8) done. Account ids (6 December): the public profile endpoints and the comparison candidates no longer return Steam or OpenDota ids, and candidate search matches an account id only in full; the owner still sees them in `GET /api/me/profile` ([release-baseline.md](../archive/release-baseline.md) 9.1). Hosted demo prepared ([hosted-demo.md](../how-to/hosted-demo.md)): a clean replay is 132 MB locally, about 165–185 MB hosted, so it fits the 500 MB free plan; loading it needs the user's approval.

**Phase 5 note (6 December 2026):** the hosted load, the hosted checks and the demo script of this phase now follow phase 6 of [public-analytics-plan.md](public-analytics-plan.md) (its decision 7), so the hosted project is loaded once, with the V42 game-page data and the public `/stats` pages. The size estimate after V42 is in [hosted-demo.md](../how-to/hosted-demo.md). The demo script will be [demo-script.md](../how-to/demo-script.md), with a logged-out part for the public pages.

## 5. Positions and benchmarks

**Position inference**, per team per game:

| Rule | Position |
| --- | --- |
| `lane_role = 2` (mid) | 2 |
| `lane_role = 1` (safe lane): highest net worth | 1 |
| `lane_role = 1`: the others | 5 |
| `lane_role = 3` (off lane): highest net worth | 3 |
| `lane_role = 3`: the others | 4 |
| roaming or `lane_role = 4` (jungle) | 4, or 5 if 4 is taken |

Ties are broken by last hits. If a team does not end up with exactly one player per position, the remaining players are assigned by farm order and the confidence is `low`. A standard two-one-two lane split gives `high`, tie-breaks give `medium`, and games without lane data have no position. Cohorts use only `medium` and `high`.

**Benchmarks (#165):**

- **Personal view:** OpenDota's `benchmarks` object from each game's payload. It has ten per-hero metrics, each with a raw value and a percentile. The cohort label is "all players on this hero, as computed by OpenDota at import time". OpenDota already inverts `deaths_per_min`, so a higher percentile means fewer deaths (checked on the stored rows; see [analytics-benchmarks.md](../reference/analytics-benchmarks.md)). The importer starts storing this object, which `match_players.benchmarks` was created for.
- **Team and event views:** a DotaOps cohort of the same event (or season), the same inferred position, at least 5 games per player and at least 8 players. The percentile method, ties, zero denominators and missing values are documented in [analytics-benchmarks.md](../reference/analytics-benchmarks.md) (decided 4 December 2026: mid-rank percentiles, the median of per-game OpenDota percentiles in the personal view, at least 5 games per player and 8 players per cohort).

## 6. Phases

Estimated at about 35 hours a week, with exit criteria per phase.

| Phase | Weeks | Work | Exit criteria |
| --- | ---: | --- | --- |
| 0. Foundations | 1 | #146: restrict player-compare and import-read scope (the top finding of the 4 December review). A shared `AnalyticsScope` parser and validator per contract §13 (the core of #161). | Tests show a teammate's history from another team never reaches a comparison, and an unrelated player cannot read import history. |
| 1. Pipeline | 4 | Supabase local stack. #157 linked imports with the full organizer import UI. #159 worker with expiring claims, which also fixes the double-processing and stuck-import findings. Payload source and raw retention. Manifest, fetcher, replay command (section 4.1). First local load (TI 2026), then the rest of the season. Recompute script, first version. | The replayed season appears in the existing organizer and public analytics, and team results match the recompute. |
| 2. Data depth | 2–2.5 | #170: typed positions, lane, benchmarks, draft, laning, vision, fights and objectives, then reprocess the replay from the cache. Own-match import with parse requests. | Your last 50 games are imported. Advanced metrics are present for pro games and `null` (not zero) for unparsed games. User-study decision taken. |
| 3. Player analytics | 2 | #163 snapshot over standalone and linked games, with coverage. #162 stale-response protection in the new snapshot UI. #164 recent form (5/10/20) and splits. | Logged in as yourself, the personal page shows coverage, form, splits and partial labels. |
| 4. Team analytics and compare | 2.5 | #169 Team Analytics V1: the organizer-scoped path for the demo and the member path, with historical rosters. #167 Compare V2: separate A/B series and a real team-vs-team hero comparison. | The organizer account shows team analytics within a replayed event. A roster change does not rewrite history. |
| 5. Benchmarks and demo | 2 | #165 with both cohorts. Validation suite completed. Hosted demo project. Documentation amendments. Demo script. | The full replay loads into the hosted demo within the free-plan size, and every validation check passes. |

Total: about 13–14 weeks. Phase 1 grew from 3 to 4 weeks when the full organizer import UI moved into it.

## 7. Validation and evaluation

**Independent recompute.** A Python script reads the raw cache and the manifest. It computes per event and per season:

- series and game wins and losses per team;
- games, wins, losses, kill/death/assist totals and mean GPM and XPM per player;
- hero picks per player and team;
- picks and bans per team;
- positions, using its own implementation of the section 5 rules.

Tests compare these with the API: counts must match exactly, and means must match after the documented rounding.

**Edge-case fixture** (hand-built games), with the expected behavior from the contract:

| Case | Expected |
| --- | --- |
| Unknown winner | Not in games, wins or losses; reported as an excluded unknown outcome |
| Nine participants | Partial; excluded from team and benchmark metrics |
| Hero without an internal ID | Excluded from hero metrics; provenance kept |
| The same game imported standalone, then linked | Counted once, as the linked game |
| Missing start time | Excluded from time-filtered and trend views |
| Cancelled match | Not a performance fact |
| Unparsed game | Advanced metrics `null`, never zero |
| Stand-in game | Credited to the team the player played for at the time |
| Mid-season transfer | Earlier games stay with the earlier team |

**Thesis evaluation material:** the share of recomputed metrics that match exactly, every mismatch with its root cause, and per-endpoint p50 and p95 latency on the full replay in the hosted demo.

## 8. Documentation changes

| Document | Change |
| --- | --- |
| [release-baseline.md](../archive/release-baseline.md) | The demo environment may hold public OpenDota pro data under real handles, plus data that its users chose to import. No shared-password logins on the hosted demo. |
| [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) | §2: cache-backed raw retention for replayed games. §20.2: the two benchmark cohorts. New: position inference, confidence and `null` rules. |
| `AGENTS.md` | Exception to "preserve `raw_player`": replayed games keep raw data in the versioned cache, with the hash in the database. |
| [backend-analytics-api.md](../reference/backend-analytics-api.md) | Inventory of the new endpoints, as built. |
| [backend-demo-seed.md](../how-to/backend-demo-seed.md) | The old seed is for local development and tests; the hosted demo uses the replay. |
| New: replay dataset guide | How to start the local stack, build the manifest, fetch, replay, verify and reset. Documents the `replay-bot` profile and the derived roster rules. |

## 9. Defense setup

- The hosted demo project contains the replay plus your own imported games, not the old synthetic seed.
- Two logins: your Steam account (PLAYER) for personal analytics, and the organizer account, with a password kept out of the repository, for team and tournament analytics.
- The free plan pauses idle projects. Wake the project the day before and run a smoke test.
- Play and import a few fresh games in the week before, so the personal view has parsed recent games.

## 10. Open decisions

| Decision | When |
| --- | --- |
| Percentile method and minimum samples | Decided 4 December 2026, see [analytics-benchmarks.md](../reference/analytics-benchmarks.md) |

## 11. Risks

| Risk | Mitigation |
| --- | --- |
| OpenDota limits or an outage during fetching | Resumable fetcher; the cache is fetched once; an optional API key |
| Parse requests fail after Valve drops a replay | Partial labels; fresh games before the defense |
| Wrong positions in unusual lane setups | Confidence flag; `low` excluded from cohorts |
| Real names in the published thesis | Documented rationale in `release-baseline.md`; account IDs never shown |
| The hosted demo exceeds 500 MB or is paused | Raw data stays in the cache; measure size after the first load; wake before the defense |
| The plan needs about 13–14 weeks | The date moves; nothing is cut (decided) |
| Import concurrency bugs during bulk loading | Sequential replay until #159's claims land |
| Pro handles break nickname constraints | Deterministic suffixes |

## Appendix: measurements from 4 December 2026

- **One parsed pro match** (OpenDota match 9118184538, league 20635): 347,942 bytes of JSON, 74,461 bytes gzipped. Parse version 22, `lane_role` for all ten players, picks and bans, 9 teamfights, and per-player `benchmarks` for 10 metrics. The importer stores neither `lane_role` nor `benchmarks` today.
- **Kaggle archive:** 50,000 matches, 500,000 player rows, 36.2% anonymous; 158,360 identifiable accounts, of which 3,199 have 10+ games, 745 have 20+ and 17 have 50+.
- **Supabase:** the personal organization is on the free plan, and its three projects were paused.
- **Roles:** `/api/me/analytics*` requires PLAYER; organizer analytics requires ORGANIZER or ADMIN plus a staff relation.
