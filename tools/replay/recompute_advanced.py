"""Independent check of the advanced metrics (#170, V39) and game-page data (V42) of a replayed season.

    python -I tools/replay/recompute_advanced.py --season 2026 [--league 19719] [--json report.json]

For every game of the manifest it reads the raw cached payload and computes, without the Java code:

- per game: OpenDota parse version, first-blood time, the draft (order, pick or ban, side, hero) and the objectives
  (type, time, side);
- per player: position and confidence (its own implementation of plan section 5), lane, lane role, roaming, last
  hits, denies, gold and XP at minute 10, lane efficiency, wards placed and killed, camps stacked, stun seconds,
  teamfight participation, tower and Roshan kills, first blood;
- V42, per game: patch, Radiant gold and XP advantage per minute, hero kills (time, killer slot, victim slot,
  the victim found through heroes.json in the cache) and teamfights (start, end, last death, deaths, per-side gold
  and XP swing);
- V42, per player: gold earned, XP, last hits and denies per minute, purchases (time and item key) and skill order.

It compares them with match_games, match_players, match_game_draft, match_game_objectives, match_player_timelines,
match_game_kills and match_game_teamfights. A value outside its valid range is expected to be null (missing, never
zero), a list with one invalid entry null as a whole. Exits 1 on any mismatch. Read-only; refuses a database that is
not on this machine unless --allow-remote-database is given.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
from collections import Counter
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import pgwire  # noqa: E402
from cache import RawCache  # noqa: E402

HERE = Path(__file__).resolve().parent
NORMALIZER_VERSION = 3
INT_MIN, INT_MAX = -2**31, 2**31 - 1
MIN_GAME_SECONDS, MAX_GAME_SECONDS = -600, 36000
ITEM_KEY = re.compile(r"[a-z0-9_]{1,80}")
HERO_UNIT = re.compile(r"npc_dota_hero_[a-z0-9_]{1,60}")
TIMELINE_COLUMNS = ["gold_t", "xp_t", "lh_t", "dn_t", "purchase_times", "purchase_item_keys", "ability_upgrade_ids"]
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


def series(values, low: int):
    """A per-minute series: every entry an integer of at least low, at most 600 entries; otherwise None."""
    if not isinstance(values, list) or len(values) > 600:
        return None
    numbers = [whole(value, low, INT_MAX) for value in values]
    return None if any(number is None for number in numbers) else numbers


def game_time(value):
    return whole(value, MIN_GAME_SECONDS, MAX_GAME_SECONDS)


def expected_timeline(p: dict) -> dict:
    times = keys = None
    log = p.get("purchase_log")
    if isinstance(log, list) and len(log) <= 1000:
        entries = [(game_time(e.get("time")) if isinstance(e, dict) else None,
                    e.get("key") if isinstance(e, dict) else None) for e in log]
        if all(t is not None and isinstance(k, str) and ITEM_KEY.fullmatch(k) for t, k in entries):
            entries.sort(key=lambda entry: entry[0])  # stable, like the Java sort
            times, keys = [t for t, _ in entries], [k for _, k in entries]
    upgrades = p.get("ability_upgrades_arr")
    ability_ids = None
    if isinstance(upgrades, list) and len(upgrades) <= 50:
        ability_ids = [whole(u, 1) for u in upgrades]
        if any(a is None for a in ability_ids):
            ability_ids = None
    return {"gold_t": series(p.get("gold_t"), 0), "xp_t": series(p.get("xp_t"), 0),
            "lh_t": series(p.get("lh_t"), 0), "dn_t": series(p.get("dn_t"), 0),
            "purchase_times": times, "purchase_item_keys": keys, "ability_upgrade_ids": ability_ids}


def player_kills(player: dict):
    slot, log = player.get("player_slot"), player.get("kills_log")
    if whole(slot, 0, 255) is None or not isinstance(log, list):
        return
    for index, entry in enumerate(log):
        if not isinstance(entry, dict):
            continue
        time, victim = game_time(entry.get("time")), entry.get("key")
        if time is not None and isinstance(victim, str) and HERO_UNIT.fullmatch(victim):
            yield time, slot, index, victim


def expected_kills(players: list[dict], hero_ids_by_name: dict[str, int]) -> list[tuple]:
    """(time, killer slot, victim slot) in seq order; the victim is the game's player on the killed hero."""
    found = sorted((kill for player in players for kill in player_kills(player)), key=lambda kill: kill[:3])
    kills = []
    for time, killer, _, victim in found[:32768]:
        hero_id = hero_ids_by_name.get(victim)
        slots = [q["player_slot"] for q in players if hero_id is not None and whole(q.get("hero_id"), 1) == hero_id
                 and whole(q.get("player_slot"), 0, 255) is not None]
        kills.append((time, killer, min(slots) if slots else None))
    return kills


def fight_totals(players, field, radiant_by_index):
    if not isinstance(players, list) or not players or len(players) != len(radiant_by_index):
        return None, None
    sums = {True: 0, False: 0}
    for player, radiant in zip(players, radiant_by_index):
        value = whole(player.get(field), INT_MIN, INT_MAX) if isinstance(player, dict) else None
        if value is None or radiant is None:
            return None, None
        sums[radiant] += value
    if any(not INT_MIN <= total <= INT_MAX for total in sums.values()):
        return None, None
    return sums[True], sums[False]


def expected_teamfights(payload: dict) -> list[tuple]:
    """(start, end, last death, deaths, Radiant gold, Dire gold, Radiant XP, Dire XP) in payload order."""
    fights = payload.get("teamfights")
    if not isinstance(fights, list):
        return []
    radiant_by_index = []
    for p in payload.get("players") or []:
        slot = whole(p.get("player_slot"), 0, 255) if isinstance(p, dict) else None
        radiant_by_index.append(None if slot is None else slot < 128)

    result = []
    for fight in fights:
        if not isinstance(fight, dict):
            continue
        start, end, deaths = game_time(fight.get("start")), game_time(fight.get("end")), whole(fight.get("deaths"))
        if start is None or end is None or deaths is None or end < start or len(result) > 32767:
            continue
        gold = fight_totals(fight.get("players"), "gold_delta", radiant_by_index)
        xp = fight_totals(fight.get("players"), "xp_delta", radiant_by_index)
        result.append((start, end, game_time(fight.get("last_death")), deaths, *gold, *xp))
    return result


def farm_key(p):
    net = p.get("net_worth") if isinstance(p.get("net_worth"), int) else -1
    hits = p.get("last_hits") if isinstance(p.get("last_hits"), int) else -1
    return (-net, -hits, p["player_slot"])


def tied(group):
    return len(group) > 1 and farm_key(group[0])[0] == farm_key(group[1])[0]


def lane_positions(roam, lanes):
    wanted: dict[int, int] = {}
    for p in lanes[2]:
        wanted[p["player_slot"]] = 2
    for role, (core, rest) in ((1, (1, 5)), (3, (3, 4))):
        for rank, p in enumerate(lanes[role]):
            wanted[p["player_slot"]] = core if rank == 0 else rest
    for p in roam:
        wanted[p["player_slot"]] = 5 if 4 in wanted.values() else 4
    return wanted


def fallback_positions(players, wanted):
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


def team_positions(players: list[dict]) -> dict[int, tuple[int, str]]:
    """Plan section 5, written from the rules' text: lanes first, then roamers, then a farm-order fallback."""
    if len(players) != 5 or any(whole(p.get("lane_role"), 1, 4) is None for p in players):
        return {}

    roam = sorted((p for p in players if p.get("is_roaming") is True or p["lane_role"] == 4), key=farm_key)
    lanes = {role: sorted((p for p in players if p not in roam and p["lane_role"] == role), key=farm_key)
             for role in (1, 2, 3)}
    wanted = lane_positions(roam, lanes)
    ties = tied(lanes[1]) or tied(lanes[3]) or tied(roam)

    if sorted(wanted.values()) == [1, 2, 3, 4, 5]:
        textbook = [len(lanes[1]), len(lanes[2]), len(lanes[3]), len(roam)] == [2, 1, 2, 0]
        confidence = "high" if textbook and not ties else "medium"
        return {slot: (pos, confidence) for slot, pos in wanted.items()}
    return fallback_positions(players, wanted)


def building_kill(key: str):
    """Match the destroyed building and award the objective to the opposing side."""
    if "tower" in key:
        building = "tower"
    elif "rax" in key:
        building = "barracks"
    elif "fort" in key:
        building = "ancient"
    else:
        return None
    if "goodguys" in key:
        return building, "DIRE"
    if "badguys" in key:
        return building, "RADIANT"
    return None


TEAM_OBJECTIVES = {"CHAT_MESSAGE_ROSHAN_KILL": "roshan", "CHAT_MESSAGE_MINIBOSS_KILL": "tormentor"}
SLOT_OBJECTIVES = {"CHAT_MESSAGE_AEGIS": "aegis", "CHAT_MESSAGE_FIRSTBLOOD": "first_blood"}


def valid_event(entry) -> bool:
    return isinstance(entry, dict) and type(entry.get("time")) is int and isinstance(entry.get("type"), str)


def slot_side(slot):
    return "RADIANT" if slot < 128 else "DIRE"


def objective_rows(entries):
    """Parsed objectives in payload order, before the stored sequence limit."""
    if not isinstance(entries, list):
        return
    for entry in entries:
        if not valid_event(entry):
            continue
        time, kind = entry["time"], entry["type"]
        slot = whole(entry.get("player_slot"), 0, 255)
        if kind == "building_kill":
            key = str(entry.get("key") or "")
            building = building_kill(key)
            if building:
                yield time, *building, slot, key[:80]
        elif kind in TEAM_OBJECTIVES:
            side = {2: "RADIANT", 3: "DIRE"}.get(whole(entry.get("team"), 2, 3))
            yield time, TEAM_OBJECTIVES[kind], side, slot, None
        elif kind in SLOT_OBJECTIVES:
            side = None if slot is None else slot_side(slot)
            yield time, SLOT_OBJECTIVES[kind], side, slot, None


def expected_player(p, pos):
    role = whole(p.get("lane_role"), 1, 4)
    fb = p.get("firstblood_claimed")
    first_blood = fb if isinstance(fb, bool) else whole(fb, 0, 1)
    return {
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
        "firstblood_claimed": bool(first_blood) if first_blood is not None else None,
    }


def draft_entries(payload: dict):
    draft, seen_orders = [], set()
    for entry in payload.get("picks_bans") or []:
        order, hero, team = whole(entry.get("order"), 0, 32767), whole(entry.get("hero_id"), 1), whole(entry.get("team"), 0, 1)
        if None in (order, hero, team) or not isinstance(entry.get("is_pick"), bool) or order in seen_orders:
            continue
        seen_orders.add(order)
        draft.append((order, entry["is_pick"], "RADIANT" if team == 0 else "DIRE", hero))
    return draft


def expected_game(payload: dict, hero_ids_by_name: dict[str, int] | None = None) -> dict:
    version = whole(payload.get("version"), 1)
    players = [p for p in payload.get("players", []) if isinstance(p.get("player_slot"), int)]
    patch = whole(payload.get("patch"), 0, 10000)  # from the start time, so also for unparsed games
    if version is None:
        return {"parse_version": None, "first_blood": None, "patch": patch, "draft": [], "objectives": Counter(),
                "players": {p["player_slot"]: dict.fromkeys(PLAYER_COLUMNS) for p in players},
                "gold_adv": None, "xp_adv": None, "timelines": {}, "kills": [], "teamfights": []}

    positions = {}
    for side in (lambda s: s < 128, lambda s: s >= 128):
        positions.update(team_positions([p for p in players if side(p["player_slot"])]))

    expected_players = {p["player_slot"]: expected_player(p, positions.get(p["player_slot"])) for p in players}

    draft = draft_entries(payload)

    objectives = Counter((kind, time, side) for time, kind, side, _, _ in objective_rows(payload.get("objectives")))

    return {"parse_version": version, "first_blood": whole(payload.get("first_blood_time")), "patch": patch,
            "draft": sorted(draft), "objectives": objectives, "players": expected_players,
            "gold_adv": series(payload.get("radiant_gold_adv"), INT_MIN),
            "xp_adv": series(payload.get("radiant_xp_adv"), INT_MIN),
            "timelines": {p["player_slot"]: expected_timeline(p) for p in players},
            "kills": expected_kills(payload.get("players") or [], hero_ids_by_name or {}),
            "teamfights": expected_teamfights(payload)}


def sql_list(values) -> str:
    return ",".join(f"'{int(v)}'" for v in values)


def from_json(text):
    """Arrays are read as to_jsonb(...)::text, since the wire client returns unknown types as text."""
    return None if text is None else json.loads(text)


def load_database(conn, match_ids: list[int]) -> dict:
    ids = sql_list(match_ids)
    games = {row["dota_match_id"]: {"parse_version": row["opendota_parse_version"],
                                    "first_blood": row["first_blood_seconds"],
                                    "normalizer": row["analytics_normalizer_version"],
                                    "patch": row["patch_id"],
                                    "gold_adv": from_json(row["gold_adv"]), "xp_adv": from_json(row["xp_adv"]),
                                    "draft": [], "objectives": Counter(), "players": {},
                                    "timelines": {}, "kills": [], "teamfights": []}
             for row in conn.query(f"""
                 select dota_match_id, opendota_parse_version, first_blood_seconds, analytics_normalizer_version,
                        patch_id, to_jsonb(radiant_gold_adv)::text as gold_adv,
                        to_jsonb(radiant_xp_adv)::text as xp_adv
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
    for row in conn.query(f"""
            select mg.dota_match_id, t.player_slot,
                   {", ".join(f"to_jsonb(t.{c})::text as {c}" for c in TIMELINE_COLUMNS)}
            from public.match_player_timelines t join public.match_games mg on mg.id = t.match_game_id
            where mg.dota_match_id in ({ids})"""):
        games[row["dota_match_id"]]["timelines"][row["player_slot"]] = {c: from_json(row[c]) for c in TIMELINE_COLUMNS}
    for row in conn.query(f"""
            select mg.dota_match_id, k.time_seconds, k.killer_slot, k.victim_slot
            from public.match_game_kills k join public.match_games mg on mg.id = k.match_game_id
            where mg.dota_match_id in ({ids})
            order by mg.dota_match_id, k.seq"""):
        games[row["dota_match_id"]]["kills"].append((row["time_seconds"], row["killer_slot"], row["victim_slot"]))
    for row in conn.query(f"""
            select mg.dota_match_id, f.start_seconds, f.end_seconds, f.last_death_seconds, f.deaths,
                   f.radiant_gold_delta, f.dire_gold_delta, f.radiant_xp_delta, f.dire_xp_delta
            from public.match_game_teamfights f join public.match_games mg on mg.id = f.match_game_id
            where mg.dota_match_id in ({ids})
            order by mg.dota_match_id, f.seq"""):
        games[row["dota_match_id"]]["teamfights"].append((
            row["start_seconds"], row["end_seconds"], row["last_death_seconds"], row["deaths"],
            row["radiant_gold_delta"], row["dire_gold_delta"], row["radiant_xp_delta"], row["dire_xp_delta"]))
    for game in games.values():
        game["draft"].sort()
    return games


def compare_timelines(expected, actual, check):
    extra = sorted(set(actual) - set(expected))
    if extra:
        check("timeline rows", sorted(expected), sorted(actual))
    for slot, want in expected.items():
        got = actual.get(slot)
        if got is None:
            check(f"timeline {slot}", "present", None)
            continue
        for column in TIMELINE_COLUMNS:
            check(f"timeline {slot} {column}", want[column], got[column])


def compare(match_id: int, expected: dict, actual: dict | None, mismatches: list, counts: Counter) -> None:
    def check(what, want, got):
        counts["values"] += 1
        if want != got:
            mismatches.append({"match_id": match_id, "value": what, "expected": str(want), "actual": str(got)})

    if actual is None:
        check("game", "imported", None)
        return
    check("analytics_normalizer_version", NORMALIZER_VERSION, actual["normalizer"])
    check("opendota_parse_version", expected["parse_version"], actual["parse_version"])
    check("first_blood_seconds", expected["first_blood"], actual["first_blood"])
    check("draft", expected["draft"], actual["draft"])
    check("objectives", sorted(expected["objectives"].items()), sorted(actual["objectives"].items()))
    check("patch_id", expected["patch"], actual["patch"])
    check("radiant_gold_adv", expected["gold_adv"], actual["gold_adv"])
    check("radiant_xp_adv", expected["xp_adv"], actual["xp_adv"])
    check("kills", expected["kills"], actual["kills"])
    check("teamfights", expected["teamfights"], actual["teamfights"])
    counts["kills"] += len(expected["kills"])
    counts["kills without victim"] += sum(1 for kill in expected["kills"] if kill[2] is None)
    counts["teamfights"] += len(expected["teamfights"])
    compare_timelines(expected["timelines"], actual["timelines"], check)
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

    heroes_file = cache.root / "heroes.json"
    if not heroes_file.exists():
        print("heroes.json is not in the cache; run fetch.py first", file=sys.stderr)
        return 2
    hero_ids_by_name = {hero["name"]: hero["id"] for hero in json.loads(heroes_file.read_bytes())}

    mismatches, counts = [], Counter()
    for match_id in match_ids:
        compare(match_id, expected_game(cache.read(match_id, index), hero_ids_by_name), actual.get(str(match_id)),
                mismatches, counts)

    for mismatch in mismatches[:args.show]:
        print(f"  {mismatch['match_id']} {mismatch['value']}: expected {mismatch['expected']}, "
              f"database {mismatch['actual']}")
    if args.json:
        args.json.write_text(json.dumps(mismatches, indent=2) + "\n", encoding="utf-8")
    confidences = ", ".join(f"{k.split()[1]} {v}" for k, v in sorted(counts.items()) if k.startswith("confidence"))
    print(f"{len(match_ids)} games; positions by confidence: {confidences}")
    print(f"{counts['kills']} hero kills ({counts['kills without victim']} without a victim slot), "
          f"{counts['teamfights']} teamfights")
    print(f"{counts['values'] - len(mismatches)}/{counts['values']} values match; {len(mismatches)} mismatch(es)")
    return 1 if mismatches else 0


if __name__ == "__main__":
    sys.exit(main())
