# Analytics validation results

Phase 5 validation suite from `docs/plans/analytics-data-plan.md`, section 7. Run on 4 December 2026 on the **local
stack** (Supabase in Docker, backend on the same machine) with the full 2026 pro season replayed: 8 tournaments,
427 series, 905 games, all parsed.

## 1. Independent recompute

Four scripts in `tools/replay/` compute the expected values without the Java code and compare them with the API or
the database. Every compared value must be equal (counts exactly, means after the API's rounding: two decimals,
half away from zero).

| Script | Computes from | Compared with | Values | Matched |
| --- | --- | --- | ---: | ---: |
| `recompute.py` | raw cache, manifest | public series, team, player and tournament analytics; organizer tournament analytics | 14,295 | 14,295 |
| `recompute_db.py` | base tables, manifest | `mv_*` analytics views, `matches` | 50,413 | 50,413 |
| `recompute_advanced.py` | raw cache | advanced columns, positions, draft rows, objectives | 185,525 | 185,525 |
| `recompute_picks.py` (new) | raw cache | hero picks per team and per player (public API); picks and bans per team (`match_game_draft`) | 26,384 | 26,384 |
| **Total** | | | **276,617** | **276,617 (100%)** |

What section 7 asks for, and where it is checked:

| Metric | Checked by |
| --- | --- |
| Series and game wins and losses per team | `recompute.py` (API), `recompute_db.py` (views, series won and lost) |
| Games, wins, losses, K/D/A totals, mean GPM and XPM per player | `recompute.py` |
| Hero picks per player and per team | `recompute_picks.py` (games and wins per hero) |
| Picks and bans per team | `recompute_picks.py` (8,892 of its values) |
| Positions (own implementation of section 5) | `recompute_advanced.py` |

**Mismatches on the season: none.** Pro data has no cancelled games, partial games or missing start times, so the
edge cases below are covered by hand-built fixtures instead.

**Rerun after V42 (6 December 2026, public analytics phase 1).** The season was reprocessed from the cache with
normalizer version 3. `recompute_advanced.py` now also checks the patch, the gold and XP advantage curves, every
player's per-minute series, purchases and skill order, the 48,780 hero kills (victim slots included) and the 5,132
teamfights: **253,400 of 253,400** values match. `recompute_db.py`: 50,413 of 50,413. `recompute.py` and
`recompute_picks.py` were not rerun, because they need a running backend; the reprocess changed no value they read
(`recompute_db.py` covers the same base tables).

**Public stats tables (6 December 2026, public analytics phase 2).** `recompute_stats.py` (new) computes the heroes,
players and teams tables of `/api/public/stats/*` and the filter lists from the raw cache and the manifest, and
compares every field, the scope counts, paging and default order: inside each of the 8 tournaments alone and with
patch 60 or 61, position 1 or 5, the two teams with the most games and `minGames`. **190,422 of 190,422** values match
(heroes 133,324, players 48,790, teams 8,156, filters 152). The season-wide scopes are skipped locally, because the
local database also holds about 170 public games left by test runs (1,074 games in the unfiltered scope instead of
905); they run with `--unscoped` on a database that holds only the season, such as the hosted demo. With the backend
running, `recompute.py` (12,505 of 12,505) and `recompute_picks.py` (26,384 of 26,384) were rerun after V42 and still
match.

**Public games (6 December 2026, public analytics phase 3).** `recompute_games.py` (new) computes every game page of
the season and the games list of each tournament from the raw cache, the manifest and the cached constants, and
compares every field with `/api/public/games`: header and series strip, draft, objectives, scoreboard, final items,
vision, the laning values with the hero averages, builds, the timeline (gold and XP lead, kills, teamfights), the lane
cards and verdicts, the list order, paging and filters, and the 404, 400 and cache answers. **2,383,202 of
2,383,202** values match over all 905 game pages (builds 1,337,248, scoreboard 209,055, timeline 191,921, player
laning 117,650, objectives 115,415, draft 109,265, vision 99,550, items 92,395, list 49,622, the rest 61,081). The
contract now states the one reading the first run left open: the difference from a hero average is the row's value
minus the rounded average (the two readings differ on 83 values). `recompute_stats.py` now also checks the hero list
of `/filters`: **190,927 of 190,927** values match. The replay unit tests pass (88).

**Detail pages (6 December 2026, public analytics phase 4).** `recompute_details.py` (new) opens the page of every
hero, player and team of each of the 8 tournaments (880 hero, 658 player and 146 team pages, with `tournamentId`) and
compares every field with the raw cache and the manifest: the table row, positions and unassigned games, a hero's
players and teams, a player's teams, heroes and positions, a team's players with the latest lineup, hero pool and
opponents' picks and bans, plus samples with patch 60 and 61 and a time window, and the 404, 400 and cache answers.
**256,721 of 256,721** values match. Its exit check follows every row of every table to its page (same key, `200`,
`row` equal to the table item) and to the games list of that hero, player or team (game count and order): **9,366 of
9,366**. `recompute_stats.py`, extended to the new slug fields (`teamSlug`, the teams row `slug`, `/filters` team
`slug`), matches **193,404 of 193,404**, and `recompute_games.py` still **2,383,202 of 2,383,202**. The replay unit
tests pass (109). The hero sync never stored `primary_attr` and `attack_type`; it does now (`HeroSyncService`), and
the local catalog was filled from `heroes.json` in the cache.

**Win probability (6 December 2026, public analytics phase 5).** The model `wp-2026-1`
([analytics-win-probability.md](../reference/analytics-win-probability.md)) was validated by leaving one event out: eight folds,
40,725 held-out minutes of 905 games.

| Model | Brier | Log loss | Accuracy |
| --- | ---: | ---: | ---: |
| Constant 50 % | 0.2500 | 0.6931 | 49.3 % |
| Side ahead in gold wins | 0.2702 | n/a | 72.6 % |
| Gold-only model | 0.1791 | 0.5289 | 72.3 % |
| Gold, XP, minute (base) | 0.1794 | 0.5294 | 72.2 % |
| **Base + towers, barracks, Aegis (shipped)** | **0.1779** | **0.5253** | **72.7 %** |

By time bucket the shipped model's Brier score is 0.237 (minutes 0–9), 0.197 (10–19), 0.150 (20–29) and 0.144 (30+).
In each of the ten calibration bins the observed Radiant win rate is within four points of the mean prediction, so the
plan's fallback (extra pro games for training) was not needed. The backend scores the line when a game page is read;
`recompute_games.py` computes it again in Python from the raw cache and the model file, and **40,725 of 40,725**
minute values match, all of them exactly (the tolerance is 0.01). With the line's version and lengths the game pages
now match **2,426,642 of 2,426,642** values. The replay unit tests pass (153).

**Full rerun on a clean, season-only database (6 December 2026, public analytics phase 6).**
`scripts/hosted-demo.ps1 -Action Reference` built `dotaops_reference` as a new hosted project would be: Supabase's
own schemas, Flyway V1–V42, the full replay (85 s), 163 MB. It holds exactly the 905 games of the season, so the
season-wide scopes that the local development database skips ran too (`--unscoped`), against a backend on that
database:

| Script | Compared with | Values | Matched |
| --- | --- | ---: | ---: |
| `recompute_db.py` | `mv_*` views, `matches` | 50,413 | 50,413 |
| `recompute_advanced.py` | advanced columns, positions, draft, objectives, V42 data | 253,400 | 253,400 |
| `recompute.py` | public series, team, player and tournament analytics | 12,505 | 12,505 |
| `recompute_picks.py` | hero picks (API), picks and bans (`match_game_draft`) | 26,384 | 26,384 |
| `recompute_stats.py` | the three tables and the filters, per tournament and season-wide | 248,679 | 248,679 |
| `recompute_games.py` | every game page, the games list, the win probability line | 2,426,814 | 2,426,814 |
| `recompute_details.py` | every hero, player and team page, per tournament and season-wide, and the exit check | 331,273 | 331,273 |
| **Total** | | **3,349,468** | **3,349,468 (100%)** |

The win probability line matched on all 40,725 minutes, every one exactly. `recompute_details.py` compared 1,006
hero, 821 player and 184 team pages and followed 11,328 values of its exit check. The reference fingerprint
(`tools/replay/reports/fingerprint-2026-reference.txt`, 21 parts since V42) is what the hosted load is checked
against ([hosted-demo.md](../how-to/hosted-demo.md)).

## 2. Edge-case fixture

Integration tests on the local database, through the HTTP endpoints. Most cases are in
`AnalyticsEdgeCaseIntegrationTest` (one series with one game per case, checked against team analytics, public team,
player and hero analytics, the personal snapshot and form, and team compare).

| Case | Expected | Test | Result |
| --- | --- | --- | --- |
| Unknown winner | Not in games, wins, losses; reported | `AnalyticsOutcomeIntegrationTest`, `PersonalAnalyticsIntegrationTest`, `AnalyticsEdgeCaseIntegrationTest` | Pass |
| Nine participants | Partial; out of team metrics | `AnalyticsEdgeCaseIntegrationTest`, `TeamAnalyticsServiceTest` | Pass after #170 (6 December) |
| Hero without an internal ID | Out of hero metrics; provider ID kept | `AnalyticsEdgeCaseIntegrationTest`, `LinkedMatchImportIntegrationTest` | Pass |
| Same game standalone, then linked | Counted once, as the linked game | `LinkedMatchImportIntegrationTest` | Pass |
| Missing start time | Out of time-filtered and trend views | `AnalyticsEdgeCaseIntegrationTest` | Pass after fix 2 |
| Cancelled match | Not a performance fact | `PersonalAnalyticsIntegrationTest`, `AnalyticsEdgeCaseIntegrationTest` | Pass after fix 1 |
| Unparsed game | Advanced metrics `null`, never zero | `AdvancedMetricsIntegrationTest`, `AnalyticsEdgeCaseIntegrationTest` | Pass |
| Stand-in game | Credited to the team played for | `AnalyticsEdgeCaseIntegrationTest` | Pass |
| Mid-season transfer | Earlier games stay with the earlier team | `TeamAnalyticsIntegrationTest` | Pass |

Backend suite after the changes: 780 tests, 0 failures, 1 skipped (the disabled nine-participants test).

**Update 6 December 2026 (#170).** Team analytics, public team analytics and team compare now count a game only
with all ten player rows (`AnalyticsRepository.COMPLETE_GAME`; the team view reports the rest in
`coverage.incompleteGames`). The nine-participants test is enabled and passes. The hand-built fixtures of the older
team tests (two or three rows per game) are filled to ten rows with unmatched players
(`PostgresIntegrationTestSupport.completeLineups`), which change no team, player or hero figure. The local replay and
own imports have ten rows in every game, so no real figure changed (checked: Team Liquid, 143 games, 21 at TI 2026).
Backend suite: 792 tests, 0 failures, 0 skipped.

### Bugs found and fixed

Both were in `AnalyticsRepository.filteredWhere`, the filter shared by the public, organizer (protected) and
compare analytics queries. Personal and team analytics already behaved correctly.

1. **Cancelled games counted.** A cancelled game, or a game of a cancelled series, that had a winner counted as a
   played game in the public, organizer and compare analytics (the fixture team showed 7 games instead of 5). Fix:
   the shared filter always leaves out cancelled games and series.
2. **Games without a start time placed in time ranges.** A time filter placed a game by
   `coalesce(started_at, finished_at, ..., scheduled_at, created_at)`, so a game with no start time fell into a
   range by its creation time. Fix: the time filter uses the canonical played-at time only
   (`match_games.started_at`, then `matches.started_at`), as in the personal and team analytics.

### Known gaps left open

- **Organizer operational counts.** `RoleBasedAnalyticsRepository` (games processed, import coverage on the
  organizer page) keeps its own wider time fallback (#161). Its performance tables use the fixed shared filter.

## 3. Latency (local)

`tools/replay/latency.py`: 30 sequential calls per endpoint after 3 warm-up calls, HTTP 200 only, nearest-rank
percentiles. **Local run, not the hosted demo**: backend started with `spring-boot:run` on the same Windows machine
as the database, TI 2026 as the tournament, Team Yandex and Team Spirit as the teams, the replay organizer as the
staff account and a replayed Team Yandex player for the personal endpoints. The hosted run comes later.

| Endpoint | p50 ms | p95 ms |
| --- | ---: | ---: |
| `GET /api/public/analytics/players` | 11.2 | 35.6 |
| `GET /api/public/analytics/teams` | 23.2 | 34.3 |
| `GET /api/public/analytics/heroes` | 29.6 | 33.3 |
| `GET /api/public/analytics/tournaments` | 301.9 | 322.3 |
| `GET /api/public/analytics/tournaments/{id}` | 14.6 | 38.0 |
| `GET /api/organizer/analytics` | 15.3 | 31.3 |
| `GET /api/organizer/tournaments/{id}/analytics` | 43.9 | 60.3 |
| `GET /api/teams/{id}/analytics` (organizer) | 27.9 | 33.9 |
| `GET /api/analytics/compare/teams` | 31.9 | 47.2 |
| `GET /api/analytics/compare/players` | 30.6 | 39.3 |
| `GET /api/me/analytics/snapshot` | 22.5 | 32.2 |
| `GET /api/me/analytics/form` | 6.4 | 31.7 |
| `GET /api/teams/{id}/analytics` (member) | 30.7 | 34.9 |

Public stats tables (6 December 2026, same setup, backend on port 8097; "all" is the unfiltered scope of 1,074
games, "TI" is TI 2026):

| Endpoint | p50 ms | p95 ms |
| --- | ---: | ---: |
| `GET /api/public/stats/heroes` (all) | 45.8 | 48.8 |
| `GET /api/public/stats/players` (all) | 45.7 | 51.0 |
| `GET /api/public/stats/teams` (all) | 45.9 | 48.2 |
| `GET /api/public/stats/heroes` (TI) | 10.2 | 32.2 |
| `GET /api/public/stats/players` (TI) | 23.4 | 31.4 |
| `GET /api/public/stats/teams` (TI) | 29.6 | 45.6 |
| `GET /api/public/stats/filters` | 45.7 | 51.8 |

Public games (6 December 2026, public analytics phase 3, same setup; the list without filters is the newest page of
25 of 1,080 games, the TI list is one page of 200, the game page is TI game 8960991322; the filters now also list the
heroes):

| Endpoint | p50 ms | p95 ms |
| --- | ---: | ---: |
| `GET /api/public/games` (all) | 30.7 | 45.5 |
| `GET /api/public/games` (TI, size 200) | 39.1 | 53.1 |
| `GET /api/public/games/{dotaMatchId}` | 26.9 | 41.2 |
| `GET /api/public/stats/filters` | 45.3 | 60.3 |

Detail pages (6 December 2026, public analytics phase 4, same setup; "all" is the unfiltered scope of 1,086 games,
the tournament is BLAST SLAM VII; Axe, AMMAR_THE_F and Team Falcons):

| Endpoint | p50 ms | p95 ms |
| --- | ---: | ---: |
| `GET /api/public/stats/heroes/{slug}` (all) | 48.7 | 70.2 |
| `GET /api/public/stats/players/{profileId}` (all) | 42.6 | 52.0 |
| `GET /api/public/stats/teams/{slug}` (all) | 49.5 | 67.4 |
| `GET /api/public/stats/heroes/{slug}` (tournament) | 31.2 | 49.6 |
| `GET /api/public/stats/players/{profileId}` (tournament) | 11.6 | 32.1 |
| `GET /api/public/stats/teams/{slug}` (tournament) | 30.1 | 37.4 |

The tournament list is the slow one because it aggregates every public tournament; the local database also holds
about 300 public tournaments left by test runs. The hosted demo will have only the 8 replayed ones.

Public endpoints on the clean reference (6 December 2026, public analytics phase 6): the season-only database
`dotaops_reference` with a backend on port 8098, otherwise the same setup; "season" is the unfiltered scope of the
905 games, the tournament is TI 2026, the game page is TI game 8960991322 with its win probability line, and the
detail pages are Juggernaut, Yatoro and Team Spirit:

| Endpoint | p50 ms | p95 ms |
| --- | ---: | ---: |
| `GET /api/public/analytics/players` | 23.8 | 33.0 |
| `GET /api/public/analytics/teams` | 9.7 | 32.2 |
| `GET /api/public/analytics/heroes` | 30.1 | 32.7 |
| `GET /api/public/analytics/tournaments` | 61.4 | 65.1 |
| `GET /api/public/analytics/tournaments/{id}` | 27.3 | 33.2 |
| `GET /api/public/stats/heroes` (season) | 38.2 | 49.8 |
| `GET /api/public/stats/players` (season) | 21.1 | 43.3 |
| `GET /api/public/stats/teams` (season) | 34.8 | 47.6 |
| `GET /api/public/stats/{heroes,players,teams}` (TI) | 5.0–29.2 | 30.7–33.4 |
| `GET /api/public/stats/filters` | 30.9 | 45.8 |
| `GET /api/public/games` (season) | 30.6 | 36.0 |
| `GET /api/public/games` (TI, size 200) | 33.3 | 46.4 |
| `GET /api/public/games/{dotaMatchId}` | 29.4 | 38.9 |
| `GET /api/public/stats/heroes/{slug}` (season) | 44.7 | 50.4 |
| `GET /api/public/stats/players/{profileId}` (season) | 45.7 | 47.2 |
| `GET /api/public/stats/teams/{slug}` (season) | 77.7 | 92.5 |
| `GET /api/public/stats/{heroes,players,teams}/{key}` (TI) | 11.0–29.9 | 32.3–41.0 |

Every public endpoint answers within 100 ms at p95. The tournament list drops from about 300 ms to 65 ms without the
test leftovers. The win probability line adds no measurable time to the game page (p95 38.9 ms, 41.2 ms in phase 3).

## 4. How to rerun

From the repository root, with the season replayed and a backend running (see `tools/replay/README.md`):

```powershell
python -I tools/replay/recompute.py --season 2026 --api http://127.0.0.1:8080
python -I tools/replay/recompute_db.py --season 2026
python -I tools/replay/recompute_advanced.py --season 2026
python -I tools/replay/recompute_picks.py --season 2026 --api http://127.0.0.1:8080
python -I tools/replay/recompute_stats.py --season 2026 --api http://127.0.0.1:8080
python -I tools/replay/recompute_games.py --season 2026 --api http://127.0.0.1:8080
python -I tools/replay/recompute_details.py --season 2026 --api http://127.0.0.1:8080
python -I tools/replay/win_probability.py train --cache replay-cache --manifest tools/replay/manifests/2026.json `
  --output backend/src/main/resources/analytics/win-probability/wp-2026-1.json --report tools/replay/reports/win-probability-2026.json
python -I -m unittest discover -s tools/replay -p "test_*.py"
```

`recompute.py` checks the organizer endpoint only when `DOTAOPS_RECOMPUTE_TOKEN` holds a staff bearer token.
Latency, with `DOTAOPS_LATENCY_TOKEN` (staff) and `DOTAOPS_LATENCY_PLAYER_TOKEN` (player) set; tokens are read from
the environment and never printed:

```powershell
python -I tools/replay/latency.py --base http://127.0.0.1:8080 --tournament <id> --team <id> --team-b <id> `
  --player <profile id> --player-b <profile id> --player-team <team of the player token> --runs 30
```
