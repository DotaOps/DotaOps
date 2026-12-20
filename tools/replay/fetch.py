"""Fetches every game of a season manifest into the raw cache (plan section 4, "Fetcher").

    python -I fetch.py --season 2026 [--league 19719] [--max-requests 1500]

Resumable: a game already in the cache (file present and indexed) is never fetched again, so the command can be
stopped and restarted at any time, also across days when OpenDota's daily limit is reached. At most one request
per second by default. Each cached game is the exact response body, gzipped, with its SHA-256, fetch time and
OpenDota parse version in index.jsonl. The hero list (/heroes) is stored once as heroes.json, so the replay can fill
the hero catalog without an API call; --refresh-heroes fetches it again. The same holds for the constants the item,
ability and patch catalogs need (constants/<name>.json with checksums in constants/index.json); --refresh-constants
fetches them again, for example after a patch adds items.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

from cache import CONSTANTS, RawCache  # noqa: E402
from opendota import OpenDota, OpenDotaError  # noqa: E402

HERE = Path(__file__).resolve().parent


def refresh_catalogs(args, cache, api):
    heroes = cache.root / "heroes.json"
    if args.refresh_heroes or not heroes.exists():
        body = api.get_bytes("/heroes")
        if not isinstance(json.loads(body), list):
            raise SystemExit("OpenDota /heroes did not return a list.")
        heroes.parent.mkdir(parents=True, exist_ok=True)
        partial = heroes.with_suffix(".json.partial")
        partial.write_bytes(body)
        partial.replace(heroes)
        print(f"Stored {len(json.loads(body))} heroes in {heroes.name}")
    for name in CONSTANTS:
        if args.refresh_constants or not cache.has_constant(name):
            body = api.get_bytes(f"/constants/{name}")
            if not isinstance(json.loads(body), (dict, list)):
                raise SystemExit(f"OpenDota /constants/{name} did not return JSON data.")
            entry = cache.put_constant(name, body)
            print(f"Stored constants/{name}.json ({entry['bytes']:,} bytes)")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only fetch these league ids")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--max-requests", type=int, default=1500,
                        help="stop after this many requests (stay under the daily limit)")
    parser.add_argument("--min-interval", type=float, default=1.0, help="seconds between requests")
    parser.add_argument("--refresh-heroes", action="store_true", help="fetch heroes.json again")
    parser.add_argument("--refresh-constants", action="store_true", help="fetch the constants again")
    args = parser.parse_args()

    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    api = OpenDota(min_interval=args.min_interval)

    todo = [
        (event["league_id"], game["match_id"])
        for event in manifest["events"]
        if not args.league or event["league_id"] in args.league
        for series in event["series"]
        for game in series["games"]
        if not cache.has(game["match_id"], index)
    ]
    refresh_catalogs(args, cache, api)

    print(f"{len(todo)} game(s) to fetch into {cache.root}")

    fetched, unparsed, failed = 0, 0, []
    for position, (league_id, match_id) in enumerate(todo, start=1):
        if api.requests_made >= args.max_requests:
            print(f"Stopped at the request budget ({args.max_requests}); run again to continue.")
            break
        try:
            body = api.get_bytes(f"/matches/{match_id}")
        except OpenDotaError as error:
            failed.append((match_id, str(error)))
            print(f"  [{position}/{len(todo)}] {match_id}: {error}")
            continue
        entry = cache.put(match_id, body, league_id)
        fetched += 1
        if entry["version"] is None:
            unparsed += 1
        if position % 25 == 0 or position == len(todo):
            print(f"  [{position}/{len(todo)}] {match_id}: {entry['bytes']:,} bytes, version {entry['version']}")

    print(f"Fetched {fetched}, of which {unparsed} unparsed (no version); {len(failed)} failed; "
          f"{api.requests_made} requests made.")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
