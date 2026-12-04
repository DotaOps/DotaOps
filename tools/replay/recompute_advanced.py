"""Independent check of the advanced metrics (#170, V39) of a replayed season against the database.

    python -I tools/replay/recompute_advanced.py --season 2026 [--league 19719] [--json report.json]

For every game of the manifest it reads the raw cached payload and computes, without the Java code:

- per game: OpenDota parse version, first-blood time, the draft (order, pick or ban, side, hero) and the objectives
  (type, time, side);
- per player: position and confidence (its own implementation of plan section 5), lane, lane role, roaming, last
  hits, denies, gold and XP at minute 10, lane efficiency, wards placed and killed, camps stacked, stun seconds,
  teamfight participation, tower and Roshan kills, first blood.

It compares them with match_games, match_players, match_game_draft and match_game_objectives. A value outside its
valid range is expected to be null (missing, never zero). Exits 1 on any mismatch. Read-only; refuses a database that
is not on this machine unless --allow-remote-database is given.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import Counter
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import pgwire  # noqa: E402
from cache import RawCache  # noqa: E402

HERE = Path(__file__).resolve().parent
LANE_ROLE_NAMES = {1: "safe", 2: "mid", 3: "off", 4: "jungle"}
PLAYER_COLUMNS = [
    "position", "position_confidence", "lane", "lane_role", "is_roaming", "last_hits_10", "denies_10", "gold_10",
    "xp_10", "lane_efficiency_pct", "observers_placed", "sentries_placed", "observers_killed", "sentries_killed",
    "camps_stacked", "stun_seconds", "teamfight_participation", "tower_kills", "roshan_kills", "firstblood_claimed",
]


def whole(value, low=0, high=2**31 - 1):
    if isinstance(value, bool) or not isinstance(value, int):
        return None
    return value if low <= value <= high else None


def fixed(value, places: int, low: Decimal, high: Decimal):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return None
    number = Decimal(repr(value)).quantize(Decimal(1).scaleb(-places), rounding=ROUND_HALF_UP)
    return number if low <= number <= high else None


def minute_ten(series):
    return whole(series[10]) if isinstance(series, list) and len(series) > 10 else None


def team_positions(players: list[dict]) -> dict[int, tuple[int, str]]:
    """Plan section 5, written from the rules' text: lanes first, then roamers, then a farm-order fallback."""
    if len(players) != 5 or any(whole(p.get("lane_role"), 1, 4) is None for p in players):
        return {}

    def farm_key(p):
        net = p.get("net_worth") if isinstance(p.get("net_worth"), int) else -1
        hits = p.get("last_hits") if isinstance(p.get("last_hits"), int) else -1
        return (-net, -hits, p["player_slot"])

    def tied(group):
        return len(group) > 1 and farm_key(group[0])[0] == farm_key(group[1])[0]

    roam = sorted((p for p in players if p.get("is_roaming") is True or p["lane_role"] == 4), key=farm_key)
    lanes = {role: sorted((p for p in players if p not in roam and p["lane_role"] == role), key=farm_key)
             for role in (1, 2, 3)}
    wanted: dict[int, int] = {}
    for p in lanes[2]:
        wanted[p["player_slot"]] = 2
    for role, (core, rest) in ((1, (1, 5)), (3, (3, 4))):
        for rank, p in enumerate(lanes[role]):
            wanted[p["player_slot"]] = core if rank == 0 else rest
    for p in roam:
        wanted[p["player_slot"]] = 5 if 4 in wanted.values() else 4
    ties = tied(lanes[1]) or tied(lanes[3]) or tied(roam)

    if sorted(wanted.values()) == [1, 2, 3, 4, 5]:
        textbook = [len(lanes[1]), len(lanes[2]), len(lanes[3]), len(roam)] == [2, 1, 2, 0]
        confidence = "high" if textbook and not ties else "medium"
        return {slot: (pos, confidence) for slot, pos in wanted.items()}

    result, holders, waiting = {}, set(), []
    for p in sorted(players, key=farm_key):
        pos = wanted[p["player_slot"]]
        if pos in holders:
            waiting.append(p)
        else:
            holders.add(pos)
            result[p["player_slot"]] = (pos, "low")
    free = [pos for pos in range(1, 6) if pos not in holders]
    for p, pos in zip(waiting, free):
        result[p["player_slot"]] = (pos, "low")
    return result


def expected_game(payload: dict) -> dict:
    version = whole(payload.get("version"), 1)
    players = [p for p in payload.get("players", []) if isinstance(p.get("player_slot"), int)]
    if version is None:
        return {"parse_version": None, "first_blood": None, "draft": [], "objectives": Counter(),
                "players": {p["player_slot"]: dict.fromkeys(PLAYER_COLUMNS) for p in players}}

    positions = {}
    for side in (lambda s: s < 128, lambda s: s >= 128):
        positions.update(team_positions([p for p in players if side(p["player_slot"])]))

    expected_players = {}
    for p in players:
        role = whole(p.get("lane_role"), 1, 4)
        fb = p.get("firstblood_claimed")
        pos = positions.get(p["player_slot"])
        expected_players[p["player_slot"]] = {
            "position": pos[0] if pos else None,
            "position_confidence": pos[1] if pos else None,
            "lane": whole(p.get("lane"), 1, 5),
            "lane_role": LANE_ROLE_NAMES.get(role),
            "is_roaming": p.get("is_roaming") if isinstance(p.get("is_roaming"), bool) else None,
            "last_hits_10": minute_ten(p.get("lh_t")),
            "denies_10": minute_ten(p.get("dn_t")),
            "gold_10": minute_ten(p.get("gold_t")),
            "xp_10": minute_ten(p.get("xp_t")),
            "lane_efficiency_pct": whole(p.get("lane_efficiency_pct")),
            "observers_placed": whole(p.get("obs_placed")),
            "sentries_placed": whole(p.get("sen_placed")),
            "observers_killed": whole(p.get("observer_kills")),
            "sentries_killed": whole(p.get("sentry_kills")),
            "camps_stacked": whole(p.get("camps_stacked")),
            "stun_seconds": fixed(p.get("stuns"), 2, Decimal(0), Decimal("999999.99")),
            "teamfight_participation": fixed(p.get("teamfight_participation"), 4, Decimal(0), Decimal(1)),
            "tower_kills": whole(p.get("tower_kills")),
            "roshan_kills": whole(p.get("roshan_kills")),
            "firstblood_claimed": (fb == 1) if whole(fb, 0, 1) is not None else (fb if isinstance(fb, bool) else None),
        }

    draft, seen_orders = [], set()
    for entry in payload.get("picks_bans") or []:
        order, hero, team = whole(entry.get("order"), 0, 32767), whole(entry.get("hero_id"), 1), whole(entry.get("team"), 0, 1)
        if None in (order, hero, team) or not isinstance(entry.get("is_pick"), bool) or order in seen_orders:
            continue
        seen_orders.add(order)
        draft.append((order, entry["is_pick"], "RADIANT" if team == 0 else "DIRE", hero))

    objectives = Counter()
    for entry in payload.get("objectives") or []:
        if not isinstance(entry.get("time"), int) or isinstance(entry.get("time"), bool):
            continue
        slot = whole(entry.get("player_slot"), 0, 255)
        slot_side = None if slot is None else ("RADIANT" if slot < 128 else "DIRE")
        team = whole(entry.get("team"), 2, 3)
        team_side = None if team is None else ("RADIANT" if team == 2 else "DIRE")
        kind, key = entry.get("type"), str(entry.get("key") or "")
        if kind == "building_kill":
            what = "tower" if "tower" in key else "barracks" if "rax" in key else "ancient" if "fort" in key else None
            owner = "RADIANT" if "goodguys" in key else "DIRE" if "badguys" in key else None
            if what and owner:
                objectives[(what, entry["time"], "DIRE" if owner == "RADIANT" else "RADIANT")] += 1
        elif kind == "CHAT_MESSAGE_ROSHAN_KILL":
            objectives[("roshan", entry["time"], team_side)] += 1
        elif kind == "CHAT_MESSAGE_MINIBOSS_KILL":
            objectives[("tormentor", entry["time"], team_side)] += 1
        elif kind == "CHAT_MESSAGE_AEGIS":
            objectives[("aegis", entry["time"], slot_side)] += 1
        elif kind == "CHAT_MESSAGE_FIRSTBLOOD":
            objectives[("first_blood", entry["time"], slot_side)] += 1

    return {"parse_version": version, "first_blood": whole(payload.get("first_blood_time")),
            "draft": sorted(draft), "objectives": objectives, "players": expected_players}


def sql_list(values) -> str:
    return ",".join(f"'{int(v)}'" for v in values)


def load_database(conn, match_ids: list[int]) -> dict:
    ids = sql_list(match_ids)
    games = {row["dota_match_id"]: {"parse_version": row["opendota_parse_version"],
                                    "first_blood": row["first_blood_seconds"],
                                    "normalizer": row["analytics_normalizer_version"],
                                    "draft": [], "objectives": Counter(), "players": {}}
             for row in conn.query(f"""
                 select dota_match_id, opendota_parse_version, first_blood_seconds, analytics_normalizer_version
                 from public.match_games where dota_match_id in ({ids})""")}
    for row in conn.query(f"""
            select mg.dota_match_id, mp.player_slot, {", ".join("mp." + c for c in PLAYER_COLUMNS)}
            from public.match_players mp join public.match_games mg on mg.id = mp.match_game_id
            where mg.dota_match_id in ({ids})"""):
        games[row["dota_match_id"]]["players"][row["player_slot"]] = {c: row[c] for c in PLAYER_COLUMNS}
    for row in conn.query(f"""
            select mg.dota_match_id, d.draft_order, d.is_pick, d.team_side, d.dota_hero_id
            from public.match_game_draft d join public.match_games mg on mg.id = d.match_game_id
            where mg.dota_match_id in ({ids})"""):
        games[row["dota_match_id"]]["draft"].append(
            (row["draft_order"], row["is_pick"], row["team_side"], row["dota_hero_id"]))
    for row in conn.query(f"""
            select mg.dota_match_id, o.objective, o.time_seconds, o.team_side
            from public.match_game_objectives o join public.match_games mg on mg.id = o.match_game_id
            where mg.dota_match_id in ({ids})"""):
        games[row["dota_match_id"]]["objectives"][(row["objective"], row["time_seconds"], row["team_side"])] += 1
    for game in games.values():
        game["draft"].sort()
    return games


def compare(match_id: int, expected: dict, actual: dict | None, mismatches: list, counts: Counter) -> None:
    def check(what, want, got):
        counts["values"] += 1
        if want != got:
            mismatches.append({"match_id": match_id, "value": what, "expected": str(want), "actual": str(got)})

    if actual is None:
        check("game", "imported", None)
        return
    check("analytics_normalizer_version", 2, actual["normalizer"])
    check("opendota_parse_version", expected["parse_version"], actual["parse_version"])
    check("first_blood_seconds", expected["first_blood"], actual["first_blood"])
    check("draft", expected["draft"], actual["draft"])
    check("objectives", sorted(expected["objectives"].items()), sorted(actual["objectives"].items()))
    for slot, want in expected["players"].items():
        got = actual["players"].get(slot)
        if got is None:
            check(f"player {slot}", "present", None)
            continue
        for column in PLAYER_COLUMNS:
            check(f"player {slot} {column}", want[column], got[column])
            if column == "position_confidence" and want[column]:
                counts[f"confidence {want[column]}"] += 1


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only these league ids")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--db-url", default=os.environ.get("SUPABASE_DB_URL") or pgwire.DEFAULT_URL)
    parser.add_argument("--allow-remote-database", action="store_true",
                        help="connect to a database that is not on this machine (no TLS; avoid)")
    parser.add_argument("--json", type=Path, help="also write the mismatches to this file")
    parser.add_argument("--show", type=int, default=30, help="mismatches to print (default 30)")
    args = parser.parse_args()

    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    match_ids = [game["match_id"] for event in manifest["events"]
                 if not args.league or event["league_id"] in args.league
                 for series in event["series"] for game in series["games"]]
    missing = [match_id for match_id in match_ids if not cache.has(match_id, index)]
    if missing:
        print(f"{len(missing)} game(s) are not in the cache; run fetch.py first", file=sys.stderr)
        return 2

    try:
        conn = pgwire.connect(args.db_url, os.environ.get("SUPABASE_DB_USER") or "postgres",
                              os.environ.get("SUPABASE_DB_PASSWORD") or "postgres",
                              allow_remote=args.allow_remote_database)
    except pgwire.RemoteDatabaseRefused as error:
        print(error, file=sys.stderr)
        return 2
    except (OSError, pgwire.PgError) as error:
        print(f"Could not connect to {args.db_url}: {error}", file=sys.stderr)
        return 2

    with conn:
        conn.query("begin transaction isolation level repeatable read read only")
        try:
            actual = load_database(conn, match_ids)
        finally:
            conn.query("rollback")

    mismatches, counts = [], Counter()
    for match_id in match_ids:
        compare(match_id, expected_game(cache.read(match_id, index)), actual.get(str(match_id)), mismatches, counts)

    for mismatch in mismatches[:args.show]:
        print(f"  {mismatch['match_id']} {mismatch['value']}: expected {mismatch['expected']}, "
              f"database {mismatch['actual']}")
    if args.json:
        args.json.write_text(json.dumps(mismatches, indent=2) + "\n", encoding="utf-8")
    confidences = ", ".join(f"{k.split()[1]} {v}" for k, v in sorted(counts.items()) if k.startswith("confidence"))
    print(f"{len(match_ids)} games; positions by confidence: {confidences}")
    print(f"{counts['values'] - len(mismatches)}/{counts['values']} values match; {len(mismatches)} mismatch(es)")
    return 1 if mismatches else 0


if __name__ == "__main__":
    sys.exit(main())
