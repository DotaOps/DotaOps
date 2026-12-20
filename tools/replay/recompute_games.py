"""Independent recompute of the public games endpoints (public analytics plan, phase 3), compared with the API.

    python -I tools/replay/recompute_games.py --season 2026 [--api http://127.0.0.1:8080] [--league 19719]
                                              [--model wp-2026-1.json] [--json report.json] [--show 30]
                                              [--unscoped] [--allow-remote-api]

From the manifest, the raw cache (payloads read through RawCache.read, which verifies checksums), heroes.json, the
cached constants (items, item_ids, abilities, ability_ids, patch) and the win probability model file only, never the
database or the Java code, it computes every value of docs/reference/public-analytics-api.md sections 10 to 14 and 20 that the
payload and the manifest determine:

- GET /api/public/games/{dotaMatchId} for every game of the season: game number, start, duration, patch (id and the
  name from the patch constants), parsed, state, tournament, series (with the strip of the series' games), teams and
  kill scores per side, winnerSide, firstBloodSeconds, the draft, the objectives (time, objective, side, player slot,
  building), and per player: slot, side, hero, player, teamId, won, position and confidence, lane, lane role,
  roaming, the scoreboard values, the final items per slot (backpack and neutral included, null for an empty slot),
  every vision value, the laning values (gold5, gold10, xp10, lastHits10, denies10, laneEfficiencyPct, kills10,
  deaths10, the hero averages and the differences from them), purchases and skill order with their catalog
  references; the timeline (gold and XP advantage, kills, teamfights, the win probability line) and the lane cards
  with their verdicts and `unlaned`. Every object must have exactly the contract's fields, so nothing of section 13
  leaks.
- GET /api/public/games inside each tournament of the season: exactly the tournament's games in the contract's order
  (startedAt descending, then the Dota match id as a number, descending), every field of every row, the page
  metadata (size=200, the default size 25, and page=1 with size=20); and inside the tournament the patchId, teamId,
  heroId, profileId, seriesId and from/to filters on a few values each. An unknown tournament id gives an empty page.
- Errors and headers: 404 RESOURCE_NOT_FOUND for /api/public/games/1 and for a 20-digit id that does not exist, 400
  for a non-digit and a 21-digit id and for `from` after `to`, and Cache-Control `public, max-age=60` on the list and
  on a game page.

Scopes. The local database also holds about 170 public test games outside the season, all unparsed. The script
reads the unfiltered list once: when it has exactly the season's games (or with --unscoped, for a database that
holds only the season) it also checks the unfiltered list and the season-wide team, hero, patch and player filters.
Otherwise those are skipped with one line. The hero averages of the laning table (heroAvgGold10, heroAvgLastHits10
and the two differences) are over every counted row of the public dataset; unparsed games have no gold_10 or
last_hits_10, so the extra games do not change them. They are checked unless the unfiltered list shows a parsed
public game outside the season (then they are counted as not checkable, unless --unscoped).

Dataset and values. The season's games are those of recompute_stats.load_season (contract section 1 on a replayed
season: a boolean radiant_win, at least one player row, sides from the payload's team ids). Per-player values follow
the importer as recompute_stats and recompute_advanced read it: kills, deaths, assists, last hits and denies are 0
when missing or negative, the other scoreboard values are kept or null; the V39 and V42 values come from
recompute_advanced.expected_game (positions, lane, minute-10 values, vision, kills with victims through heroes.json,
teamfights, the validated per-minute series, purchases and skill order). The catalogs are built from the constants
with the sync's rules (item_ids and ability_ids decide the rows; names, costs and images by key; image paths on
Valve's CDN without the query string; a key that repeats keeps its first id). The patch name comes from the patch
constants (id >= 0, a name of at most 20 characters, ids and names unique).

Win probability (section 20). The model file (--model, default
backend/src/main/resources/analytics/win-probability/wp-2026-1.json) gives modelVersion, bias and the features as
name and weight, in order; a feature name the script does not know stops the run (exit 2). For each FULL page, at
each minute m from 0 to n - 1 (n the shorter length of the stored gold and XP lead arrays), every listed feature is
computed from the lead arrays and the page's objectives with timeSeconds <= 60 m; z = bias + weight * feature in the
file's order, p = 1 / (1 + exp(-z)), and the value is 100 p rounded to two decimals half away from zero. The line is
null when either lead array is empty, and a PARTIAL page (timeline null) has none. It is compared in its own area,
"win probability": the model version must be the file's, the list must have exactly n values, and a value matches
when it is within 0.01 of the expected one (exp may differ in its last bit between Java and Python); exact matches
are counted and printed too. The generic comparison leaves the field out, also of the timeline's field set, so an API
without the key gives one clear mismatch per page in that area only.

Rules where the contract leaves room, and how this script reads them:

1. state is FULL for every parsed game: the season is reprocessed at normalizer version 3 (recompute_advanced.py
   checks match_games.analytics_normalizer_version in the database); PARTIAL for an unparsed one.
2. Objectives are in game-time order, stable for events in the same second (seq); playerSlot is the entry's
   player_slot when it is 0 to 255 (OpenDota gives none for Roshan kills); building is the key of a tower, barracks
   or ancient, at most 80 characters.
3. Lane slots and `unlaned` are ascending by slot; the list's players per side by slot.
4. gold10VsHeroAvg and lastHits10VsHeroAvg are the row's value minus the rounded hero mean (value - round(mean, 2)),
   as the contract states.
5. An unparsed game has the hero averages too (they describe the hero); its differences are null because gold_10
   and last_hits_10 are null.
6. A game whose patch is null has `patch: null`.
7. Ids. Tournament, series, team and profile ids are the replay's deterministic ids (ReplayNaming, as in
   recompute.py and recompute_stats.py); a team or profile that existed before the replay keeps its own id and shows
   up as a mismatch. A hero's uuid is random: it must be the one /api/public/stats/filters lists for the hero (or the
   first one seen) in every response. Names that depend on load order accept either candidate.
8. A game left out of the dataset (no winner, no player rows) has dotaMatchId null in its series strip; a game left
   out because its sides need the roster fallback is not checked.
9. Win probability. The latest Aegis of the window is the last one in seq order (same-second events keep the
   payload's order); when its side is null the feature is 0. z starts from the bias and adds each weight * feature in
   the file's order. 100 p is rounded from its shortest decimal form (Python's repr, Java's BigDecimal.valueOf), not
   from the double's exact binary value; the two differ only when that form ends in a 5 at the third decimal.

Counting. Every leaf value is one compared value; a reference object (hero, item, ability, team, player, patch,
tournament) counts as one value with all its fields compared; each object's field set counts once (once per list for
the objects of a list). In the win probability area, every minute value, the model version, the list length and the
field set count once each. Values listed under "not checked" are those of rules 5 and 8 and the hero averages when
they are skipped. A hero uuid that /filters does not list (a hero that was only banned) is checked only for
consistency.

Every rate and average is computed with Decimal and rounded to two decimals half away from zero. A 429 waits for the
next minute and tries again (as recompute.Api). An API that is not on this machine is refused unless
--allow-remote-api is given. Writes reports/recompute-games-<season>.json (or --json) with the counts per area and
the mismatches.

Exit code: 0 when every value matches, 1 on any mismatch, 2 when the check cannot run (cache, manifest, model file or
API).
"""

from __future__ import annotations

import argparse
import json
import math
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import recompute_advanced as ra  # noqa: E402
import recompute_stats as rs  # noqa: E402
from cache import CONSTANTS, RawCache  # noqa: E402
from recompute import Api, ApiError, replay_id  # noqa: E402

HERE = Path(__file__).resolve().parent
INT_MAX = 2**31 - 1
LIST_FILTERS = "list filters"
GAMES_PATH = "/api/public/games"
GAMES_IN_ORDER = "games in order"
PUBLIC_CACHE = "public, max-age=60"
PAGE_SIZE = 200
DEFAULT_LIST_SIZE = 25
MAX_PAGES = 50
LANING_MINUTE_SECONDS = 600
LANES = ((3, "TOP"), (2, "MID"), (1, "BOT"))
VERDICT_GOLD_PER_PLAYER = 500
IMAGE_BASE_URL = "https://cdn.cloudflare.steamstatic.com"
IMAGE_PATH = re.compile(r"/apps/dota2/images/[A-Za-z0-9_/]{1,200}\.png")
ITEM_KEY = re.compile(r"[a-z0-9_]{1,80}")
ABILITY_KEY = re.compile(r"[a-z0-9_]{1,120}")
TALENT_PREFIX = "special_bonus_"
EARLIEST = datetime.min.replace(tzinfo=timezone.utc)
MAX_REPORTED_MISMATCHES = 10000
MODEL_DIR = HERE.parent.parent / "backend" / "src" / "main" / "resources" / "analytics" / "win-probability"
DEFAULT_MODEL = MODEL_DIR / "wp-2026-1.json"
WIN_FEATURES = ("gold_lead", "xp_lead", "minute", "gold_lead_x_minute", "xp_lead_x_minute", "tower_lead",
                "barracks_lead", "aegis")
WIN_TOLERANCE = Decimal("0.01")
AEGIS_SECONDS = 300
WIN_AREA = "win probability"
HTTP_STATUS = "HTTP status"
NO_MODEL = "win probability: no model file given"

SCOREBOARD = (("level", "level"), ("kills", "kills"), ("deaths", "deaths"), ("assists", "assists"),
              ("lastHits", "last_hits"), ("denies", "denies"), ("gpm", "gold_per_min"), ("xpm", "xp_per_min"),
              ("netWorth", "net_worth"), ("heroDamage", "hero_damage"), ("towerDamage", "tower_damage"),
              ("healing", "hero_healing"))
VISION = (("observersPlaced", "observers_placed"), ("sentriesPlaced", "sentries_placed"),
          ("observersKilled", "observers_killed"), ("sentriesKilled", "sentries_killed"),
          ("campsStacked", "camps_stacked"), ("stunSeconds", "stun_seconds"),
          ("teamfightParticipation", "teamfight_participation"), ("towerKills", "tower_kills"),
          ("roshanKills", "roshan_kills"), ("firstbloodClaimed", "firstblood_claimed"))
AREAS = ("header", "series", "draft", "objectives", "scoreboard", "items", "vision", "player laning", "builds",
         "timeline", "lane cards", WIN_AREA, "list", LIST_FILTERS, "errors")
PAGE_AREAS = AREAS[:AREAS.index("list")]
PLAYER_AREAS = {"items": "items", "vision": "vision", "laning": "player laning", "build": "builds"}
GAME_AREAS = {"series": "series", "draft": "draft", "objectives": "objectives", "players": "scoreboard",
              "timeline": "timeline", "laning": "lane cards"}


# Markers ----------------------------------------------------------------------------------------------------------

class Skip:
    """An expected value that the cache and the manifest do not determine; counted, never compared."""

    def __init__(self, reason: str):
        self.reason = reason

    def __repr__(self):
        return f"Skip({self.reason!r})"

    def __eq__(self, other):
        return isinstance(other, Skip) and other.reason == self.reason

    def __hash__(self):
        return hash(self.reason)


class HeroId:
    """A hero's uuid: random in the catalog, so it must be the same for the hero in every response."""

    def __init__(self, dota_hero_id: int):
        self.dota_hero_id = dota_hero_id

    def __repr__(self):
        return f"HeroId({self.dota_hero_id})"

    def __eq__(self, other):
        return isinstance(other, HeroId) and other.dota_hero_id == self.dota_hero_id

    def __hash__(self):
        return hash(self.dota_hero_id)


class Ref(dict):
    """A reference object (hero, item, ability, team, player, patch, tournament): its fields are compared, but it
    counts as one value, so a repeated catalog entry does not inflate the counts."""


class WinLine:
    """The expected timeline.winProbability ({"modelVersion", "radiant"} or None). Checker compares it in its own
    area with the contract's tolerance and leaves it out of the generic comparison and of the timeline's field set."""

    def __init__(self, line: dict | None):
        self.line = line

    def __repr__(self):
        return f"WinLine({self.line!r})"

    def __eq__(self, other):
        return isinstance(other, WinLine) and other.line == self.line


NO_KEY = object()  # the API's object does not have the key at all


def is_uuid(value) -> bool:
    try:
        return isinstance(value, str) and str(uuid.UUID(value)) == value.lower()
    except ValueError:
        return False


# Catalogs (CatalogSyncService's rules, read from the constants) ---------------------------------------------------

def positive_id(text) -> int | None:
    if not isinstance(text, str) or not re.fullmatch(r"[+-]?\d+", text, re.ASCII):
        return None
    number = int(text)
    return number if 0 < number <= INT_MAX else None


def catalog_text(value, limit: int) -> str | None:
    if not isinstance(value, str):
        return None
    text = value.strip()
    return text if text and len(text) <= limit else None


def image_url(value) -> str | None:
    if not isinstance(value, str):
        return None
    path = value.split("?", 1)[0]
    return IMAGE_BASE_URL + path if IMAGE_PATH.fullmatch(path) else None


def item_catalog(items, item_ids) -> tuple[dict, dict]:
    """ItemRef by dota item id and by key."""
    by_id, by_key = {}, {}
    for id_text, key in (item_ids or {}).items():
        item_id = positive_id(id_text)
        if item_id is None or not isinstance(key, str) or not ITEM_KEY.fullmatch(key) or key in by_key:
            continue
        item = (items or {}).get(key)
        item = item if isinstance(item, dict) else {}
        cost = item.get("cost")
        ref = Ref(id=item_id, key=key, name=catalog_text(item.get("dname"), 120),
                  cost=cost if rs.is_int(cost) and 0 <= cost <= INT_MAX else None,
                  imageUrl=image_url(item.get("img")))
        by_id[item_id] = by_key[key] = ref
    return by_id, by_key


def ability_catalog(abilities, ability_ids) -> dict:
    """AbilityRef by dota ability id."""
    by_id, keys = {}, set()
    for id_text, key in (ability_ids or {}).items():
        ability_id = positive_id(id_text)
        if ability_id is None or not isinstance(key, str) or not ABILITY_KEY.fullmatch(key) or key in keys:
            continue
        keys.add(key)
        ability = (abilities or {}).get(key)
        ability = ability if isinstance(ability, dict) else {}
        by_id[ability_id] = Ref(id=ability_id, key=key, name=catalog_text(ability.get("dname"), 200),
                                isTalent=key.startswith(TALENT_PREFIX), imageUrl=image_url(ability.get("img")))
    return by_id


def patch_catalog(patches) -> dict:
    """Patch id -> name; ids and names unique, the first one wins."""
    names, seen = {}, set()
    for patch in patches or []:
        if not isinstance(patch, dict):
            continue
        patch_id, name = patch.get("id"), catalog_text(patch.get("name"), 20)
        if not rs.is_int(patch_id) or not 0 <= patch_id <= INT_MAX or name is None or patch_id in names \
                or name in seen:
            continue
        names[patch_id] = name
        seen.add(name)
    return names


def unknown_item(item_id=None, key=None) -> Ref:
    return Ref(id=item_id, key=key, name=None, cost=None, imageUrl=None)


def unknown_ability(ability_id) -> Ref:
    return Ref(id=ability_id, key=None, name=None, isTalent=None, imageUrl=None)


# Values -----------------------------------------------------------------------------------------------------------

def int_or_none(value) -> int | None:
    return value if rs.is_int(value) else None


def side_name(radiant: bool) -> str:
    return "RADIANT" if radiant else "DIRE"


def winner_side(stored_side, radiant_team, dire_team, winner_team) -> str | None:
    """match_games.winner_side; when null, the side whose team is winner_team_id; else null."""
    if stored_side is not None:
        return stored_side
    if winner_team is not None and winner_team == radiant_team:
        return "RADIANT"
    if winner_team is not None and winner_team == dire_team:
        return "DIRE"
    return None


def stored_winner_side(payload: dict) -> str | None:
    radiant_win = payload.get("radiant_win")
    return side_name(radiant_win) if isinstance(radiant_win, bool) else None


def list_order(games) -> list:
    """startedAt descending with nulls last, then the Dota match id as a number, descending."""
    return sorted(games, key=lambda game: (game.started_at is None,
                                           -game.started_at.timestamp() if game.started_at else 0,
                                           -int(game.match_id)))


def versus(value, values: list):
    """The row's value minus the rounded hero mean (rule 4)."""
    if value is None or not values:
        return None
    return Decimal(value) - rs.round2(Decimal(sum(values)) / Decimal(len(values)))


def side_sum(values: list):
    """A side's sum in a lane: null when the side has no player there or one of them has no value."""
    return sum(values) if values and all(value is not None for value in values) else None


def lane_verdict(radiant_players: int, dire_players: int, gold_diff) -> str | None:
    if not radiant_players or not dire_players or radiant_players != dire_players or gold_diff is None:
        return None
    if abs(gold_diff) < VERDICT_GOLD_PER_PLAYER * radiant_players:
        return "EVEN"
    return "RADIANT" if gold_diff > 0 else "DIRE"


def lane_cards(players: list[dict]) -> dict:
    """players: {"slot", "lane", "is_roaming", "gold_10", "xp_10"} per player row."""
    def laned(player):
        return player["lane"] in (1, 2, 3) and player["is_roaming"] is not True

    lanes = []
    for code, name in LANES:
        members = sorted((p for p in players if laned(p) and p["lane"] == code), key=lambda p: p["slot"])
        if not members:
            continue
        radiant = [p for p in members if p["slot"] < 128]
        dire = [p for p in members if p["slot"] >= 128]
        gold = side_sum([p["gold_10"] for p in radiant]), side_sum([p["gold_10"] for p in dire])
        xp = side_sum([p["xp_10"] for p in radiant]), side_sum([p["xp_10"] for p in dire])
        gold_diff = gold[0] - gold[1] if None not in gold else None
        lanes.append({"lane": name, "radiantSlots": [p["slot"] for p in radiant],
                      "direSlots": [p["slot"] for p in dire], "radiantGold10": gold[0], "direGold10": gold[1],
                      "goldDiff10": gold_diff, "radiantXp10": xp[0], "direXp10": xp[1],
                      "xpDiff10": xp[0] - xp[1] if None not in xp else None,
                      "verdict": lane_verdict(len(radiant), len(dire), gold_diff)})
    return {"lanes": lanes, "unlaned": sorted(p["slot"] for p in players if not laned(p))}


def expected_objectives(payload: dict) -> list[dict]:
    """match_game_objectives in seq order (rule 2); none for an unparsed game."""
    if ra.whole(payload.get("version"), 1) is None or not isinstance(payload.get("objectives"), list):
        return []
    found = list(ra.objective_rows(payload["objectives"]))
    found.sort(key=lambda objective: objective[0])  # stable: events of the same second keep the payload order
    return [{"timeSeconds": t, "objective": o, "side": s, "playerSlot": p, "building": b}
            for t, o, s, p, b in found[:32768]]


# Win probability (contract section 20) ----------------------------------------------------------------------------

@dataclass(frozen=True)
class WinModel:
    version: str
    bias: float
    features: tuple  # (name, weight) in the file's order


def model_number(value, where: str) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise ValueError(f"{where} must be a finite number, not {value!r}")
    return float(value)


def win_model(data) -> WinModel:
    """modelVersion, bias and features of a parsed model file. A feature name this script does not know is an error,
    never skipped (as in the backend)."""
    if not isinstance(data, dict):
        raise ValueError("the model file is not a JSON object")
    version = data.get("modelVersion")
    if not isinstance(version, str) or not version.strip():
        raise ValueError(f"modelVersion must be a non-empty string, not {version!r}")
    features = data.get("features")
    if not isinstance(features, list):
        raise ValueError("features must be a list of {name, weight}")
    pairs = []
    for index, entry in enumerate(features):
        name = entry.get("name") if isinstance(entry, dict) else None
        if not isinstance(name, str) or name not in WIN_FEATURES:
            raise ValueError(f"features[{index}]: unknown feature {name!r} (known: {', '.join(WIN_FEATURES)})")
        pairs.append((name, model_number(entry.get("weight"), f"features[{index}].weight")))
    return WinModel(version=version, bias=model_number(data.get("bias"), "bias"), features=tuple(pairs))


def shipped_model(choice: Path) -> Path | None:
    """The model file in the backend's model folder that --model names, or None: only shipped models are checked."""
    wanted = Path(choice).resolve()
    for candidate in sorted(MODEL_DIR.glob("*.json")):
        if candidate.resolve() == wanted:
            return candidate
    return None


def load_win_model(path: Path) -> WinModel:
    with Path(path).open(encoding="utf-8") as handle:
        return win_model(json.load(handle))


def objective_lead(objectives: list[dict], kind: str) -> int:
    """Objectives of this kind gained by Radiant minus those gained by Dire."""
    sides = [objective["side"] for objective in objectives if objective["objective"] == kind]
    return sides.count("RADIANT") - sides.count("DIRE")


def win_features(gold_adv: list, xp_adv: list, objectives: list[dict]) -> list[dict]:
    """Every feature of section 20 at each minute m from 0 to n - 1, n the shorter length of the two lead arrays,
    from the objectives (expected_objectives, in seq order) with timeSeconds <= 60 m. The latest Aegis of the window
    is the last one in that order (rule 9)."""
    rows = []
    for m in range(min(len(gold_adv), len(xp_adv))):
        second = 60 * m
        done = [objective for objective in objectives if objective["timeSeconds"] <= second]
        aegis = [objective["side"] for objective in done
                 if objective["objective"] == "aegis" and objective["timeSeconds"] > second - AEGIS_SECONDS]
        gold_lead, xp_lead, minute = gold_adv[m] / 10000, xp_adv[m] / 10000, m / 10
        rows.append({"gold_lead": gold_lead, "xp_lead": xp_lead, "minute": minute,
                     "gold_lead_x_minute": gold_lead * minute, "xp_lead_x_minute": xp_lead * minute,
                     "tower_lead": objective_lead(done, "tower"), "barracks_lead": objective_lead(done, "barracks"),
                     "aegis": {"RADIANT": 1, "DIRE": -1}.get(aegis[-1] if aegis else None, 0)})
    return rows


def round_percent(value: float) -> Decimal:
    """A percentage (100 p, a double) to two decimals half away from zero, read from its shortest decimal form as
    Java's BigDecimal.valueOf reads a double (rule 9); never Python's round, which rounds half to even."""
    return rs.round2(Decimal(repr(value)))


def radiant_chance(model: WinModel, features: dict) -> Decimal:
    z = model.bias
    for name, weight in model.features:  # the file's order, in double precision
        z += weight * features[name]
    try:
        p = 1 / (1 + math.exp(-z))
    except OverflowError:  # exp(-z) is infinite, and Java's 1 / (1 + Infinity) is 0
        p = 0.0
    return round_percent(100 * p)


def expected_win_line(model: WinModel, gold_adv: list, xp_adv: list, objectives: list[dict]) -> dict | None:
    """timeline.winProbability from the stored lead arrays and the page's objectives; null when either array is
    empty."""
    if not gold_adv or not xp_adv:
        return None
    return {"modelVersion": model.version,
            "radiant": [radiant_chance(model, row) for row in win_features(gold_adv, xp_adv, objectives)]}


# Season context ---------------------------------------------------------------------------------------------------

def text_or(value, default: str) -> str:
    return value if isinstance(value, str) else default


def slug_candidates(name: str, fallback: str) -> list[str]:
    """ReplayNaming.slugCandidates: the slug of the name, then with the fallback key appended."""
    slug = rs.slugify(name)
    if not slug:
        return [fallback]
    limit = 80 - len(fallback) - 1
    return [slug, (slug if len(slug) <= limit else slug[:limit].rstrip("-")) + "-" + fallback]


def options(value) -> tuple:
    return value.options if isinstance(value, rs.OneOf) else (value,)


def team_refs(teams: dict) -> dict:
    """TeamRef per OpenDota team id; the slug is the first candidate unless names or slugs collide."""
    candidates = {}
    for team_id, info in teams.items():
        slugs = []
        for name in options(info["name"]):
            slugs += [slug for slug in slug_candidates(name, f"team-{team_id}") if slug not in slugs]
        candidates[team_id] = slugs
    first_slugs = Counter(slugs[0] for slugs in candidates.values())
    refs = {}
    for team_id, info in teams.items():
        slugs = candidates[team_id]
        ambiguous = isinstance(info["name"], rs.OneOf) or first_slugs[slugs[0]] > 1
        refs[team_id] = Ref(id=replay_id(f"team:{team_id}"), name=info["name"], tag=info["tag"],
                            slug=rs.OneOf(*slugs) if ambiguous else slugs[0], logoUrl=info["logoUrl"])
    return refs


@dataclass
class Context:
    season: rs.Season
    hero_ids_by_name: dict  # npc_dota_hero_* -> dota hero id
    items_by_id: dict
    items_by_key: dict
    abilities: dict
    patches: dict  # patch id -> name
    teams: dict  # OpenDota team id -> TeamRef
    series_refs: dict  # (league, series key) -> SeriesRef
    strips: dict  # (league, series key) -> [(game number, match id, dotaMatchId or Skip, winnerSide or Skip)]
    extras: dict  # match id -> {"game_number", "parsed", "radiant_score", "dire_score"}
    hero_values: dict  # dota hero id -> {"gold_10": [...], "last_hits_10": [...]}
    hero_averages: str | None = None  # None when checkable, else the reason they are not
    model: WinModel | None = None  # None: the win probability line is not checked
    games: dict = field(default_factory=dict)  # match id -> recompute_stats.Game
    hero_uuids: dict = field(default_factory=dict)  # dota hero id -> the uuid the API gives the hero
    notes: list = field(default_factory=list)

    def hero_ref(self, dota_hero_id):
        hero = self.season.heroes.get(dota_hero_id)
        return None if hero is None else Ref(id=HeroId(dota_hero_id), **hero)

    def player_ref(self, account):
        if account not in self.season.players:
            return None
        return Ref(profileId=replay_id(f"profile:{account}"), name=self.season.players[account])

    def team_ref(self, team_id):
        return None if team_id is None else self.teams[team_id]

    def patch_ref(self, patch_id):
        return None if patch_id is None else Ref(id=patch_id, name=self.patches.get(patch_id))

    def tournament_ref(self, league):
        tournament = self.season.tournaments[league]
        return Ref(id=tournament["id"], slug=tournament["slug"], title=tournament["title"])

    def item_by_id(self, item_id):
        return self.items_by_id.get(item_id) or unknown_item(item_id=item_id)

    def item_by_key(self, key):
        return self.items_by_key.get(key) or unknown_item(key=key)

    def ability_ref(self, ability_id):
        return self.abilities.get(ability_id) or unknown_ability(ability_id)


def collect_hero_values(game, payload, heroes, hero_values):
    by_slot = {p["player_slot"]: p for p in payload.get("players") or [] if rs.is_int(p.get("player_slot"))}
    for row in game.rows:
        if row.hero not in heroes:
            continue
        player = by_slot[row.slot]
        for column, series in (("gold_10", "gold_t"), ("last_hits_10", "lh_t")):
            value = ra.minute_ten(player.get(series))
            if value is not None:
                hero_values[row.hero][column].append(value)


def series_strip(series, league, games, read):
    strip = []
    for listed in series["games"]:
        match_id = listed["match_id"]
        if match_id in games:
            strip.append((listed["game_number"], match_id, str(match_id),
                          side_name(games[match_id].radiant_win)))
            continue
        payload = read(match_id)
        reason = rs.build_game(payload, league, series)
        if reason in ("no known winner", "no player rows"):
            strip.append((listed["game_number"], match_id, None, stored_winner_side(payload)))
        else:
            skip = Skip(f"series strip: a game left out of the dataset ({reason})")
            strip.append((listed["game_number"], match_id, skip, skip))
    return sorted(strip, key=lambda entry: entry[0])


def game_extras(manifest, season, read):
    extras, hero_values = {}, defaultdict(lambda: {"gold_10": [], "last_hits_10": []})
    numbers = {listed["match_id"]: listed["game_number"] for event in manifest["events"]
               for series in event["series"] for listed in series["games"]}
    for game in season.games:
        payload = read(game.match_id)
        parsed = ra.whole(payload.get("version"), 1) is not None
        extras[game.match_id] = {"game_number": numbers[game.match_id], "parsed": parsed,
                                 "radiant_score": int_or_none(payload.get("radiant_score")),
                                 "dire_score": int_or_none(payload.get("dire_score"))}
        if not parsed:
            continue  # unparsed rows have no gold_10 and last_hits_10
        collect_hero_values(game, payload, season.heroes, hero_values)
    return extras, hero_values


def build_context(manifest: dict, season: rs.Season, read, constants: dict, heroes: list[dict],
                  model: WinModel | None = None) -> Context:
    """read(match id) returns a cached payload. Reads every season game once for the scores, the parse state and the
    hero averages, and the games left out of the dataset for their series strip."""
    games = {game.match_id: game for game in season.games}
    extras, hero_values = game_extras(manifest, season, read)

    series_refs, strips = {}, {}
    for event in manifest["events"]:
        league = event["league_id"]
        ordered = sorted(event["series"], key=lambda s: (rs.parse_time(s["games"][0].get("start_time")) or EARLIEST,
                                                         s["key"]))
        for number, series in enumerate(ordered, start=1):
            key = (league, series["key"])
            series_refs[key] = {"id": replay_id(f"match:{league}:{series['key']}"),
                                "stageName": text_or(series.get("stage"), "Main event"),
                                "roundName": text_or(series.get("round_name"), "Main event"),
                                "roundNumber": series["round_number"] if rs.is_int(series.get("round_number")) else 1,
                                "seriesNumber": number, "bestOf": series["best_of"]}
            if len(series["team_ids"]) != 2 or not all(team in season.teams for team in series["team_ids"]):
                continue  # the replay skips the series: no games, no pages
            strips[key] = series_strip(series, league, games, read)

    items_by_id, items_by_key = item_catalog(constants.get("items"), constants.get("item_ids"))
    return Context(season=season, hero_ids_by_name={hero["name"]: hero["id"] for hero in heroes},
                   items_by_id=items_by_id, items_by_key=items_by_key,
                   abilities=ability_catalog(constants.get("abilities"), constants.get("ability_ids")),
                   patches=patch_catalog(constants.get("patch")), teams=team_refs(season.teams),
                   series_refs=series_refs, strips=strips, extras=extras, hero_values=dict(hero_values), model=model,
                   games=games)


# Expected responses -----------------------------------------------------------------------------------------------

def side_players(ctx: Context, game, radiant: bool) -> list[dict]:
    return [{"slot": row.slot, "hero": ctx.hero_ref(row.hero), "player": ctx.player_ref(row.account)}
            for row in sorted(game.rows, key=lambda row: row.slot) if row.radiant == radiant]


def header(ctx: Context, game) -> dict:
    """The fields the list row and the game page share."""
    extra = ctx.extras[game.match_id]
    return {"dotaMatchId": str(game.match_id), "gameNumber": extra["game_number"], "startedAt": game.started_at,
            "durationSeconds": game.duration, "patch": ctx.patch_ref(game.patch), "parsed": extra["parsed"],
            "tournament": ctx.tournament_ref(game.league_id),
            "series": dict(ctx.series_refs[(game.league_id, game.series_key)])}


def game_winner_side(game) -> str | None:
    return winner_side(side_name(game.radiant_win), game.radiant_team, game.dire_team,
                       game.radiant_team if game.radiant_win else game.dire_team)


def expected_list_row(ctx: Context, game) -> dict:
    extra = ctx.extras[game.match_id]
    return {**header(ctx, game),
            "radiant": {"team": ctx.team_ref(game.radiant_team), "score": extra["radiant_score"],
                        "players": side_players(ctx, game, True)},
            "dire": {"team": ctx.team_ref(game.dire_team), "score": extra["dire_score"],
                     "players": side_players(ctx, game, False)},
            "winnerSide": game_winner_side(game)}


def hero_laning(ctx: Context, row, gold_10, last_hits_10) -> dict:
    fields = ("heroAvgGold10", "heroAvgLastHits10", "gold10VsHeroAvg", "lastHits10VsHeroAvg")
    if ctx.hero_averages is not None:
        return dict.fromkeys(fields, Skip(ctx.hero_averages))
    if row.hero not in ctx.season.heroes:
        return dict.fromkeys(fields, Skip("hero averages of a row whose hero is not in the catalog"))
    values = ctx.hero_values.get(row.hero, {"gold_10": [], "last_hits_10": []})
    return {"heroAvgGold10": rs.mean(values["gold_10"]),
            "heroAvgLastHits10": rs.mean(values["last_hits_10"]),
            "gold10VsHeroAvg": versus(gold_10, values["gold_10"]),
            "lastHits10VsHeroAvg": versus(last_hits_10, values["last_hits_10"])}


def final_items(ctx: Context, player: dict) -> dict:
    def slot(field_name):
        value = player.get(field_name)
        return ctx.item_by_id(value) if rs.is_int(value) and value > 0 else None

    return {"main": [slot(f"item_{index}") for index in range(6)],
            "backpack": [slot(f"backpack_{index}") for index in range(3)], "neutral": slot("item_neutral")}


def build(ctx: Context, timeline: dict | None) -> dict | None:
    if timeline is None:
        return None
    times, keys = timeline["purchase_times"] or [], timeline["purchase_item_keys"] or []
    return {"purchases": [{"timeSeconds": t, "item": ctx.item_by_key(k)} for t, k in zip(times, keys)],
            "skillOrder": [{"level": level, "ability": ctx.ability_ref(ability_id)}
                           for level, ability_id in enumerate(timeline["ability_upgrade_ids"] or [], start=1)]}


def expected_player(ctx: Context, row, raw: dict, advanced: dict, full: bool) -> dict:
    adv = advanced["players"].get(row.slot) or dict.fromkeys(ra.PLAYER_COLUMNS)
    timeline = advanced["timelines"].get(row.slot) if full else None
    gold_t = timeline["gold_t"] if timeline else None
    kills = advanced["kills"]
    early = [kill for kill in kills if kill[0] < LANING_MINUTE_SECONDS]
    return {
        "slot": row.slot, "side": side_name(row.radiant), "hero": ctx.hero_ref(row.hero),
        "player": ctx.player_ref(row.account),
        "teamId": replay_id(f"team:{row.team}") if row.team is not None else None, "won": row.won,
        "position": adv["position"], "positionConfidence": adv["position_confidence"], "lane": adv["lane"],
        "laneRole": adv["lane_role"], "isRoaming": adv["is_roaming"],
        **{name: row.values[column] for name, column in SCOREBOARD},
        "items": final_items(ctx, raw),
        "vision": {name: adv[column] for name, column in VISION},
        "laning": {"gold5": gold_t[5] if gold_t is not None and len(gold_t) > 5 else None,
                   "gold10": adv["gold_10"], "xp10": adv["xp_10"], "lastHits10": adv["last_hits_10"],
                   "denies10": adv["denies_10"], "laneEfficiencyPct": adv["lane_efficiency_pct"],
                   "kills10": sum(1 for kill in early if kill[1] == row.slot) if full else None,
                   "deaths10": sum(1 for kill in early if kill[2] == row.slot) if full else None,
                   **hero_laning(ctx, row, adv["gold_10"], adv["last_hits_10"])},
        "build": build(ctx, timeline),
    }


def expected_page(ctx: Context, game, payload: dict) -> dict:
    advanced = ra.expected_game(payload, ctx.hero_ids_by_name)
    parsed = advanced["parse_version"] is not None
    full = parsed  # rule 1
    raw = {p["player_slot"]: p for p in payload.get("players") or [] if rs.is_int(p.get("player_slot"))}
    rows = sorted(game.rows, key=lambda row: row.slot)
    extra = ctx.extras[game.match_id]
    key = (game.league_id, game.series_key)
    objectives = expected_objectives(payload)
    gold_adv = advanced["gold_adv"] if advanced["gold_adv"] is not None else []
    xp_adv = advanced["xp_adv"] if advanced["xp_adv"] is not None else []
    win_probability = Skip(NO_MODEL)
    if full and ctx.model is not None:
        win_probability = WinLine(expected_win_line(ctx.model, gold_adv, xp_adv, objectives))
    page = header(ctx, game)
    page["state"] = "FULL" if full else "PARTIAL"
    page["series"]["games"] = [{"gameNumber": number, "dotaMatchId": dota_match_id, "winnerSide": side,
                                "current": match_id == game.match_id}
                               for number, match_id, dota_match_id, side in ctx.strips[key]]
    page.update({
        "radiant": {"team": ctx.team_ref(game.radiant_team), "score": extra["radiant_score"]},
        "dire": {"team": ctx.team_ref(game.dire_team), "score": extra["dire_score"]},
        "winnerSide": game_winner_side(game),
        "firstBloodSeconds": advanced["first_blood"],
        "draft": [{"order": order, "isPick": is_pick, "side": side, "dotaHeroId": hero, "hero": ctx.hero_ref(hero)}
                  for order, is_pick, side, hero in advanced["draft"]],
        "players": [expected_player(ctx, row, raw[row.slot], advanced, full) for row in rows],
        "objectives": objectives,
        "timeline": None if not full else {
            "radiantGoldAdv": gold_adv,
            "radiantXpAdv": xp_adv,
            "kills": [{"timeSeconds": t, "killerSlot": killer, "victimSlot": victim}
                      for t, killer, victim in advanced["kills"]],
            "teamfights": [dict(zip(("startSeconds", "endSeconds", "lastDeathSeconds", "deaths", "radiantGoldDelta",
                                     "direGoldDelta", "radiantXpDelta", "direXpDelta"), fight))
                           for fight in advanced["teamfights"]],
            "winProbability": win_probability},
        "laning": None if not parsed else lane_cards([
            {"slot": row.slot, "lane": advanced["players"][row.slot]["lane"],
             "is_roaming": advanced["players"][row.slot]["is_roaming"],
             "gold_10": advanced["players"][row.slot]["gold_10"], "xp_10": advanced["players"][row.slot]["xp_10"]}
            for row in rows]),
    })
    return page


# Comparison -------------------------------------------------------------------------------------------------------

class GamesTally(rs.Tally):
    """recompute_stats.Tally that also compares times as instants and never takes a boolean for a number."""

    def check(self, scope: str, field_name: str, expected, actual) -> None:
        if isinstance(expected, datetime):
            actual = rs.parse_time(actual) or actual
        if (isinstance(expected, bool) or isinstance(actual, bool)) and not isinstance(expected, rs.OneOf) \
                and type(expected) is not type(actual):
            self.compared += 1
            self.mismatches.append({"scope": scope, "field": field_name, "expected": rs.shown(expected),
                                    "actual": rs.shown(actual)})
            return
        super().check(scope, field_name, expected, actual)


def api_number(value) -> Decimal | None:
    """A finite JSON number as the API sent it (parsed as Decimal); a boolean or a string is not a number."""
    if isinstance(value, float):
        value = Decimal(repr(value))
    elif rs.is_int(value):
        value = Decimal(value)
    return value if isinstance(value, Decimal) and value.is_finite() else None


class WinTally(GamesTally):
    """The win probability area. A minute value matches within WIN_TOLERANCE (exp may differ in its last bit between
    Java and Python); exact matches are counted on their own."""

    def __init__(self):
        super().__init__()
        self.values = self.within = self.exact = self.absent = 0

    def value(self, scope: str, field_name: str, expected: Decimal, actual) -> None:
        self.compared += 1
        self.values += 1
        number = api_number(actual)
        if number is not None and abs(number - expected) <= WIN_TOLERANCE:
            self.within += 1
            if number == expected:
                self.exact += 1
            return
        self.mismatches.append({"scope": scope, "field": field_name, "expected": rs.shown(expected),
                                "actual": rs.shown(actual)})

    def no_key(self, scope: str, field_name: str) -> None:
        self.compared += 1
        self.absent += 1
        self.mismatches.append({"scope": scope, "field": field_name, "expected": "present",
                                "actual": "no winProbability key in the API's timeline (backend without phase 5?)"})

    def summary(self) -> str:
        return f"{self.within}/{self.values} within {WIN_TOLERANCE}, {self.exact} exact"


def area_of(path: str) -> str:
    words = re.findall(r"[A-Za-z]+", path)
    if not words:
        return "header"
    if words[0] == "players" and len(words) > 1:
        return PLAYER_AREAS.get(words[1], "scoreboard")
    return GAME_AREAS.get(words[0], "header")


def is_structured(value) -> bool:
    return isinstance(value, (dict, list, HeroId, Skip))


class Checker:
    def __init__(self, hero_ids: dict | None = None):
        self.tallies = {area: WinTally() if area == WIN_AREA else GamesTally() for area in AREAS}
        self.hero_ids = {} if hero_ids is None else hero_ids
        self.not_checked: Counter = Counter()
        self.notes: list[str] = []

    def check(self, area: str, scope: str, field_name: str, expected, actual) -> None:
        self.tallies[area].check(scope, field_name, expected, actual)

    def missing(self, area: str, scope: str, what: str) -> None:
        self.tallies[area].missing(scope, what)

    def compare_object(self, scope, path, expected, actual, area, fields_checked):
        where = area or area_of(path)
        if not isinstance(actual, dict):
            self.check(where, scope, path or "response", "an object",
                       None if actual is None else type(actual).__name__)
            return
        own = {key for key, value in expected.items() if isinstance(value, WinLine)}  # compared in their area
        if not fields_checked:
            self.check(where, scope, f"{path} fields".strip(), sorted(set(expected) - own),
                       sorted(set(actual) - own))
        for key, value in expected.items():
            name = f"{path}.{key}" if path else key
            if key in own:
                self.compare_win_line(scope, name, value.line, actual.get(key, NO_KEY))
            else:
                self.compare(scope, name, value, actual.get(key), area)

    def compare_list(self, scope, path, expected, actual, area):
        where = area or area_of(path)
        if not isinstance(actual, list) or len(actual) != len(expected):
            self.check(where, scope, f"{path} length", len(expected),
                       len(actual) if isinstance(actual, list) else actual)
            return
        plain = [(want, got) for want, got in zip(expected, actual)
                 if isinstance(want, dict) and not isinstance(want, Ref) and isinstance(got, dict)]
        if plain:  # every object of the list has exactly the expected fields
            wanted = sorted({key for want, _ in plain for key in want})
            union = sorted({key for _, got in plain for key in got})
            common = sorted(set.intersection(*(set(got) for _, got in plain)))
            self.check(where, scope, f"{path}[] fields", [wanted, wanted], [union, common])
        for index, (want, got) in enumerate(zip(expected, actual)):
            self.compare(scope, f"{path}[{index}]", want, got, area, fields_checked=True)

    def compare(self, scope: str, path: str, expected, actual, area: str | None = None,
                fields_checked: bool = False) -> None:
        """Every leaf of expected against actual; objects must have exactly the expected fields (checked once per
        list for the objects of a list)."""
        where = area or area_of(path)
        if isinstance(expected, Skip):
            self.not_checked[expected.reason] += 1
            return
        if isinstance(expected, WinLine):
            self.compare_win_line(scope, path, expected.line, actual)
            return
        if isinstance(expected, HeroId):
            seen = self.hero_ids.get(expected.dota_hero_id)
            if seen is None and is_uuid(actual):
                seen = self.hero_ids[expected.dota_hero_id] = actual
            self.check(where, scope, path, seen or "a uuid", actual)
            return
        if isinstance(expected, Ref) and isinstance(actual, dict):
            inner = Checker(self.hero_ids)
            inner.compare(scope, "", dict(expected), actual, area="header")
            problems = [m for tally in inner.tallies.values() for m in tally.mismatches]
            self.not_checked.update(inner.not_checked)
            self.tallies[where].compared += 1
            if problems:
                self.tallies[where].mismatches.append({
                    "scope": scope, "field": f"{path} ({', '.join(m['field'] for m in problems)})",
                    "expected": {m["field"]: m["expected"] for m in problems},
                    "actual": {m["field"]: m["actual"] for m in problems}})
            return
        if isinstance(expected, dict):
            self.compare_object(scope, path, expected, actual, area, fields_checked)
            return
        if isinstance(expected, list) and any(is_structured(value) for value in expected):
            self.compare_list(scope, path, expected, actual, area)
            return
        self.check(where, scope, path, expected, actual)

    def compare_win_line(self, scope: str, path: str, expected: dict | None, actual) -> None:
        """timeline.winProbability (section 20) in its own area: the field set, the model version, the exact length
        and each minute's value within the tolerance. actual is NO_KEY when the API's timeline has no such key."""
        tally = self.tallies[WIN_AREA]
        if actual is NO_KEY:
            tally.no_key(scope, path)
            return
        if expected is None:  # a lead array is empty
            self.check(WIN_AREA, scope, path, None, actual)
            return
        if not isinstance(actual, dict):
            self.check(WIN_AREA, scope, path, "an object", None if actual is None else type(actual).__name__)
            return
        self.check(WIN_AREA, scope, f"{path} fields", sorted(expected), sorted(actual))
        self.check(WIN_AREA, scope, f"{path}.modelVersion", expected["modelVersion"], actual.get("modelVersion"))
        want, got = expected["radiant"], actual.get("radiant")
        self.check(WIN_AREA, scope, f"{path}.radiant length", len(want), len(got) if isinstance(got, list) else got)
        if isinstance(got, list) and len(got) == len(want):
            for minute, (value, api_value) in enumerate(zip(want, got)):
                tally.value(scope, f"{path}.radiant[{minute}]", value, api_value)


# API --------------------------------------------------------------------------------------------------------------

class Client:
    """recompute.Api's base URL, request count and 429 handling, but every call returns (status, parsed body or
    None, headers) instead of ending the run on an error status."""

    def __init__(self, api: Api):
        self.api = api

    @property
    def requests(self) -> int:
        return self.api.requests

    def call(self, path: str, params: dict | None = None):
        api = self.api
        url = api.base + path + ("?" + urllib.parse.urlencode(params) if params else "")
        headers = {"Accept": "application/json", "User-Agent": "dotaops-replay-tools"}
        for attempt in range(api.RATE_LIMIT_RETRIES + 1):
            api.requests += 1
            try:
                with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as response:
                    return response.status, parse_body(response.read()), response.headers
            except urllib.error.HTTPError as error:
                if error.code == 429 and attempt < api.RATE_LIMIT_RETRIES:
                    wait = 61 - datetime.now(timezone.utc).second
                    print(f"  rate limited on {path}; waiting {wait} s", file=sys.stderr)
                    time.sleep(wait)
                    continue
                if error.code == 429:
                    raise ApiError(f"GET {path} is still rate limited after {api.RATE_LIMIT_RETRIES} waits") from None
                return error.code, parse_body(error.read()), error.headers
            except urllib.error.URLError as error:
                raise ApiError(f"Could not reach the API at {api.base}: {error.reason}") from None
        raise ApiError(f"GET {path} failed")  # not reached


def parse_body(body: bytes):
    try:
        return json.loads(body, parse_float=Decimal)
    except ValueError:
        return None


def data_of(body):
    return body.get("data") if isinstance(body, dict) else None


def fetch_list(client: Client, checker: Checker, area: str, scope: str, params: dict) -> list[dict] | None:
    """Every page of the list at size 200; None (and a mismatch) when the API does not answer 200."""
    pages = []
    while len(pages) < MAX_PAGES:
        status, body, _ = client.call(GAMES_PATH, {**params, "page": len(pages), "size": PAGE_SIZE})
        if status != 200 or not isinstance(data_of(body), dict):
            checker.check(area, scope, HTTP_STATUS, 200, status)
            return None
        pages.append(data_of(body))
        if not (pages[-1].get("page") or {}).get("hasNext"):
            break
    return pages


def ids_of(pages: list[dict]) -> list:
    return [item.get("dotaMatchId") for data in pages for item in data.get("items") or []]


def compare_ids(client: Client, checker: Checker, area: str, scope: str, params: dict, expected_games: list) -> None:
    """A filtered list: exactly these games in the contract's order, and its page metadata."""
    pages = fetch_list(client, checker, area, scope, params)
    if pages is None:
        return
    want = [str(game.match_id) for game in list_order(expected_games)]
    checker.check(area, scope, GAMES_IN_ORDER, want, ids_of(pages))
    rs.check_pages(checker.tallies[area], scope, pages, len(want), PAGE_SIZE)


def compare_tournament_list(client: Client, checker: Checker, ctx: Context, league: int) -> None:
    title = ctx.season.tournaments[league]["title"]
    scope = f"list | {title}"
    games = list_order([game for game in ctx.season.games if game.league_id == league])
    params = {"tournamentId": replay_id(f"tournament:{league}")}
    pages = fetch_list(client, checker, "list", scope, params)
    if pages is None:
        return
    items = [item for data in pages for item in data.get("items") or []]
    checker.check("list", scope, GAMES_IN_ORDER, [str(game.match_id) for game in games],
                  [item.get("dotaMatchId") for item in items])
    rs.check_pages(checker.tallies["list"], scope, pages, len(games), PAGE_SIZE)
    actual = {}
    for item in items:
        if item.get("dotaMatchId") in actual:
            checker.tallies["list"].extra(scope, f"game {item.get('dotaMatchId')} a second time")
        actual[item.get("dotaMatchId")] = item
    for game in games:
        item = actual.pop(str(game.match_id), None)
        if item is None:
            checker.missing("list", f"{scope} | {game.match_id}", "row")
            continue
        checker.compare(f"{scope} | {game.match_id}", "", expected_list_row(ctx, game), item, area="list")
    for match_id in actual:
        checker.tallies["list"].extra(scope, f"game {match_id} is not in the season")

    want = [str(game.match_id) for game in games]
    default_scope = scope + " | default size"
    status, body, _ = client.call(GAMES_PATH, params)  # default size 25
    checker.check("list", default_scope, HTTP_STATUS, 200, status)
    data = data_of(body) or {}
    checker.check("list", default_scope, "page.size", DEFAULT_LIST_SIZE,
                  (data.get("page") or {}).get("size"))
    checker.check("list", default_scope, "games", want[:DEFAULT_LIST_SIZE],
                  [item.get("dotaMatchId") for item in data.get("items") or []])
    second_page_scope = scope + " | page=1 size=20"
    status, body, _ = client.call(GAMES_PATH, {**params, "page": 1, "size": 20})
    checker.check("list", second_page_scope, HTTP_STATUS, 200, status)
    data = data_of(body) or {}
    checker.check("list", second_page_scope, "games", want[20:40],
                  [item.get("dotaMatchId") for item in data.get("items") or []])
    checker.check("list", second_page_scope, "totalElements", len(want),
                  (data.get("page") or {}).get("totalElements"))


def top(counter: Counter, count: int) -> list:
    """The most frequent keys (ties: the lower key)."""
    return sorted(counter, key=lambda key: (-counter[key], key))[:count]


def filter_plan(ctx: Context, games: list, label: str, base: dict, with_series: bool) -> list[tuple]:
    """(label, params, expected games) for the patch, team, hero, player, series and time filters."""
    plan = []
    for patch in sorted({game.patch for game in ctx.season.games if game.patch is not None}):
        plan.append((f"{label} | patchId={patch}", {**base, "patchId": patch},
                     [game for game in games if game.patch == patch]))
    teams = Counter(team for game in games for team in {row.team for row in game.rows if row.team is not None})
    for team in top(teams, 2):
        plan.append((f"{label} | team {rs.shown(ctx.season.teams[team]['name'])}",
                     {**base, "teamId": replay_id(f"team:{team}")},
                     [game for game in games if any(row.team == team for row in game.rows)]))
    heroes = Counter(hero for game in games
                     for hero in {row.hero for row in game.rows if row.hero in ctx.season.heroes})
    for hero in top(heroes, 2):
        hero_id = ctx.hero_uuids.get(hero)
        if hero_id is None:
            ctx.notes.append(f"{label}: no uuid for hero {hero}; heroId filter skipped")
            continue
        plan.append((f"{label} | hero {ctx.season.heroes[hero]['name']}", {**base, "heroId": hero_id},
                     [game for game in games if any(row.hero == hero for row in game.rows)]))
    players = Counter(account for game in games
                      for account in {row.account for row in game.rows if row.account in ctx.season.players})
    for account in top(players, 1):
        plan.append((f"{label} | player {rs.shown(ctx.season.players[account])}",
                     {**base, "profileId": replay_id(f"profile:{account}")},
                     [game for game in games if any(row.account == account for row in game.rows)]))
    if with_series and games:
        first = min({(game.league_id, game.series_key) for game in games},
                    key=lambda key: ctx.series_refs[key]["seriesNumber"])
        plan.append((f"{label} | series {first[1]}", {**base, "seriesId": ctx.series_refs[first]["id"]},
                     [game for game in games if (game.league_id, game.series_key) == first]))
    starts = sorted(game.started_at for game in games if game.started_at is not None)
    if len(starts) >= 4:
        start, end = starts[len(starts) // 4], starts[3 * len(starts) // 4]
        if start < end:  # from inclusive, to exclusive
            plan.append((f"{label} | from {iso(start)} to {iso(end)}", {**base, "from": iso(start), "to": iso(end)},
                         [game for game in games if game.started_at is not None and start <= game.started_at < end]))
    return plan


def iso(moment: datetime) -> str:
    return moment.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def compare_page(client: Client, checker: Checker, ctx: Context, game, payload: dict) -> bool:
    scope = f"game {game.match_id}"
    status, body, _ = client.call(f"/api/public/games/{game.match_id}")
    if status == 404:
        checker.missing("header", scope, "game page (404)")
        return False
    if status != 200 or not isinstance(data_of(body), dict):
        checker.check("header", scope, HTTP_STATUS, 200, status)
        return False
    checker.compare(scope, "", expected_page(ctx, game, payload), data_of(body))
    return True


def cache_control_ok(headers) -> str:
    value = headers.get("Cache-Control") if headers is not None else None
    directives = {part.strip().lower() for part in (value or "").split(",") if part.strip()}
    return PUBLIC_CACHE if directives == {"public", "max-age=60"} else repr(value)


def compare_errors(client: Client, checker: Checker, sample_match_id: int | None) -> None:
    for path, want in (("/api/public/games/1", 404), ("/api/public/games/99999999999999999999", 404),
                       ("/api/public/games/abc", 400), ("/api/public/games/123456789012345678901", 400)):
        status, body, _ = client.call(path)
        checker.check("errors", path, "status", want, status)
        if want == 404:
            checker.check("errors", path, "code", "RESOURCE_NOT_FOUND",
                          body.get("code") if isinstance(body, dict) else None)
    status, _, _ = client.call(GAMES_PATH, {"from": "2026-09-01T00:00:00Z", "to": "2026-08-01T00:00:00Z"})
    checker.check("errors", "/api/public/games from after to", "status", 400, status)
    status, body, headers = client.call(GAMES_PATH, {"tournamentId": replay_id("tournament:0")})
    data = data_of(body) or {}
    checker.check("errors", "/api/public/games unknown tournamentId", "status", 200, status)
    checker.check("errors", "/api/public/games unknown tournamentId", "totalElements", 0,
                  (data.get("page") or {}).get("totalElements"))
    checker.check("errors", GAMES_PATH, "Cache-Control", PUBLIC_CACHE, cache_control_ok(headers))
    if sample_match_id is not None:
        _, _, headers = client.call(f"/api/public/games/{sample_match_id}")
        checker.check("errors", f"/api/public/games/{sample_match_id}", "Cache-Control", PUBLIC_CACHE,
                      cache_control_ok(headers))


# Main -------------------------------------------------------------------------------------------------------------

def check_public_scope(client, checker, ctx, force_unscoped):
    season = ctx.season
    status, body, _ = client.call("/api/public/stats/filters")
    for hero in (data_of(body) or {}).get("heroes") or []:
        if rs.is_int(hero.get("dotaHeroId")) and is_uuid(hero.get("id")):
            ctx.hero_uuids.setdefault(hero["dotaHeroId"], hero["id"])
    if not ctx.hero_uuids:
        checker.notes.append(f"/api/public/stats/filters gave no hero ids (HTTP {status}); hero uuids are checked "
                             "for consistency only")

    season_ids = {str(game.match_id) for game in season.games}
    unfiltered = fetch_list(client, checker, "list", "list | unfiltered", {})
    items = [item for data in unfiltered or [] for item in data.get("items") or []]
    outside = [item for item in items if item.get("dotaMatchId") not in season_ids]
    outside_parsed = [item for item in outside if item.get("parsed") is not False]
    unscoped = force_unscoped or (unfiltered is not None and not outside and len(items) == len(season_ids))
    if outside:
        print(f"the public games list has {len(outside)} game(s) outside the season "
              f"({len(outside_parsed)} parsed)")
    if not unscoped:
        print("unscoped checks skipped: the database holds public games outside the season")
    if outside_parsed and not force_unscoped:
        ctx.hero_averages = "hero averages: the database has parsed public games outside the season"
        print("hero averages skipped: " + ctx.hero_averages)
    return unscoped, unfiltered


def compare_selected_pages(client, checker, ctx, selected, cache, index):
    pages_checked = 0
    for number, game in enumerate(sorted(selected, key=lambda game: game.match_id), start=1):
        if compare_page(client, checker, ctx, game, cache.read(game.match_id, index)):
            pages_checked += 1
        if number % 100 == 0:
            print(f"  {number}/{len(selected)} game pages compared")
    return pages_checked


def compare_league_lists(client, checker, ctx, leagues):
    season = ctx.season
    for league in leagues:
        compare_tournament_list(client, checker, ctx, league)
        games = [game for game in season.games if game.league_id == league]
        base = {"tournamentId": replay_id(f"tournament:{league}")}
        prefix = f"list | {season.tournaments[league]['title']}"
        for label, params, expected_games in filter_plan(ctx, games, prefix, base, with_series=True):
            compare_ids(client, checker, LIST_FILTERS, label, params, expected_games)


def compare_season_lists(client, checker, ctx, unfiltered):
    season = ctx.season
    items = [item for data in unfiltered or [] for item in data.get("items") or []]
    scope = "list | unfiltered"
    if unfiltered is not None:
        checker.check("list", scope, GAMES_IN_ORDER, [str(g.match_id) for g in list_order(season.games)],
                      [item.get("dotaMatchId") for item in items])
        rs.check_pages(checker.tallies["list"], scope, unfiltered, len(season.games), PAGE_SIZE)
    for label, params, expected_games in filter_plan(ctx, season.games, "list | season", {}, with_series=False):
        compare_ids(client, checker, LIST_FILTERS, label, params, expected_games)


def report_games(args, checker, client, manifest, ctx, pages_checked, unscoped) -> int:
    season, model = ctx.season, ctx.model
    win = checker.tallies[WIN_AREA]
    if win.absent:
        checker.notes.append(f"{win.absent} game page(s) have no timeline.winProbability key: the backend does not "
                             "serve the win probability line (section 20) yet")
    mismatches = [{"area": area, **mismatch} for area, tally in checker.tallies.items()
                  for mismatch in tally.mismatches]
    notes = checker.notes + [note for tally in checker.tallies.values() for note in tally.notes]
    for note in notes:
        print(f"note: {note}")
    for mismatch in mismatches[:args.show]:
        print(f"MISMATCH {mismatch['scope']}: {mismatch['field']}: expected {mismatch['expected']}, "
              f"got {mismatch['actual']}")
    if len(mismatches) > args.show:
        print(f"... {len(mismatches) - args.show} more (see the report)")
    for area, tally in checker.tallies.items():
        if tally.compared:
            print(f"{area}: {tally.compared - len(tally.mismatches)}/{tally.compared} values match; "
                  f"{len(tally.mismatches)} mismatch(es)")
    if win.values:
        print(f"win probability line: {win.summary()}")
    for reason, count in sorted(checker.not_checked.items()):
        print(f"not checked: {count} value(s), {reason}")
    compared = sum(tally.compared for tally in checker.tallies.values())
    page_values = sum(checker.tallies[area].compared for area in PAGE_AREAS)
    print(f"total: {compared - len(mismatches)}/{compared} values match; {len(mismatches)} mismatch(es); "
          f"{pages_checked} game page(s), about {page_values // max(pages_checked, 1)} values each; "
          f"{client.requests} API request(s)")

    by_field = Counter((m["area"], re.sub(r"\[\d+\]", "[]", m["field"])) for m in mismatches)
    report_path = args.json or HERE / "reports" / f"recompute-games-{args.season}.json"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    with report_path.open("w", encoding="utf-8", newline="\n") as handle:
        json.dump({"season_id": manifest["season_id"], "dataset": manifest["dataset"], "api": args.api,
                   "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                   "unscoped": unscoped, "game_pages_checked": pages_checked,
                   "values_compared": compared, "values_matched": compared - len(mismatches),
                   "areas": {area: {"values_compared": tally.compared,
                                    "values_matched": tally.compared - len(tally.mismatches)}
                             for area, tally in checker.tallies.items()},
                   "win_probability": {"model_version": model.version, "model_file": str(args.model),
                                       "tolerance": str(WIN_TOLERANCE), "values": win.values,
                                       "within_tolerance": win.within, "exact": win.exact,
                                       "pages_without_key": win.absent},
                   "not_checked": dict(sorted(checker.not_checked.items())),
                   "games_left_out": [{"match_id": m, "reason": r} for m, r in season.skipped],
                   "notes": notes,
                   "mismatches_by_field": [{"area": area, "field": name, "count": count}
                                           for (area, name), count in by_field.most_common()],
                   "mismatches": mismatches[:MAX_REPORTED_MISMATCHES]},
                  handle, indent=2, ensure_ascii=False, default=str)
        handle.write("\n")
    print(f"report: {report_path}")
    return 1 if mismatches else 0


def parse_arguments():
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(errors="backslashreplace")  # player and team names on a non-UTF-8 console
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only the pages and lists of these league ids")
    parser.add_argument("--api", default="http://127.0.0.1:8080", help="backend base URL")
    parser.add_argument("--allow-remote-api", action="store_true",
                        help="call an API that is not on this machine (it is checked against the local cache)")
    parser.add_argument("--unscoped", action="store_true",
                        help="also check the unfiltered list and the season-wide filters, and the hero averages, for "
                             "a database that holds only the season (otherwise they run only when the unfiltered "
                             "list has exactly the season's games)")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--model", type=Path, default=DEFAULT_MODEL,
                        help="win probability model file in the backend's model folder (default: wp-2026-1.json)")
    parser.add_argument("--json", type=Path,
                        help="write the report here instead of reports/recompute-games-<season>.json")
    parser.add_argument("--show", type=int, default=30, help="mismatches to print (default 30)")
    return parser.parse_args()


def main() -> int:
    args = parse_arguments()

    if urllib.parse.urlsplit(args.api).scheme not in ("http", "https"):
        print(f"--api must be an http or https URL, not {args.api!r}", file=sys.stderr)
        return 2
    if not rs.api_is_local(args.api) and not args.allow_remote_api:
        print(f"Refusing the API at {args.api}: it is not on this machine (127.0.0.1, ::1 or localhost); "
              "pass --allow-remote-api on purpose.", file=sys.stderr)
        return 2

    manifest_path = HERE / "manifests" / f"{args.season}.json"
    if not manifest_path.exists():
        print(f"{manifest_path} does not exist; run manifest.py build first", file=sys.stderr)
        return 2
    model_path = shipped_model(args.model)
    if model_path is None:
        print(f"{args.model} is not a model file in {MODEL_DIR}; pass one of the backend's model files with --model",
              file=sys.stderr)
        return 2
    try:
        model = load_win_model(model_path)
    except (OSError, ValueError) as error:  # unreadable, not JSON, or an unknown feature
        print(f"{args.model}: {error}", file=sys.stderr)
        return 2
    with manifest_path.open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    match_ids = [game["match_id"] for event in manifest["events"] for series in event["series"]
                 for game in series["games"]]
    missing = [match_id for match_id in match_ids if not cache.has(match_id, index)]
    heroes_file = cache.root / "heroes.json"
    absent = [name for name in CONSTANTS if not cache.has_constant(name)]
    if missing or not heroes_file.exists() or absent:
        print(f"{len(missing)} game(s), heroes.json or constants {absent} are not in the cache; run fetch.py first",
              file=sys.stderr)
        return 2
    try:
        constants = {name: cache.read_constant(name) for name in CONSTANTS}
        heroes = json.loads(heroes_file.read_bytes())
        season = rs.load_season(manifest, cache, index, heroes, constants["patch"])
        ctx = build_context(manifest, season, lambda match_id: cache.read(match_id, index), constants, heroes, model)
    except ValueError as error:  # a checksum that does not match the index
        print(error, file=sys.stderr)
        return 2

    leagues = sorted({game.league_id for game in season.games if not args.league or game.league_id in args.league},
                     key=lambda league: season.tournaments[league]["title"])
    selected = [game for game in season.games if game.league_id in leagues]
    parsed = sum(1 for game in season.games if ctx.extras[game.match_id]["parsed"])
    print(f"Expected: {len(season.games)} games ({parsed} parsed), {len(season.tournaments)} tournaments; "
          f"checking {len(selected)} game pages in {len(leagues)} tournament(s)")
    for match_id, reason in season.skipped:
        print(f"  game {match_id} is left out: {reason}")
    print(f"Win probability model {model.version} ({args.model}): {len(model.features)} feature(s), "
          f"{', '.join(name for name, _ in model.features)}")

    client = Client(Api(args.api, None))
    checker = Checker(ctx.hero_uuids)

    try:
        unscoped, unfiltered = check_public_scope(client, checker, ctx, args.unscoped)

        pages_checked = compare_selected_pages(client, checker, ctx, selected, cache, index)

        compare_league_lists(client, checker, ctx, leagues)
        if unscoped and not args.league:
            compare_season_lists(client, checker, ctx, unfiltered)

        compare_errors(client, checker, selected[0].match_id if selected else None)
    except ApiError as error:
        print(error, file=sys.stderr)
        return 2

    checker.notes.extend(ctx.notes)
    return report_games(args, checker, client, manifest, ctx, pages_checked, unscoped)


if __name__ == "__main__":
    sys.exit(main())
