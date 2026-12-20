"""Per-endpoint latency of the analytics API: p50 and p95 over N sequential calls (plan section 7).

    python -I tools/replay/latency.py --base http://127.0.0.1:8080 --tournament <uuid> --team <uuid> \
        [--team-b <uuid>] [--player <uuid>] [--player-b <uuid>] [--player-team <uuid>] [--game <dota match id>] \
        [--runs 30] [--warmup 3] [--json latency.json]
    python -I tools/replay/latency.py --remote --tournament <uuid> ...

Tokens come from the environment and are never printed or written:

- DOTAOPS_LATENCY_TOKEN: a bearer token of a staff account (an organizer of the tournament, or an admin), for the
  organizer analytics, organizer team analytics and the compare endpoints;
- DOTAOPS_LATENCY_PLAYER_TOKEN: a bearer token of a player, for the personal snapshot and form and, with
  --player-team (a team the player is an active member of), the member team analytics.

An endpoint whose token or ids are missing is skipped and listed as such. Each endpoint is called --warmup times
(not measured), then --runs times one after another; the time is from sending the request to reading the whole
response. p50 and p95 use the nearest-rank method. A call that does not return HTTP 200 counts as an error and is
not in the percentiles. Exit code 1 when any measured endpoint had errors.

--base takes only a backend on this machine (http or https on 127.0.0.1, [::1] or localhost, with an optional port).
A hosted backend is measured with --remote, which reads its URL from DOTAOPS_LATENCY_REMOTE_BASE like the tokens, so
a command line alone cannot send the tokens to another host.
"""

from __future__ import annotations

import argparse
import json
import math
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

PUBLIC, STAFF, PLAYER = None, "staff", "player"

# name, path, query parameters, token kind. {placeholders} are filled from the command line.
TOURNAMENT = "{tournament}"
ENDPOINTS = [
    ("public players", "/api/public/analytics/players", {"tournamentId": TOURNAMENT, "limit": "100"}, PUBLIC),
    ("public teams", "/api/public/analytics/teams", {"tournamentId": TOURNAMENT, "limit": "100"}, PUBLIC),
    ("public heroes", "/api/public/analytics/heroes", {"tournamentId": TOURNAMENT, "limit": "100"}, PUBLIC),
    ("public tournaments", "/api/public/analytics/tournaments", {"limit": "100"}, PUBLIC),
    ("public tournament summary", "/api/public/analytics/tournaments/{tournament}", {}, PUBLIC),
    # The public stats tables (docs/reference/public-analytics-api.md): whole dataset, then one tournament.
    ("stats heroes", "/api/public/stats/heroes", {}, PUBLIC),
    ("stats players", "/api/public/stats/players", {}, PUBLIC),
    ("stats teams", "/api/public/stats/teams", {}, PUBLIC),
    ("stats heroes (tournament)", "/api/public/stats/heroes", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("stats players (tournament)", "/api/public/stats/players", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("stats teams (tournament)", "/api/public/stats/teams", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("stats filters", "/api/public/stats/filters", {}, PUBLIC),
    # The public games (docs/reference/public-analytics-api.md sections 11 and 12): newest page, one tournament, one game page.
    ("games list", "/api/public/games", {}, PUBLIC),
    ("games list (tournament)", "/api/public/games", {"tournamentId": TOURNAMENT, "size": "200"}, PUBLIC),
    ("game page", "/api/public/games/{game}", {}, PUBLIC),
    # The detail pages (sections 15-18): whole dataset, then one tournament.
    ("hero page", "/api/public/stats/heroes/{hero_slug}", {}, PUBLIC),
    ("player page", "/api/public/stats/players/{player}", {}, PUBLIC),
    ("team page", "/api/public/stats/teams/{team_slug}", {}, PUBLIC),
    ("hero page (tournament)", "/api/public/stats/heroes/{hero_slug}", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("player page (tournament)", "/api/public/stats/players/{player}", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("team page (tournament)", "/api/public/stats/teams/{team_slug}", {"tournamentId": TOURNAMENT}, PUBLIC),
    ("organizer analytics", "/api/organizer/analytics", {"tournamentId": TOURNAMENT, "limit": "100"}, STAFF),
    ("organizer tournament", "/api/organizer/tournaments/{tournament}/analytics", {"limit": "100"}, STAFF),
    ("team analytics (organizer)", "/api/teams/{team}/analytics", {"tournamentId": TOURNAMENT}, STAFF),
    ("compare teams", "/api/analytics/compare/teams",
     {"teamAId": "{team}", "teamBId": "{team_b}", "tournamentId": TOURNAMENT}, STAFF),
    ("compare players", "/api/analytics/compare/players",
     {"profileAId": "{player}", "profileBId": "{player_b}", "tournamentId": TOURNAMENT}, STAFF),
    ("personal snapshot", "/api/me/analytics/snapshot", {}, PLAYER),
    ("personal form", "/api/me/analytics/form", {}, PLAYER),
    ("team analytics (member)", "/api/teams/{player_team}/analytics", {}, PLAYER),
]


def nearest_rank(sorted_values: list[float], quantile: float) -> float:
    return sorted_values[max(0, math.ceil(quantile * len(sorted_values)) - 1)]


def fill(template: str, ids: dict) -> str | None:
    try:
        return template.format(**ids)
    except KeyError:
        return None


def build_url(base: str, path: str, params: dict, ids: dict) -> str | None:
    """The full URL, or None when an id it needs was not given."""
    filled_path = fill(path, ids)
    filled = {key: fill(value, ids) for key, value in params.items()}
    if filled_path is None or None in filled.values():
        return None
    return base.rstrip("/") + filled_path + ("?" + urllib.parse.urlencode(filled) if filled else "")


LOCAL_HOSTS = {"127.0.0.1": "127.0.0.1", "localhost": "localhost", "::1": "[::1]"}
SCHEMES = {"http": "http", "https": "https"}
REMOTE_BASE_ENV = "DOTAOPS_LATENCY_REMOTE_BASE"


def local_base(base: str) -> str | None:
    """--base rebuilt from known parts when it names a backend on this machine, else None."""
    parts = urllib.parse.urlsplit(base)
    scheme = SCHEMES.get(parts.scheme)
    host = LOCAL_HOSTS.get(parts.hostname or "")
    if scheme is None or host is None or parts.path.strip("/") or parts.query or parts.fragment or parts.username:
        return None
    try:
        port = parts.port
    except ValueError:  # not a number or out of range
        return None
    return f"{scheme}://{host}" + (f":{int(port)}" if port is not None else "")


def remote_base() -> str | None:
    """The hosted backend's URL from DOTAOPS_LATENCY_REMOTE_BASE, or None when it is missing or not http(s)."""
    base = os.environ.get(REMOTE_BASE_ENV, "").strip()
    parts = urllib.parse.urlsplit(base)
    return base if parts.scheme in SCHEMES and parts.hostname else None


def call(url: str, token: str | None) -> tuple[int, float]:
    headers = {"Accept": "application/json", "User-Agent": "dotaops-replay-tools"}
    if token:
        headers["Authorization"] = "Bearer " + token
    started = time.perf_counter()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as response:
            response.read()
            status = response.status
    except urllib.error.HTTPError as error:
        error.read()
        status = error.code
    return status, (time.perf_counter() - started) * 1000


def measure(url: str, token: str | None, runs: int, warmup: int) -> dict:
    for _ in range(warmup):
        call(url, token)
    times, errors = [], {}
    for _ in range(runs):
        status, millis = call(url, token)
        if status == 200:
            times.append(millis)
        else:
            errors[status] = errors.get(status, 0) + 1
    times.sort()
    return {
        "ok": len(times),
        "errors": errors,
        "p50_ms": round(nearest_rank(times, 0.50), 1) if times else None,
        "p95_ms": round(nearest_rank(times, 0.95), 1) if times else None,
        "max_ms": round(times[-1], 1) if times else None,
    }


def benchmark_base(args, parser):
    if args.runs < 1:
        parser.error("--runs must be at least 1")
    if args.remote:
        if args.base:
            parser.error("pass either --base or --remote")
        base = remote_base()
        if base is None:
            parser.error(f"--remote needs {REMOTE_BASE_ENV} set to the hosted backend's http or https URL")
    else:
        if not args.base:
            parser.error("--base is required (or --remote for the hosted demo)")
        base = local_base(args.base)
        if base is None:
            parser.error(f"refusing --base {args.base!r}: give the backend on this machine as http(s)://127.0.0.1, "
                         "[::1] or localhost with an optional port; use --remote for the hosted demo")
    return base


def skipped_reason(url, kind, tokens):
    if url is None:
        return "missing id"
    if kind is not None and tokens[kind] is None:
        return f"no {kind} token"
    return None


def measure_endpoints(args, base, ids, tokens) -> int:
    results, failed = [], False
    print(f"{args.runs} runs per endpoint after {args.warmup} warm-up call(s), against {base}")
    print("| Endpoint | OK | p50 ms | p95 ms | max ms | Errors |")
    print("| --- | ---: | ---: | ---: | ---: | --- |")
    for name, path, params, kind in ENDPOINTS:
        if args.only and not any(text in name for text in args.only):
            continue
        url = build_url(base, path, params, ids)
        reason = skipped_reason(url, kind, tokens)
        if reason:
            results.append({"endpoint": name, "path": path, "skipped": reason})
            print(f"| {name} | - | - | - | - | skipped ({reason}) |")
            continue
        row = measure(url, tokens[kind], args.runs, args.warmup)
        failed = failed or bool(row["errors"])
        results.append({"endpoint": name, "path": path, **row})
        errors = ", ".join(f"HTTP {code} x{count}" for code, count in sorted(row["errors"].items())) or "-"
        print(f"| {name} | {row['ok']} | {row['p50_ms'] or '-'} | {row['p95_ms'] or '-'} | {row['max_ms'] or '-'} "
              f"| {errors} |")

    if args.json:
        args.json.write_text(json.dumps({
            "base": base, "runs": args.runs, "warmup": args.warmup, "results": results,
        }, indent=2) + "\n", encoding="utf-8")
    return 1 if failed else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", help="backend on this machine, e.g. http://127.0.0.1:8080")
    parser.add_argument("--remote", action="store_true",
                        help=f"measure the backend at ${REMOTE_BASE_ENV} instead (the hosted demo)")
    parser.add_argument("--tournament", help="tournament id")
    parser.add_argument("--team", help="team id (organizer team analytics, compare side A)")
    parser.add_argument("--team-b", help="second team id for compare")
    parser.add_argument("--player", help="profile id (compare side A)")
    parser.add_argument("--player-b", help="second profile id for compare")
    parser.add_argument("--player-team", help="a team the player token's account is an active member of")
    parser.add_argument("--game", help="Dota match id of a public game (game page)")
    parser.add_argument("--hero-slug", help="slug of a hero with public games (hero page)")
    parser.add_argument("--team-slug", help="slug of a team with public games (team page)")
    parser.add_argument("--runs", type=int, default=30)
    parser.add_argument("--warmup", type=int, default=3)
    parser.add_argument("--only", action="append", help="only endpoints whose name contains this text")
    parser.add_argument("--json", type=Path, help="also write the results to this file")
    args = parser.parse_args()
    base = benchmark_base(args, parser)

    ids = {key: value for key, value in {
        "tournament": args.tournament, "team": args.team, "team_b": args.team_b,
        "player": args.player, "player_b": args.player_b, "player_team": args.player_team,
        "game": args.game, "hero_slug": args.hero_slug, "team_slug": args.team_slug,
    }.items() if value}
    tokens = {
        PUBLIC: None,
        STAFF: os.environ.get("DOTAOPS_LATENCY_TOKEN") or None,
        PLAYER: os.environ.get("DOTAOPS_LATENCY_PLAYER_TOKEN") or None,
    }

    return measure_endpoints(args, base, ids, tokens)


if __name__ == "__main__":
    sys.exit(main())
