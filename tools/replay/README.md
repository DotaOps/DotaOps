# Replay tools

Python scripts that collect a season of professional Dota 2 games from OpenDota, so the backend can load them
through the normal import pipeline (see `docs/plans/analytics-data-plan.md`, section 4). They use only the Python
standard library (3.11 or newer).

Run them with `python -I` from the repository root. `-I` keeps the interpreter from loading modules from the
current folder or the user's site packages, which matters because the cache holds downloaded data.

This README is the replay dataset guide. End to end: start the local stack (below), build the manifest, fetch,
derive rosters and replay (Steps), verify (Verify), and reset (Reset). The rules the replay applies are under
Roster rules and The `replay-bot` actor.

## Local stack

The replay writes only to the local Supabase stack (Docker and Node.js needed). From the repository root:

```powershell
npx --yes supabase@2.122.1 start -x edge-runtime,realtime,imgproxy,vector,logflare,supavisor,postgres-meta,studio,mailpit,inbucket
```

The database listens on `127.0.0.1:54322` with the stack's default local credentials. Flyway creates the schema when
the backend (or the replay command) starts against it; then apply `supabase/post_flyway_hardening.sql` once. Details
and the stop command: [`supabase/README.md`](../../supabase/README.md), "Local Stack (Docker)".

## Steps

```powershell
python -I tools/replay/manifest.py build --season 2026 --league 19719
python -I tools/replay/fetch.py --season 2026 --league 19719
python -I tools/replay/manifest.py rosters --season 2026
```

Then load the season into the local database (step 4 below), from `backend/`:

```powershell
$env:SUPABASE_DB_URL = "jdbc:postgresql://127.0.0.1:54322/postgres"
$env:SUPABASE_DB_USER = "postgres"; $env:SUPABASE_DB_PASSWORD = "postgres"
$env:DOTAOPS_REPLAY_LEAGUES = "19719"   # optional; empty loads every event of the manifest
.\mvnw spring-boot:run "-Dspring-boot.run.profiles=replay"
```

1. **`manifest.py build`** reads every event in `seasons/<season>.json` from OpenDota's league endpoints and
   writes `manifests/<season>.json`, which is committed. The manifest holds teams, series, the games of each
   series in start order, best-of, score, winner, stage and round. `--league` rebuilds only those events and
   keeps the rest of the existing manifest.
2. **`fetch.py`** downloads every game of the manifest into the raw cache. It is resumable: a cached game is never
   fetched again, so stop it and run it again at any time (also on the next day, when the daily limit is used up).
   `--max-requests` caps one run, default 1500.
3. **`manifest.py rosters`** reads only the cache and adds rosters to the manifest: per event and team, who played
   how many games (under 20% of the team's games makes a player a substitute), the season's membership stints, and
   each player's latest in-game name.
4. **The replay command** (backend, profile `replay`) reads the manifest and loads it. As the `replay-bot` profile
   (role admin, no login) it writes, in one transaction, the player profiles, teams, membership stints, and per event
   a finished public tournament with approved registrations, roster snapshots, and finished series with locked
   slots. It then links every game to its series through the same path as the organizer's linked import, and drains
   the import queue with the worker's processor, which reads each payload from the cache and stores it with `stub`
   raw retention. It ends by checking every game against the manifest (imported, ten players, same winner),
   refreshing the analytics views, and printing a report. Exit code 0 means every game imported cleanly.

   - Every row has a deterministic id from its OpenDota key, so a rerun updates in place: no duplicates, and games
     already imported are not imported again. Series that a rebuilt manifest no longer lists are deleted with their
     games.
   - A profile or team that already claims the OpenDota account or team id (a real user, for example) is linked to,
     never rewritten.
   - Handles that do not fit the nickname rules (2 to 40 characters, unique ignoring case) get `-<account id>`.
   - The captain is the active player with the most games (ties: lower account id); this is arbitrary. Member roles
     are `substitute` or the schema default `support` until position inference (#170) fills real positions.
   - A series that the listed games do not decide (OpenDota missing a game) or that ended in a draw is stored as
     finished without a winner, with a note and `settings.incomplete` or `settings.draw`.
   - Tournaments carry `settings.dataset` (for example `replay:2026:v1`) for a later reset.
   - The command refuses a database that is not on this machine, so a `.env` that points at the hosted project is
     never written to by accident. `DOTAOPS_REPLAY_ALLOW_REMOTE_DATABASE=true` overrides this on purpose.
   - `DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID` adds that profile as organizer staff to every replayed tournament (the demo
     organizer account, for organizer analytics).
   - Before structure, the command syncs the hero catalog from `heroes.json` in the cache, so every imported player
     row gets its hero. A game whose players have no hero counts as unclean. It then syncs the item, ability and
     patch catalogs from `constants/` in the cache.
   - `DOTAOPS_REPLAY_REIMPORT=true` queues the replayed games that already imported (or failed) again, for example
     after the hero catalog or the import code changed. Without it a rerun leaves imported games alone.
5. **`recompute.py`** checks the backend's analytics against values it computes itself from the manifest and the
   cache (no database access). Start the backend against the replayed database, then:

   ```powershell
   python -I tools/replay/recompute.py --season 2026 --league 19719 --api http://127.0.0.1:8080
   ```

   It compares the public series results (teams, best-of, score, winner), the public team, player and tournament
   analytics, and, when `DOTAOPS_RECOMPUTE_TOKEN` holds a bearer token of a staff member of the tournament, the
   organizer analytics. Rounding follows the backend (two decimals, half away from zero). The report goes to
   `reports/recompute-<season>.json` with the share of matching values and every mismatch; the exit code is 1 when
   any value differs. The public API allows 600 requests a minute per IP address by default
   (`DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE`); on a `429` the script waits for the next minute and tries again, up to
   three times. `latency.py` does not wait, so raise the limit for the backend you measure.

`seasons/<season>.json` lists the events and, per event, optional stage calendars: inclusive UTC date ranges
(`{"name": "Group stage", "from": "2026-08-01", "to": "2026-08-04"}`). A series outside every range gets the stage
"Main event". OpenDota has no stage data, so the calendars are filled in by hand from the event's schedule
(`stage_sources` records where each calendar came from).

A playoff stage can name its format: `"bracket": "double_elimination"` or `"single_elimination"`. OpenDota has no
bracket either, so `bracket.py` derives it from the results: a team's first series is in the upper bracket when its
loser plays again in the stage, a series between an upper- and a lower-bracket team is the grand final, and a round is
one more than the latest round either team played in that bracket. Each series gets `bracket_section` (`upper`,
`lower`, `grand_final`, `third_place`, or `null` in a single-elimination bracket), a round number and name counted
within its section ("Lower bracket quarterfinals"), and `sources`: per team, the series it came from as its `winner` or
`loser`. The replay stores the section in `matches.bracket_section` (V54) and the sources as the locked slots'
`source_type` and `source_match_id`, which the public bracket draws. A series without a decided winner (OpenDota missing
a game) advances the team that plays on; the manifest lists such cases under `bracket_problems`. A knockout stage of
single series (TI's elimination round, a last-chance stage) is a `single_elimination` stage with one round: each series
is a "Seeding match" when its loser plays in a later stage, else an "Elimination match".

A group stage names its format instead: `"groups": "round_robin"`, `"gsl"` or `"swiss"`. `stages.py` splits the
stage into groups, the teams that played each other. A stage with one group takes the stage's name, several groups
are "Group A", "Group B" and so on in the order of their first series, and `group_names` in the season (group name to
one of its teams) overrides the letters. A group whose teams all come from one larger earlier group is that group's
tiebreaker ("Group B tiebreaker"). Round names follow the format: "Group A, day 2" in a round robin, the four GSL
series ("Group A, opening match", "winners' match", "elimination match", "decider match") and Swiss rounds with the
record both teams had ("Round 3 (1-1)"). The manifest lists each event's groups under `groups` (name, stage, format,
order, teams) and each series' group under `group`. The replay stores them in `tournament_groups` (the stage and format
in `settings`), `tournament_group_teams` and `matches.group_id`, so `v_group_standings` ranks them. A tiebreaker is
not stored as a group, because a team belongs to one group per tournament; its series stay in the stage with their
round names. After changing the stages, derive the rounds again without calling OpenDota (this also joins split
series, below):

```powershell
python -I tools/replay/manifest.py rounds --season 2026
```

OpenDota sometimes lists one series under two series ids, for example BLAST SLAM VIII's grand final as 1-2 and 0-1.
The manifest joins two undecided series between the same teams with the same best-of when the second starts within six
hours of the first's last game and their games together make one series (no game after a team reached the majority,
and that majority reached). The joined series keeps the first key and lists the other under `merged_series`; on the
next replay the dropped series is deleted and its games are imported again into the joined one. In 2026 this joins
BLAST SLAM VIII's grand final (3-1) and two BLAST SLAM VII last-chance series (2-0 each).

## Verify

Independent checks, each with exit code 0 when every value matches:

| Script | Compares | Needs |
| --- | --- | --- |
| `recompute.py` | manifest and raw cache against the public (and optionally organizer) API | running backend (step 5) |
| `recompute_db.py` | base tables and manifest against the `mv_*` analytics views | local database, read-only |
| `recompute_advanced.py` | raw cache against the #170 advanced metric columns and the V42 game-page data | local database, read-only |
| `recompute_picks.py` | raw cache against hero picks per team and player (public API) and picks and bans per team (`match_game_draft`) | running backend |
| `recompute_stats.py` | manifest and raw cache against the public stats tables and filters (`/api/public/stats/*`) | running backend |
| `recompute_games.py` | manifest, raw cache, constants and the win probability model against the public games list and every game page (`/api/public/games/*`) | running backend |
| `recompute_details.py` | manifest and raw cache against every hero, player and team page (`/api/public/stats/{heroes,players,teams}/{key}`) and the way from each table row to its page and games | running backend |

```powershell
python -I tools/replay/recompute_db.py --season 2026
```

`recompute_db.py` takes `--league` to check one event and `--json <file>` for the full mismatch list; the rules are
in its docstring. A game without a known winner is left out of games, wins and losses, and a missing value is never
read as zero. The unit tests of the scripts run with
`python -I -m unittest discover -s tools/replay -p "test_*.py" -v` (database tests skip without the local stack).

```powershell
python -I tools/replay/recompute_stats.py --season 2026 --api http://127.0.0.1:8080
```

`recompute_stats.py` checks every field, the scope counts, the paging and the default order of the heroes, players
and teams tables, and the filter lists, inside each tournament of the season with patch, position, team and
`minGames` filters; its docstring has the rules. Scopes without a tournament run only when the API's unfiltered scope
has exactly the season's games, or with `--unscoped` for a database that holds only the season. `--json <file>`
writes every mismatch; an API that is not on this machine needs `--allow-remote-api`.

```powershell
python -I tools/replay/recompute_games.py --season 2026 --api http://127.0.0.1:8080
```

`recompute_games.py` checks every field of every game page of the season (draft, objectives, scoreboard, items,
vision, laning, builds, timeline and lane verdicts), the games list inside each tournament with its order, paging and
filters, and the 404, 400 and cache answers. It also scores the win probability line of every full game page from
the model file (`--model <file>`, one of the model files in
`backend/src/main/resources/analytics/win-probability/`, default `wp-2026-1.json`) as
contract section 20 describes, in its own "win probability" area: the model version and the number of minutes must
match exactly, and each value within 0.01; it prints the exact matches too (`win probability line: <within>/<values> within 0.01, <exact> exact`).
A missing model file or a feature name it does not know stops the run. It uses the same scope rule and `--unscoped`
as `recompute_stats.py`; `--league` checks one event, and the report goes to
`reports/recompute-games-<season>.json` (or `--json <file>`).

```powershell
python -I tools/replay/recompute_details.py --season 2026 --api http://127.0.0.1:8080
```

`recompute_details.py` opens the page of every hero, player and team of each tournament (with `tournamentId`) and
checks every field: the table row, positions, players, teams, hero pool, opponents' picks and bans and the latest
lineup, plus samples with patch and time filters. Its exit check follows each table row to its page and to the games
list of that hero, player or team. It also checks the 404, 400 and cache answers. A full run is about 3,300 requests
(6–7 minutes under the rate limit); it uses the same scope rule and `--unscoped` as `recompute_stats.py`, `--league`
checks one event, and the report goes to `reports/recompute-details-<season>.json` (or `--json <file>`).

## Win probability model

```powershell
python -I tools/replay/win_probability.py train --cache replay-cache --manifest tools/replay/manifests/2026.json `
  --output backend/src/main/resources/analytics/win-probability/wp-2026-1.json `
  --report tools/replay/reports/win-probability-2026.json
```

`win_probability.py` trains the game page's win probability line (public analytics phase 5) from the raw cache only:
one row per game per minute, leave-one-event-out validation, the baselines and the choice of features, then the final
fit on the whole season, written as the backend's model file. A rerun gives the same weights; only `createdAtUtc`
changes. `score --match <id>` prints one cached game's line. The method and the validation numbers are in
[analytics-win-probability.md](../../docs/reference/analytics-win-probability.md).

## Demo content

```powershell
python -I tools/replay/content.py --season 2026 --db-url jdbc:postgresql://127.0.0.1:54322/dotaops_reference
```

`content.py` writes `content/<season>.sql`: a description, prize pool and photo for every replayed tournament and a
short bio for every replayed player. The tournament texts are written by hand in the script, from the reports listed
next to each event; the photos are links to those reports' share images, nothing is copied. The bios come from the
replayed games only (teams, position, games, wins, heroes, titles and finals), without pronouns. The replay resets
these columns on every run, so `scripts/hosted-demo.ps1` applies the file after it (Reference and Load). None of them
is in the fingerprint. Run the script again after a change to the manifest or the event texts.

## Reset

There is no script that removes only the replayed dataset yet. Tournaments carry `settings.dataset`
(`replay:<season>:v<n>`) so one can be written later. Today:

- **Reload after a manifest or code change:** run the replay command again. It updates rows in place, deletes series
  that the manifest no longer lists, and with `DOTAOPS_REPLAY_REIMPORT=true` reprocesses every game from the cache.
- **Start from an empty database:** stop the stack with `npx supabase@2.122.1 stop --no-backup` (drops the local
  data volume), start it again, apply the schema and the hardening SQL, and run the replay command.

## Roster rules

`manifest.py rosters` derives rosters from who actually played; nothing comes from a roster API. These are derived
values, not facts from the organizers:

- **Per event:** every player who played for a team is on its roster snapshot. A player with under 20% of the team's
  games in that event is a `substitute`, everyone else a `starter`.
- **Membership stints:** a stint covers a player's games for one team across consecutive events of that team.
  `joined_at` is the first game of the stint and `left_at` the last one.
- **Active lineup:** a stint stays open (`is_active = true`, `left_at = null`) only when it reaches the team's most
  recent replayed event, the player was a starter there, and the player did not play for another team afterwards.
  Without this rule no membership would be active at the end of the season.
- **Credit per game:** a player row counts for the team the player played for in that game, so a later transfer does
  not move earlier games.
- **Captain:** the active player with the most games (ties: lower account id). This is arbitrary.

## The `replay-bot` actor

The replay command creates one profile, `replay-bot` (role `admin`, no `auth.users` account, so nobody can log in as
it). It owns every replayed tournament and is the actor of every row the replay writes (`requested_by`,
`created_by`, audit entries), so the audit trail shows what was machine-loaded. Pro players get placeholder `player`
profiles without a login, keyed by their OpenDota account id. The demo organizer gets organizer analytics through
`DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID`, which adds it as tournament staff on each replayed tournament.

## Advanced metrics check

`recompute_advanced.py` checks the advanced metrics of #170 (positions, laning, vision, fights, draft and objectives)
and the V42 game-page data (patch, gold and XP advantage curves, per-player series, purchases, skill order, kills and
teamfights; `docs/reference/analytics-metric-dictionary.md`) after a load or reprocess. It recomputes every value from the raw
cache with its own code, including the position rules and the kill victims (through `heroes.json`), and compares it
with the database (read-only, local database only):

```powershell
python -I tools/replay/recompute_advanced.py --season 2026
```

To reprocess the replayed games after a normalizer change, run the replay command with
`DOTAOPS_REPLAY_REIMPORT=true`.

## Test fixtures

`backend/src/test/resources/opendota/replay-fixtures/` is a miniature raw cache of nine real games from the 2026
season, in the same layout as `replay-cache/` (`matches/<id>.json.gz` and `index.jsonl`, copied byte for byte).
`cases.json` says why each game was chosen: a Bo5 decider, a game OpenDota lists without a series id, the only game
of an incomplete series, a Bo1, both games of a Bo2 draw, the shortest and longest games, and a team with a
substitute. `ReplayFixtureCacheTest` reads each one through `CachedMatchPayloadSource` (checksum included),
normalizes it and checks a complete ten-player game, then checks that `stub` retention keeps no raw player data.
To replace a fixture, copy the game's file and its last index line from the full cache and update `cases.json`.

## OpenDota access

The scripts send at most one request per second, retry rate limits (429, after 60 s) and server errors with
back-off, and identify themselves as `dotaops-replay-tools`. An API key is optional; to use one, set it in the
environment and never in a file:

```powershell
$env:OPENDOTA_API_KEY = "<key>"
```

## Raw cache

The cache is `replay-cache/` at the repository root (ignored by Git; `--cache` picks another folder). The backend
reads it when `DOTAOPS_IMPORT_PAYLOAD_SOURCE=cache`, from `DOTAOPS_REPLAY_CACHE_DIR` (default `../replay-cache`,
relative to `backend/`). The contract, shared with `CachedMatchPayloadSource.java`:

- `matches/<match_id>.json.gz` is the gzip of the exact `/matches/<match_id>` response body, never re-serialized.
- `index.jsonl` has one JSON line per fetch: `match_id`, `sha256` (of the uncompressed body), `bytes`,
  `fetched_at`, `version` (OpenDota's parse version, `null` for an unparsed game) and `league_id`. When a game is
  fetched again, the last line for its `match_id` wins.
- A file whose checksum does not match the index, or that the index does not list, is rejected.
- `heroes.json` is the exact `/heroes` response body. `fetch.py` stores it on its first run; `--refresh-heroes`
  fetches it again (after a patch adds a hero).
- `constants/<name>.json` is the exact `/constants/<name>` response body for `items`, `item_ids`, `abilities`,
  `ability_ids` and `patch`, and `constants/index.json` holds each file's `sha256`, `bytes` and `fetched_at`.
  `fetch.py` stores them on its first run (five requests); `--refresh-constants` fetches them again (after a patch
  adds items or abilities). The replay syncs the item, ability and patch catalogs from them before structure and
  rejects a file whose checksum does not match. Without them the games still import; their item and ability ids then
  show as unknown.
