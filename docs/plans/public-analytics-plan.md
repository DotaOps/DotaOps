# DotaOps public analytics plan

Agreed in a planning session on 6 December 2026. It adds public analytics, visible without a login, on top of the work in [analytics-data-plan.md](analytics-data-plan.md). [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) stays the canonical analytics contract and [security-and-role-model.md](../reference/security-and-role-model.md) the canonical access model. Section 10 lists the amendments those documents need.

## 1. Goal and constraints

- **Goal:** anyone who opens the site can browse the statistics of public tournament games: average performance of heroes, players and teams, a list of games, and a page for every game. [datdota](https://www.datdota.com) is the model for layout and depth.
- **Data:** the replayed 2026 season (8 events, 905 games) and any public tournament run on DotaOps. No new data source.
- **Defense:** public analytics is part of the defense demo. It is built before the hosted demo is loaded, so the hosted project is loaded once.
- **Scope and dates:** the scope below is fixed. If it is not ready in time, the date moves; nothing is cut (as in the analytics plan).

## 2. Decisions

| # | Topic | Decision | Consequence |
| ---: | --- | --- | --- |
| 1 | Dataset | Only games of public tournaments: `is_public` and status `registration`, `published`, `live` or `finished`, linked to a match, decided and not cancelled | This is the contract's public rule (§12, §16.3). Standalone imports never appear. The existing public endpoints check only `is_public` today; that gap (#171) is closed first. |
| 2 | "Match page" | One page per game (`match_games`), addressed by its Dota match id | A series (`matches`) is shown as context: "Game 2 of 3" with links to the other games. A game with no imported payload has no page. |
| 3 | Tables | One row per hero, player or team across the selected scope | The existing public endpoints return one row per player per tournament, so the tables get new queries. |
| 4 | Game page depth | Scoreboard, draft, items, vision and objectives, plus all four extras: net worth and XP graph, datdota-style laning detail, item and skill builds, win probability (decided 6 December 2026) | Needs new stored data (section 6) and our own model (section 7). |
| 5 | Detail pages | Light pages for heroes, players and teams (decided 6 December 2026) | Every name in a table or on a game page is a link. |
| 6 | Player game lists | A player's games in public tournaments are public facts | The contract says public player analytics is "aggregate only" (§12). It gets an amendment: the list covers public tournament games only, never standalone or private-tournament games. |
| 7 | Timing | Built before the hosted demo load (decided 6 December 2026) | The remaining hosted-demo steps of the analytics plan wait until phase 6 of this plan. |
| 8 | Win probability | Our own logistic-regression model on the net worth and XP lead, trained on the replayed season | OpenDota has no such value. The line is labeled as a DotaOps estimate, with a method document and validation numbers. |
| 9 | New stored data | One migration (V42; V40 and V41 are database security fixes for #145) and normalizer version 3; the season is reprocessed from the raw cache | No OpenDota match calls. Five small constants files are fetched once (section 6). |

Defaults chosen without a separate decision, open to change:

- **Routes** (base path decided 6 December 2026: `/stats`, not `/statistika`): `/stats` (tabs Heroes, Players, Teams, Matches), `/stats/matches/[dotaMatchId]`, `/stats/heroes/[slug]`, `/stats/players/[profileId]`, `/stats/teams/[slug]`. A "Stats" entry is added to the guest and the signed-in navigation. `/analitika` stays the private page; its visitor message links to `/stats`.
- **Existing public endpoints stay.** `/api/public/analytics/*` keeps its shape, because the homepage, the tournament page and `recompute.py` use it. Only its public filter changes (decision 1).
- **Live SQL, no materialized views or caches** unless the latency measurements ask for them (contract §21). Responses of finished tournaments get HTTP cache headers.
- **No new frontend dependency.** The frontend has no chart library; the timeline is drawn as SVG.
- **Identifiers:** the Dota match id is shown (it identifies a game, not a person). Steam and OpenDota account ids are never shown, and the game page has no outbound link to OpenDota, whose match pages list account ids.
- **Small samples:** rows under 5 games are shown, dimmed and without color, and they do not take part in the color scale.

## 3. Starting point

**Already there:**

- Four public aggregate endpoints (players, teams, heroes, tournaments): 10 rows by default, 100 at most, K/D/A, GPM, XPM and hero damage only. About 35 ms at p95 locally.
- Public tournament pages with series results (`/turnirji/[slug]`). No public analytics page, no game page, no public hero, player or team page.
- In the database for every parsed game: per-player K/D/A, last hits, denies, GPM, XPM, net worth, hero and tower damage, healing, level, final items, position with confidence, lane, laning at minute 10, vision, stuns, teamfight participation; the draft (21,672 rows) and the objectives (22,902 rows).

**Only in the raw cache today** (checked on a cached payload): the per-minute gold and XP advantage, per-player minute series, kill and death logs, teamfights, purchase log, skill order and patch. Not in OpenDota at all: win probability.

**Missing reference data:** an item catalog and an ability catalog (names, icons, cost), and patch names.

## 4. Public dataset and disclosure rules

1. One shared predicate decides what is public (decision 1). Every new query and the four existing endpoints use it. A child row is never more public than its tournament.
2. A game that is not public answers `404`, not `403`, so its existence is not revealed.
3. Names come from the public profile and team projections: display name or nickname, team name and logo. A player row with no linked profile shows the hero and "Unlinked player".
4. Never public: account ids, raw or normalized payloads, import status, requester or errors, chat, standalone games, private-tournament games.
5. Team numbers count only complete games (ten player rows), as decided on 6 December. Position groupings use only `medium` and `high` confidence.
6. Missing is never zero. An unparsed game shows its basic scoreboard and a "not parsed" label on every advanced section (state `PARTIAL`).
7. Public responses are paged, have a sort allowlist and go through the existing `RequestRateLimiter` (security model §12, rule 9).

## 5. Pages and endpoints

Endpoint names are working names. All are `GET`, public, and return a dedicated DTO with an allowlist of fields.

### 5.1 Stats tables (`/stats`)

`/api/public/stats/heroes`, `/players`, `/teams`.

| Table | Columns |
| --- | --- |
| Heroes | games, W, L, win %; Radiant and Dire games and win %; bans, pick rate, ban rate, contest rate; average K, D, A, KDA, GPM, XPM, last hits, denies, level, hero damage, tower damage, healing, net worth |
| Players | team, games, W, L, win %, most-played position; average K, D, A, KDA, GPM, XPM, last hits, denies, level, hero damage, tower damage, healing, net worth |
| Teams | games, W, L, win %; series record; per-game team totals of K, D, A, GPM, XPM, last hits, denies; average duration overall, in wins and in losses |

- **Filters:** tournament, date range, patch, team, position, minimum games. They live in the URL, with UTC times (contract §15).
- **Table behavior:** sort by any column (server side), search by name, green/red value coloring within the loaded rows (fewer deaths is better), copy and CSV export.
- **Rates:** pick rate uses the games in scope; ban and contest rates use only games with draft rows and return that denominator.
- **KDA** keeps the existing definition: (kills + assists) / max(deaths, 1) over the summed values.
- The `HeroIcon` 404 for heroes without a bundled picture is fixed here (use `iconUrl` first).

### 5.2 Match list (Matches tab)

`/api/public/games`: newest first, paged. Each row has the Dota match id, tournament, stage and round, date, duration, both teams, the kill score, the winner, and the ten heroes with player names. Filters: tournament, team, player, hero, date range, patch. The tournament page's series rows get links to their games.

### 5.3 Game page (`/stats/matches/[dotaMatchId]`)

`/api/public/games/{dotaMatchId}`.

| Section | Content | Data |
| --- | --- | --- |
| Header | teams and logos, kill score, winner, duration, date, tournament, stage, series strip, patch | stored, patch from V42 |
| Draft | picks and bans in order, per side | stored |
| Scoreboard | per side: hero, player, position, lane, level, K/D/A, last hits, denies, GPM, XPM, net worth, hero damage, tower damage, healing, final items, totals row | stored, item catalog from V42 |
| Timeline | gold and XP advantage per minute (gold earned: the payload has no net worth per minute), win probability line, teamfight bands, kill markers, objective markers per side | V42, section 7 |
| Laning | first blood; one card per map lane with each side's heroes, gold at 10 and the difference, and a verdict; a per-player table with gold at 5 and 10, last hits and denies at 10, kills and deaths at 10, lane efficiency, and the difference from that hero's own average | stored and V42 |
| Builds | Items tab: purchases in time order and the final build. Abilities tab: skill order by level | V42, both catalogs |
| Vision and support | wards placed and destroyed, camps stacked, stun time | stored |

### 5.4 Detail pages

| Page | Content |
| --- | --- |
| Hero | the hero's table row, pick and ban record, results by position, the players with the most games on it, its games |
| Player | public name and team history as played, the player's table row, hero pool, positions played, games in public tournaments |
| Team | record by games and series, players as they played (former players marked), hero pool, most picked and most banned against, games |

Endpoints: `/api/public/stats/heroes/{slug}`, `/players/{profileId}`, `/teams/{slug}` (heroes and teams by slug, so the addresses read well; changed from ids in phase 4). The game lists reuse `/api/public/games` with a filter. The team page reuses the Team Analytics rules (a player counts for the team on their player row).

## 6. New stored data (V42, normalizer version 3)

| Where | What | Source field |
| --- | --- | --- |
| `match_games` | `patch_id`; `radiant_gold_adv` and `radiant_xp_adv` as integer arrays, one value per minute | `patch`, `radiant_gold_adv`, `radiant_xp_adv` |
| per-player series (child row of `match_players`) | gold earned, XP, last hits and denies per minute, as integer arrays | `gold_t`, `xp_t`, `lh_t`, `dn_t` |
| per-player build (same child row) | purchase times and item keys as parallel arrays; skill order as an array of ability ids | `purchase_log`, `ability_upgrades_arr` |
| `match_game_kills` | time, killer slot, victim slot | `kills_log` (the victim through its hero name) |
| `match_game_teamfights` | start, end, deaths, gold and XP swing per side | `teamfights` |
| catalogs | `items`, `abilities`, patch names | OpenDota constants |

Rules, the same as for V39:

- The importer writes every value in `AdvancedMetricsRepository` inside the import transaction. Nothing else writes them.
- Every value is `null` for an unparsed game, and a value outside its valid range is stored as `null`.
- The new tables have the read rule of `match_games`, and browsers cannot write them. Supabase types are regenerated after the migration.
- The season is reprocessed from the cache (`DOTAOPS_REPLAY_REIMPORT=true`). Games imported live get the values when they are imported again.
- The constants (`items`, `item_ids`, `abilities`, `ability_ids`, `patch`) are fetched once into the replay cache next to `heroes.json`, with checksums, and synced the way heroes are. An item or ability id that the catalog does not know keeps its id and shows as "Unknown".
- Arrays are used where the values are read only for one game page. Kills and teamfights are tables because they are filtered by time.

Expected size: about 15–25 MB on top of the 165–185 MB hosted estimate, inside the 500 MB free plan. It is measured after the reprocess.

## 7. Win probability

- **What it is:** an estimate of the Radiant win chance at each minute, drawn on the game timeline. It is a DotaOps model, not a Valve or OpenDota value, and the page says so.
- **Model:** logistic regression, as in the existing draft model (`DotaOps-prediction/draft_model.py`, numpy, coefficients exported as JSON). Inputs per minute: gold lead, XP lead, the game minute and their interaction with time. Towers, barracks and Aegis from the stored objectives are added only if they improve the validation numbers.
- **Training data:** one row per game per minute from the raw cache of the replayed season (905 games, about 40,000 rows).
- **Validation:** leave one event out, eight folds, so no game is in both the training and the test set. Reported: Brier score, log loss, accuracy, a calibration table, all per time bucket (0–10, 10–20, 20–30, 30+ minutes). Baselines: a constant 50 %, "the team ahead in gold wins", and a gold-only model.
- **Serving:** the coefficients live in a versioned JSON resource in the backend. The backend computes the line when the game page is read, from the stored arrays, and returns it with the model version. It is `null` for unparsed games.
- **Check:** a Python copy of the scoring formula runs on the raw cache and must match the API.
- **Limits, stated in the method document:** trained on pro games only, so it is less reliable for amateur tournaments; the line for a replayed game comes from a model that saw that game, which is why the cross-validated numbers are the ones reported.

## 8. Phases

Sizes are relative (S, M, L). Each phase has an exit check.

| Phase | Size | Work | Exit check |
| --- | --- | --- | --- |
| 0. Rules and foundations | S | Contract amendments (section 10). The shared public predicate, also applied to the four existing endpoints (#171). Paging, sort allowlist, rate limit and cache headers for public responses. | Tests show that draft, archived and private tournaments and standalone games never reach a public response. `recompute.py` still matches on the season. |
| 1. Data depth | L | Constants fetched into the cache. Catalogs and V42. Normalizer version 3. Reprocess the season. `recompute_advanced.py` extended to every new value. | All 905 games have the new values, the recompute matches, and the database size is recorded. |
| 2. Tables | M | Three table endpoints. `/stats` with the Heroes, Players and Teams tabs, filters, sorting, coloring and export. Navigation entries. | A guest sees the three tables, and their values match a recompute from the raw cache. |
| 3. Match list and game page | L | Games list. Game endpoint. Scoreboard, draft, items, vision, objectives. Timeline chart. Laning cards and table. Builds tabs. Links from the tournament page, compare history and team analytics. | Every replayed game opens for a guest, an unparsed game shows partial labels, and a non-public game answers 404. |
| 4. Detail pages | M | Hero, player and team endpoints and pages. Links from every table and game page. | From any table row a guest reaches the page and its games. |
| 5. Win probability | M | Training script, validation, model file, backend scoring, the line on the timeline, the method document. | Validation numbers are recorded, and the scoring check matches. |
| 6. Validation, docs and hosted demo | M | Full recompute and latency run. Edge cases. Cypress as a guest. Documentation. Then the hosted load and the hosted checks, step by step with approval ([hosted-demo.md](../how-to/hosted-demo.md)), and the demo script with a logged-out part. | Every check passes on the hosted project. |

Phase 1 comes before the pages because the hosted load depends on it, and because the game page is built once on the full data.

### Phase 0 progress (6 December 2026)

- **Public predicate.** `PublicTournamentVisibility.sqlCondition` builds the tournament part of the public rule in one place: `is_public` and a status from `TournamentStatus.isPublicVisible`. The four public endpoints, the public scope of player and team compare, the compare candidate search and the benchmark cohorts use it. Tournament metrics and most-picked heroes now count only decided games, like the other metrics.
- **Rate limit.** Every `/api/public/**` path goes through `RequestRateLimiter`: 600 requests a minute per IP address by default (`DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE`), then `429 RATE_LIMITED`. `recompute.py` waits and retries on a 429.
- **Moved to phases 2 and 3.** Stable paging, the sort allowlist and cache headers come with the table and game endpoints that need them. The existing endpoints already cap `limit` at 100, and the frontend fetches with `no-store`, so headers on them would change nothing today.
- **Contract amendments.** Done in [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) (§4.3, §12, §16.3, §22), [security-and-role-model.md](../reference/security-and-role-model.md) (§11, §12) and [backend-analytics-api.md](../reference/backend-analytics-api.md). The rest of section 10 belongs to later phases.
- **Exit check.** `AnalyticsEdgeCaseIntegrationTest` shows that games of draft, archived and private tournaments and standalone games reach none of the public metrics, the public compare scope or the candidate search; the backend suite passes (800 tests). On the season, `recompute.py` matches 12,505 of 12,505 values and `recompute_picks.py` 26,384 of 26,384; the pick check went over the limit once and went on after the wait.
- **Client address.** `X-Forwarded-For` and `X-Real-IP` count only from a trusted proxy (`DOTAOPS_TRUSTED_PROXIES`, loopback by default), read from the right, so a client can no longer pick a fresh address. A frontend server with no fixed address (Vercel) names the visitor in `X-DotaOps-Client-IP` with the shared key `DOTAOPS_PROXY_KEY`. The key is set on both sides only for that setup and is a hosted-demo step. The same rule now covers the Steam login and import limits.
- **Database side (#145).** V40 adds the same status rule to `private.can_read_tournament` and the public `v_*` views; V41 takes the analytics views and the `mv_*` views off the Data API for `anon` and `authenticated`. Phase 1 therefore uses V42.

### Phase 1 progress (6 December 2026)

- **Constants.** `fetch.py` stores `items`, `item_ids`, `abilities`, `ability_ids` and `patch` in `replay-cache/constants/` with SHA-256 checksums (`--refresh-constants` fetches them again). Every item key, item id, ability id and patch the season uses is in them.
- **V42 and normalizer version 3.** Catalogs `items`, `abilities` and `patches`; on `match_games` the patch and the gold and XP advantage arrays; `match_player_timelines`, `match_game_kills` and `match_game_teamfights`. Same read rule as `match_games`, no browser writes, rules in [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md). The replay syncs the catalogs from the cache like the heroes.
- **Exit check.** The season was reprocessed from the cache: all 905 games are at normalizer version 3 with a patch, both curves, 10 timeline rows each (9,050, none with a missing series or build) and their kills (48,780, every victim resolved); 899 games have teamfights (5,132), six have none in the payload. `recompute_advanced.py`, extended to every new value, matches 253,400 of 253,400 values; `recompute_db.py` 50,413 of 50,413. The backend suite passes (835 tests).
- **Size.** The V42 data takes about 31 MB locally (timelines 18 MB, kills 11 MB, the rest under 2 MB), above the 15–25 MB estimate; the hosted estimate in [hosted-demo.md](../how-to/hosted-demo.md) is now about 195–215 MB. The local database grew from 435 to 555 MB, mostly audit rows of the reimport.
- **Deviations from section 6.**
  - OpenDota's `gold_t` is total gold earned, not net worth (it never falls), and `radiant_gold_adv` is the Radiant sum of `gold_t` minus the Dire sum on every minute of the season. The payload has no `networth_t` and no `hero_damage_t`. The timeline therefore shows the gold lead, the laning detail shows gold at 5 and 10, hero damage at minute 10 is dropped, and the win probability model uses the gold lead.
  - Purchases are stored as item keys (the payload's form) rather than ids; they join `items.key`.
  - The payload has no `deaths_log`; kills come from each player's `kills_log`, and the victim is the game's player on the killed hero. Kills of other units (Lone Druid's bear) are left out.
  - The patch is stored also for unparsed games, because OpenDota derives it from the start time.
  - No per-side death count for teamfights: OpenDota's `deaths` differs from the sum of the per-player deaths in 447 of 5,132 fights.

### Phase 2 progress (6 December 2026)

- **Endpoints.** `GET /api/public/stats/heroes`, `/players`, `/teams` and `/filters` (`PublicStatsController`, `PublicStatsRepository`), contract in [public-analytics-api.md](../reference/public-analytics-api.md). One query per table returns the scope, the row count and a sorted page; sort keys come from an allowlist, `size` is at most 200, and responses carry `Cache-Control: public, max-age=60`. The old `/api/public/analytics/*` endpoints are unchanged.
- **Page.** `/stats` with the Heroes, Players and Teams tabs, open to guests (`route-access.ts`) and in the guest and signed-in navigation. Filters, sort, page and tab live in the URL (page numbers there start at 1; dates are UTC, the "To" day is included). The server renders the first table, so a shared link opens with its numbers. Cells are colored within the loaded page (fewer deaths and losses are better; names, positions and durations are not colored); rows under 5 games are dimmed and left out of the scale. Copy (TSV) and CSV export cover the loaded page; cells that start with `=`, `+`, `-` or `@` get a leading apostrophe. The frontend now has `npm test` (Node's own test runner with type stripping, no new dependency; `allowImportingTsExtensions` in `tsconfig.json`).
- **Exit check.** A guest gets the three tables (checked in the browser and from the server-rendered page without cookies). `recompute_stats.py` (new) matches **190,422 of 190,422** values against the raw cache, inside each of the 8 tournaments with patch, position, team and `minGames` filters; [analytics-validation-results.md](../evidence/analytics-validation-results.md) has the counts and the latency (p95 at most 52 ms locally). The backend suite passes (842 tests), the frontend type check, lint and unit tests (38) pass.
- **Not done here.** The `HeroIcon` change ("use `iconUrl` first"): `hero-icon.tsx` has uncommitted work of another session, so the icons of the newest heroes still try the bundled picture first (a 404, then `iconUrl`). The season-wide recompute runs only on a database that holds just the season (`--unscoped`); the local one also holds about 170 public games left by test runs, which also show in the local tournament filter.
- **Visitors and `/analitika`.** The private analytics page now links to `/stats`, but a logged-out visitor is sent to the login page before reaching it, so the link shows only to signed-in accounts without analytics.

### Phase 3 progress (6 December 2026)

- **Endpoints.** `GET /api/public/games` (a page of games with tournament, series, team, player, hero, patch and date filters) and `GET /api/public/games/{dotaMatchId}` (one game: header, series strip, draft, objectives, players with items, vision, laning and builds, the lane cards and the timeline) in `PublicGamesController` and `PublicGamesRepository`, contract in [public-analytics-api.md](../reference/public-analytics-api.md) §10–14. Both use the counted-row rule of the stats tables (`PublicStatsRepository.PUBLIC_ROWS`); a game that is missing, not public, cancelled or undecided answers `404 RESOURCE_NOT_FOUND`. `/api/public/stats/filters` now also lists the heroes.
- **Pages.** A Matches tab on `/stats` (newest first, filters in the URL, a row opens the game). The game page `/stats/matches/[dotaMatchId]`: header and series strip, draft, scoreboard with final items, the gold and XP lead chart (SVG, with kills, objectives and teamfights, and a per-minute table), the lane cards and the minute-10 table, builds (purchases and skill order) and vision. The tournament page links every series to its games ("G1 G2 G3"). No section scrolls sideways: columns drop by the section's width.
- **Decisions.** The lane verdict uses the phase 3 default (even under 500 gold per player of a side, no verdict for uneven lanes; on the season 2,180 of 2,715 lanes get one). No OpenDota link on game pages.
- **Exit check.** Every game page of the season opens for a guest (the page and the API, without cookies); an unparsed game shows a partial note and "Not parsed" on every section without data; a game of a private or draft tournament answers 404 from the API and from the page. `recompute_games.py` (new) matches **2,383,202 of 2,383,202** values against the raw cache and `recompute_stats.py` 190,927 of 190,927 ([analytics-validation-results.md](../evidence/analytics-validation-results.md), with the latency: p95 at most 53 ms locally). The backend suite passes (852 tests), the frontend type check, lint and unit tests (139) pass, and the replay unit tests (88).
- **Not found is a real 404.** The `/stats` table page and its loading screen moved into the route group `app/stats/(tables)`, because a loading screen above the game page starts the response before the page knows the game is missing, and the answer was then 200. The tournament page has the same cause: an unknown slug still answers 200 with the not-found text.
- **Links from analytics (added after the phase 3 commit).** Team analytics shows "G1 G2 G3" under each series with public games, and the compare match history links the Dota id of a public game. Both read the public games list (`?teamId=` and the first player's `?profileId=`) in the browser through `usePublicGames`, like the tournament page, so a game of a private tournament gets no link instead of a link to a not-found page; no backend change.
- **Hero icons.** `HeroIcon` asks for a bundled picture only when `public/dota2_hero_icons` has one (`lib/local-hero-icons.ts`, kept in step with the folder by a test), so heroes the folder lacks (Hoodwink, Pangolier, Dark Willow and others) go straight to `iconUrl` without a 404. `iconUrl` first, as phase 2 planned, was dropped: it is a 32×32 minimap icon, while the bundled pictures are 256×144 portraits, so every icon would have changed its look.

### Phase 4 progress (6 December 2026)

- **Endpoints.** `GET /api/public/stats/heroes/{slug}`, `/players/{profileId}` and `/teams/{slug}` (`PublicStatsController`, `PublicDetailRepository`), contract in [public-analytics-api.md](../reference/public-analytics-api.md) §15–19. They read the same counted rows as the tables, limited to the entity, and `row` is the table's own row (`PublicStatsRepository.findHeroRow` and the like). Filters: tournament, patch, time range. The table rows now carry `slug` (teams) and `teamSlug` (players), and `/filters` lists each team's slug.
- **Privacy.** A page exists only for an entity with a public trace without filters (a hero with a counted row or a ban in a public game, a player or team with a counted row); anything else, an unknown key included, is `404 RESOURCE_NOT_FOUND`, so a private profile or team is never revealed. The player page shows only the public name. The team page does not read `team_members` (not public): it shows the players as they played and marks the lineup of the team's latest game in scope; the others are "earlier players".
- **Pages.** `/stats/heroes/[slug]`, `/stats/players/[profileId]` and `/stats/teams/[slug]`, open to guests, server-rendered, with a scope bar (tournament, patch, time range), an overview, the lists of §5.4 and the entity's games (`/api/public/games` with `heroId`, `profileId` or `teamId`). Hero, player and team names link to their pages from the three tables, the Matches tab and the game page; a link from a table carries its tournament, patch and time range, a link from a game page none. No loading screens on these routes, so a missing page answers a real 404. No table scrolls sideways at 1440, 1024, 768 or 375 px.
- **Hero catalog.** `HeroSyncService` now stores `primary_attr` and `attack_type` from OpenDota's hero list (they were always null); the local catalog was filled from `heroes.json` in the cache. The hosted catalog gets them with the replay's hero sync.
- **Exit check.** `recompute_details.py` (new) matches **256,721 of 256,721** values over 880 hero, 658 player and 146 team pages, and its exit check, which follows every row of every table in every tournament to its page and to that entity's games, matches **9,366 of 9,366**; unknown and malformed keys answer 404 and 400 from the API. In the browser, a players-table row with a tournament and patch filter opens the player page on the same scope with the same 18 games. `recompute_stats.py` matches 193,404 of 193,404 (with the slug fields) and `recompute_games.py` still 2,383,202 of 2,383,202. The backend suite passes (855 tests), the frontend type check, lint and unit tests (189), and the replay unit tests (109). Latency p95 is at most 70 ms locally ([analytics-validation-results.md](../evidence/analytics-validation-results.md)).
- **Local data.** `LinkedMatchImportIntegrationTest` commits its rows, so every full backend run leaves seven public "Linked Import" tournaments with games in the local database (229 so far). They show in the local tournament filter and in the unfiltered scope (1,092 games instead of 905). The hosted demo is not affected.

### Phase 5 progress (6 December 2026)

- **Model.** `tools/replay/win_probability.py` (numpy, in the tracked replay tools rather than the ignored `DotaOps-prediction/`) trains a logistic regression on one row per game per minute of the raw cache (905 games, 40,725 rows), with a fixed L2 of 0.001, fitted by Newton's method, deterministic. The model file is `backend/src/main/resources/analytics/win-probability/wp-2026-1.json`; features, file format and score formula are in [public-analytics-api.md](../reference/public-analytics-api.md) §20.
- **Validation.** Leave one event out, eight folds. The shipped model (gold and XP lead, minute, their interactions, towers, barracks, Aegis) scores Brier 0.1779, log loss 0.5253 and accuracy 72.7 %, against 0.2500 / 0.6931 for a constant 50 % and 0.1791 / 0.5289 for a gold-only model; "the side ahead in gold wins" has the same accuracy (72.6 %) but a Brier of 0.2702. Towers, barracks and Aegis were adopted by the rule fixed beforehand (they lower both pooled numbers); the gain comes from minutes 30+. Calibration is within four points in every bin, so no extra pro games were needed. Full tables in [analytics-win-probability.md](../reference/analytics-win-probability.md).
- **Serving.** `WinProbabilityModel` loads the file at startup (an unknown or repeated feature stops the application) and `PublicGamesService` adds `timeline.winProbability` (`modelVersion`, Radiant's chance per minute) to every full game page, scored from the stored curves and objectives; `null` without curves.
- **Page.** A win chance strip under the lead chart with a 50 % line, the label "Win chance · DotaOps model (wp-2026-1)" and a note that it is not a Valve or OpenDota value; one hover readout for both charts; a "Radiant win %" column in the per-minute table, the first column to drop on narrow screens. No sideways scroll at 1440, 1024, 768 or 375 px.
- **Exit check.** `recompute_games.py` scores every full game page in Python from the raw cache and the model file: **40,725 of 40,725** minute values match the API, all exactly; the game pages match 2,426,642 of 2,426,642 values. The backend suite passes (862 tests), the frontend type check, lint and unit tests (211), and the replay unit tests (153).

### Phase 6 progress (6 December 2026, local part)

- **Full recompute on a clean database.** `scripts/hosted-demo.ps1 -Action Reference` built `dotaops_reference` as a new hosted project would be (Flyway V1–V42, replay in 85 s, 163 MB; hosted estimate about 190–215 MB). With a backend on it, every recompute script ran, the season-wide scopes included (`--unscoped`): **3,349,468 of 3,349,468** values match ([analytics-validation-results.md](../evidence/analytics-validation-results.md)). The fingerprint now covers the V42 data too (21 parts), and the script got `-BackendDir`, because another backend ran from `backend/target`.
- **Latency.** On the clean reference every public endpoint answers within 100 ms at p95 (the season-wide team page is the slowest at 92.5 ms; the game page with its win probability line 38.9 ms).
- **Edge cases.** The plan's list was covered by the phase 0–4 integration tests except on the game page itself: a new test opens a game with nine players and no draft, a game with an unlinked player, and a full game without a gold curve (no win probability line).
- **Cypress as a guest.** `public-stats.cy.ts`, `public-stats-game.cy.ts` and `public-stats-details.cy.ts` (20 tests) cover the four tabs, sorting in the URL, the game page with its win chance strip, the way from a table row to its page with the tournament scope, the 404 pages and their HTTP status, and no sideways scroll at 375 and 1440 px. They find their ids through the UI and the public API, so the same command runs against the hosted demo.
- **Documentation.** The rows of section 10 are done. [demo-script.md](../how-to/demo-script.md) is new, with a logged-out part first. [hosted-demo.md](../how-to/hosted-demo.md) has the new size, the V42 load and the public checks for the hosted copy. Correction to section 2: every successful response of the stats and games endpoints carries `Cache-Control: public, max-age=60`, not only those of finished tournaments.
- **Waiting for approval.** The hosted part ([hosted-demo.md](../how-to/hosted-demo.md) section 6): the project, the two loads, the logins and secrets, then the hosted checks above. The exit check ("every check passes on the hosted project") is open until then.

## 9. Validation and evaluation

- **Recompute:** the Python scripts read only the raw cache and the manifest, and compare with the public API: every table value, every game page value and the new V42 values. Counts must match exactly, means after the documented rounding.
- **Edge cases** (integration tests): an unparsed game, nine participants, an unknown winner, a cancelled game, an unlinked player, a game with no draft, a private or draft tournament, and a standalone game requested by its Dota match id.
- **Latency:** `tools/replay/latency.py` gets the new endpoints; p50 and p95 are measured locally and on the hosted project.
- **Cypress:** a guest spec per page. No login is needed.
- **For the thesis:** the recompute match rate for the public pages, the latency table, and the model's validation table.

## 10. Documentation changes

| Document | Change |
| --- | --- |
| [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) | §4.3: rows for the public game page and the public detail pages. §12: a game of a public tournament and a player's list of such games are public; standalone games never. §16.3 and §22: the public-lifecycle gap is closed. |
| [security-and-role-model.md](../reference/security-and-role-model.md) | §11: the public match row names the game page; a note on the public player game list. §12: paging and rate limits are in place. |
| [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) | The V42 columns and tables, the lane verdict rule, kill events, and the null rules. |
| [backend-analytics-api.md](../reference/backend-analytics-api.md) | The new endpoints in the inventory. |
| New: `public-analytics-api.md` | The contract of the public stats and games endpoints. |
| New: `analytics-win-probability.md` | The model: inputs, training data, validation and limits. |
| [analytics-validation-results.md](../evidence/analytics-validation-results.md) | New recompute counts, latency and model numbers. |
| [hosted-demo.md](../how-to/hosted-demo.md) | Size after V42 and the new load order. |
| [analytics-data-plan.md](analytics-data-plan.md) | Phase 5 note: the hosted load now follows this plan. |
| `AGENTS.md` | A V42 section next to the V39 one. |
| [tools/replay/README.md](../../tools/replay/README.md) | Constants in the cache and the new recompute checks. |

## 11. Not copied from datdota

| datdota feature | Why not |
| --- | --- |
| Premium, Professional and Semi-Pro tiers | DotaOps has its own tournaments; the tournament filter replaces the tier filter. |
| Battle, Skirmish, Gank and Solo labels | datdota's own classification. We show OpenDota's teamfights and single kill markers. |
| Assists at minute 10 | The payload has kill and death logs but no assist log. |
| Time in lane and regen gold | Derived values with rules we would have to invent. |
| KAL and gold spent | KDA and net worth cover them. |
| Broadcast section | No source. |

## 12. Open decisions

| Decision | When |
| --- | --- |
| Lane verdict thresholds (how large a gold difference at minute 10 counts as won) | Decided in phase 3: even under 500 gold per player of a side, no verdict for uneven lanes ([analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md)) |
| Extra pro games for model training | Decided in phase 5: not needed, the cross-validated calibration is within four points in every bin ([analytics-win-probability.md](../reference/analytics-win-probability.md)) |
| An outbound OpenDota link on game pages | Decided in phase 3: no link |

## 13. Risks

| Risk | Mitigation |
| --- | --- |
| The model is weak with 905 games | Few inputs, regularization, cross-validation by event, honest labeling; more training games as a fallback |
| Odd lane setups (trilanes, junglers, roamers) break the lane cards | Cards by map lane, a verdict only when both sides are present, the others listed apart |
| Payload gaps (a missing purchase log, a kill-log name with no matching hero) | Stored as `null`, counted in coverage, checked by the recompute |
| Catalogs go stale after a patch | Unknown ids are kept and shown as "Unknown"; the constants can be fetched again |
| Free-plan size | Arrays instead of rows where possible; size measured after the reprocess |
| Scraping or abuse of public endpoints | Paging caps, rate limit, cache headers |
| A real user's tournament games become public | Only for public tournaments, stated in the contract amendment; no account ids, no standalone games |
| The scope is large | The date moves; nothing is cut |
