# Replay tools

Python scripts that collect a season of professional Dota 2 games from OpenDota, so the backend can load them
through the normal import pipeline (see `docs/analytics-data-plan.md`, section 4). They use only the Python
standard library (3.11 or newer).

Run them with `python -I` from the repository root. `-I` keeps the interpreter from loading modules from the
current folder or the user's site packages, which matters because the cache holds downloaded data.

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
     row gets its hero. A game whose players have no hero counts as unclean.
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
   any value differs.

`seasons/<season>.json` lists the events and, per event, optional stage calendars: inclusive UTC date ranges
(`{"name": "Group stage", "from": "2026-08-01", "to": "2026-08-04"}`). A series outside every range gets the stage
"Main event". OpenDota has no stage data, so the calendars are filled in by hand from the event's schedule.

## Advanced metrics check

`recompute_advanced.py` checks the advanced metrics of #170 (positions, laning, vision, fights, draft and objectives;
`docs/analytics-metric-dictionary.md`) after a load or reprocess. It recomputes every value from the raw cache with
its own implementation of the position rules and compares it with the database (read-only, local database only):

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
