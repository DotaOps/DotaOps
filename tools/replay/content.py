"""Writes the season's demo content: a description, photo and prize pool for every replayed tournament and a short bio
for every replayed player, as `content/<season>.sql`. scripts/hosted-demo.ps1 applies that file after the replay.

The tournament texts are written by hand below, from the reports listed with each event. The photos are links to
those reports' share images (nothing is copied); replace a link if its site removes the picture. The bios are built
from the replayed games only: teams, position, games, wins, heroes, titles and finals. They hold no facts from
elsewhere and use no pronouns.

Run it against a database that holds the replayed season (the reference database or the local demo copy):

    python -I tools/replay/content.py --season 2026 --db-url jdbc:postgresql://127.0.0.1:54322/dotaops_reference

None of these columns is in the fingerprint (fingerprint.sql), so applying the file does not change a check.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import pgwire  # noqa: E402

HERE = Path(__file__).resolve().parent

POSITIONS = {1: "Carry", 2: "Mid laner", 3: "Offlaner", 4: "Soft support", 5: "Hard support"}
# OpenDota keeps some organisations under two team ids; a bio treats them as one team, under the later name.
TEAM_VISION = "TEAM VISION"
TEAM_SPIRIT = "Team Spirit"
TEAM_YANDEX = "Team Yandex"
SAME_TEAM = {"2026": {TEAM_VISION: "PARIVISION"}}

MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
          "November", "December"]

# Per season: each event by slug. `winner` and `runner_up` are team names as the app shows them; they decide titles
# and finals in the bios, so they follow the real result where the replay misses games (BLAST Slam VIII).
SEASONS = {
    "2026": {
        "the-international-2026": {
            # Source: https://dotesports.com/dota-2/news/team-spirit-champions-ti-2026
            # gosugamers.net/dota2/news/79030-team-spirit-defeat-team-vision-to-win-the-international-2026-claim-third-aegis-of-champions
            "description": "Valve's world championship, played in Shanghai from 13 to 23 August 2026. Sixteen teams "
                           "went through a group stage and an elimination round into the playoffs, and TEAM VISION "
                           "came through the groups unbeaten. Team Spirit won the grand final 3–2 and became the "
                           "first organisation to lift the Aegis three times.",
            "prize_pool": "Over US$3 million",
            "image_url": "https://static.gosugamers.net/f9/94/88/"
                         "ed63685b18bda23d9f3d7f114048400e62818192024c721e3db5cc4fd5.webp",
            "winner": TEAM_SPIRIT,
            "runner_up": TEAM_VISION,
        },
        "dreamleague-season-29": {
            # gosugamers.net/dota2/news/78487-parivision-claim-second-dreamleague-title-with-victory-at-dreamleague-season-29
            "description": "ESL's DreamLeague Season 29, a stop on the ESL Pro Tour, from 13 to 24 May 2026. After "
                           "two groups and a day of tiebreakers, PARIVISION (TEAM VISION in this bracket) beat Aurora "
                           "Gaming 3–2 in the grand final for the organisation's second DreamLeague title. Team "
                           "Spirit finished third.",
            "prize_pool": "US$1,000,000",
            "image_url": "https://static.gosugamers.net/90/f9/da/"
                         "845278f1bf7f990f521e51e5ef2396ce86165b6ee2b3950b713ba443ad.webp",
            "winner": TEAM_VISION,
            "runner_up": "Aurora Gaming",
        },
        "blast-slam-vii": {
            # gosugamers.net/dota2/news/78576-team-yandex-defeat-lgd-gaming-to-win-blast-slam-vii, blast.tv
            "description": "The seventh BLAST Slam: twelve teams in an online group stage from 26 May, then the "
                           "playoffs at BLAST Studios in Copenhagen, ending on 7 June 2026. Team Yandex beat LGD "
                           "Gaming 3–1 in the grand final.",
            "prize_pool": "US$1,000,000",
            "image_url": "https://static.gosugamers.net/fd/20/d4/"
                         "4ac422be91da2daa4ce7104c6e866c73ae1edea2b319c6c0f96ff85432.webp",
            "winner": TEAM_YANDEX,
            "runner_up": "LGD Gaming",
        },
        "esports-world-cup-2026": {
            # gosugamers.net/dota2/news/78826-parivision-claim-dota-2-esports-world-cup-2026-championship-with-finals-victory-over-betboom-team,
            # esportsworldcup.com/en/news/dota-2-at-ewc26-champions-pvision-bounces-back-to-crush-bb-team
            "description": "The Dota 2 event of the Esports World Cup 2026, held in Paris instead of Riyadh, from 7 to "
                           "19 July. Twenty-four teams went through groups and a survival stage into the playoffs. "
                           "PARIVISION beat BetBoom Team 3–1 in the grand final, and Team Yandex finished third.",
            "prize_pool": "US$2,000,000",
            "image_url": "https://static.gosugamers.net/0c/32/ec/"
                         "b04dca02fe1ea69ec980438f7ed653a688263239b243c8d8490b4e7d82.webp",
            "winner": "PARIVISION",
            "runner_up": "BETBOOM TEAM",
        },
        "1win-essence-ii": {
            # gosugamers.net/dota2/news/78915-team-liquid-sweep-team-falcons-to-win-1win-essence-ii-the-last-tournament-before-ti-2026
            "description": "A ten-team invitational from 30 July to 5 August 2026, the last big event before The "
                           "International. Team Liquid swept Team Falcons 3–0 in the grand final.",
            "prize_pool": "US$200,000",
            "image_url": "https://static.gosugamers.net/ff/58/1d/"
                         "9556bbb337fc71ad32e642007352f9a6bf7c69169233b0a74768baa4f6.webp",
            "winner": "Team Liquid",
            "runner_up": "Team Falcons",
        },
        "blast-slam-viii": {
            # insider-gaming.com/team-yandex-blast-slam-viii-victory/, blast.tv/dota/news/blast-slam-viii-malta
            "description": "BLAST Slam VIII ran from 29 September to 11 October 2026: an online stage, then the "
                           "playoffs at BLAST's studio in Malta, with the prize pool cut to US$750,000. Team Yandex "
                           "beat Team Spirit 3–1 in the grand final for a second Slam title in a row.",
            "prize_pool": "US$750,000",
            "image_url": "https://insider-gaming.com/wp-content/uploads/2026/10/Yandex-BLAST-Slam.jpg",
            "winner": TEAM_YANDEX,
            "runner_up": TEAM_SPIRIT,
        },
        "pari-universe-by-fissure": {
            # gosugamers.net/dota2/news/79461-team-spirit-sweep-team-yandex-to-win-pari-universe,
            # hotspawn.com/dota2/news/team-spirit-end-team-yandexs-reign-with-3-0-sweep-to-win-pari-universe
            "description": "FISSURE's online invitational with PARI as title sponsor, from 22 October to 1 November "
                           "2026. Team Spirit came through the lower bracket and swept Team Yandex 3–0 in the grand "
                           "final, ending Yandex's run of eleven series wins in a row.",
            "prize_pool": "US$250,000",
            "image_url": "https://static.gosugamers.net/0d/ba/a4/"
                         "aa06d458ffd1ee93fe6447cb9f7824ab4b7dfc44e128b52a62239146d2.webp",
            "winner": TEAM_SPIRIT,
            "runner_up": TEAM_YANDEX,
        },
        "blast-slam-ix": {
            # gosugamers.net/dota2/news/79545-team-liquid-outlast-team-yandex-to-win-blast-slam-ix
            "description": "The last BLAST Slam of 2026, from 20 to 29 November, with sixteen teams. Team Liquid beat "
                           "Team Yandex 3–2 in the grand final, Yandex's third Slam final in a row.",
            "prize_pool": "US$750,000",
            "image_url": "https://static.gosugamers.net/4f/bc/6f/"
                         "598a9b48c88a2e8678e8e62c5c3a933046e3123b61b05abbcf26a5e9b0.webp",
            "winner": "Team Liquid",
            "runner_up": TEAM_YANDEX,
        },
    }
}


def sql_text(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def name_list(names: list[str]) -> str:
    if len(names) <= 1:
        return "".join(names)
    return ", ".join(names[:-1]) + " and " + names[-1]


def pick(key: int, options: list[str]) -> str:
    """The same wording for the same player on every run, varied across players."""
    return options[key % len(options)]


def load(conn: pgwire.Connection, dataset: str, slugs: list[str]) -> tuple[list[dict], list[dict], set]:
    slug_list = ", ".join(sql_text(slug) for slug in slugs)
    season = (f"select id, slug, title, ends_at from public.tournaments where settings->>'dataset' = {sql_text(dataset)} "
              f"and slug in ({slug_list})")
    events = conn.query(season.replace("select id, slug", "select id::text, slug") + " order by starts_at")
    rows = conn.query(f"""
        with season as ({season})
        select p.opendota_account_id as account, coalesce(nullif(btrim(p.display_name), ''), p.nickname) as name,
               s.slug, tm.name as team, mp.is_winner as won, mp.position, mp.position_confidence as confidence,
               h.localized_name as hero, g.started_at::date::text as day
        from public.match_players mp
        join public.profiles p on p.id = mp.profile_id
        join public.match_games g on g.id = mp.match_game_id
        join public.matches m on m.id = g.match_id
        join season s on s.id = m.tournament_id
        left join public.teams tm on tm.id = mp.team_id
        left join public.heroes h on h.id = mp.hero_id
        where p.opendota_account_id is not null
        order by g.started_at""")
    # Who played the last series of each event (its grand final).
    finals = conn.query(f"""
        with season as ({season}),
        last_series as (
          select distinct on (m.tournament_id) m.id, s.slug
          from public.matches m join season s on s.id = m.tournament_id
          order by m.tournament_id, coalesce(m.finished_at, m.scheduled_at) desc
        )
        select distinct l.slug, p.opendota_account_id as account
        from last_series l
        join public.match_games g on g.match_id = l.id
        join public.match_players mp on mp.match_game_id = g.id
        join public.profiles p on p.id = mp.profile_id
        where p.opendota_account_id is not null""")
    played_final = {(row["slug"], row["account"]) for row in finals}
    return events, rows, played_final


def possessive(name: str) -> str:
    return name + ("'" if name.endswith("s") else "'s")


def team_story(key: int, role: str | None, stints: list[dict], team_last_day: dict) -> str:
    """The first sentence: the player's role and teams over the season."""
    main = [stint for stint in stints if stint["games"] >= 10]
    who = role or "Player"
    if not main:
        stint = max(stints, key=lambda value: value["games"])
        games = stint["games"]
        return (f"Stand-in who played {games} game{'s' if games != 1 else ''} for {stint['team']} at "
                f"{name_list(stint['events'])}.")

    extra = [stint for stint in stints if stint not in main]
    if len(main) == 1:
        stint = main[0]
        left = team_last_day.get(stint["team"], stint["last"]) > stint["last"]
        if left:
            month = MONTHS[int(stint["last"][5:7]) - 1]
            sentence = f"{who} for {stint['team']} until {stint['events'][-1]} in {month}."
        else:
            sentence = pick(key, [f"{who} for {stint['team']}.", f"{possessive(stint['team'])} {who.lower()}."
                                  if role else f"Player for {stint['team']}."])
    else:
        first, last = main[0], main[-1]
        month = MONTHS[int(last["first"][5:7]) - 1]
        middle = [stint["team"] for stint in main[1:-1]]
        via = f", via {name_list(middle)}," if middle else ""
        sentence = (f"{who} who started the 2026 season with {first['team']}{via} and moved to {last['team']} in "
                    f"{month}.")
    if extra:
        stand_ins = [f"for {stint['team']} at {name_list(stint['events'])}" for stint in extra]
        sentence += f" Also stood in {name_list(stand_ins)}."
    return sentence


def team_stints(games, titles, same_team):
    stints: dict[str, dict] = {}
    for game in games:
        team = same_team.get(game["team"], game["team"]) or "a mix team"
        stint = stints.setdefault(team, {"team": team, "games": 0, "first": game["day"], "last": game["day"],
                                         "events": []})
        stint["games"] += 1
        stint["last"] = game["day"]
        if titles[game["slug"]] not in stint["events"]:
            stint["events"].append(titles[game["slug"]])
    return stints


def player_position(games):
    confident = Counter(game["position"] for game in games
                        if game["position"] and game["confidence"] in ("high", "medium"))
    role = None
    if sum(confident.values()) >= 5:
        position, count = confident.most_common(1)[0]
        role = POSITIONS[position] if count * 2 > sum(confident.values()) else "Flex player"
    return role


def final_results(account, games, event_slugs, titles, played_final, content):
    won_events, lost_finals = [], []
    for slug in event_slugs:
        event = content[slug]
        teams_here = {game["team"] for game in games if game["slug"] == slug}
        if (slug, account) not in played_final:
            continue
        if event["winner"] in teams_here:
            won_events.append(titles[slug])
        elif event["runner_up"] in teams_here:
            lost_finals.append(titles[slug])
    return won_events, lost_finals


def append_finals(parts, key, won_events, lost_finals):
    if won_events:
        parts.append(pick(key // 7, [f"Won {name_list(won_events)}.",
                                     f"Lifted the trophy at {name_list(won_events)}."]))
        if lost_finals:
            parts.append(f"Also reached the final of {name_list(lost_finals)}.")
    elif lost_finals:
        parts.append(f"Reached the grand final of {name_list(lost_finals)}.")


def bios(events: list[dict], rows: list[dict], played_final: set, content: dict, same_team: dict) -> dict[int, str]:
    titles = {event["slug"]: event["title"] for event in events}
    order = {event["slug"]: index for index, event in enumerate(events)}
    # The last day each team played, to tell a player who left from a team whose season ended.
    team_last_day: dict[str, str] = {}
    per_player: dict[int, list[dict]] = defaultdict(list)
    for row in rows:
        per_player[row["account"]].append(row)
        if row["team"]:
            team = same_team.get(row["team"], row["team"])
            team_last_day[team] = max(team_last_day.get(team, ""), row["day"])

    result = {}
    for account, games in per_player.items():
        key = int(account)
        total = len(games)
        wins = sum(1 for game in games if game["won"])
        event_slugs = sorted({game["slug"] for game in games}, key=lambda slug: order[slug])

        stints = team_stints(games, titles, same_team)

        role = player_position(games)

        won_events, lost_finals = final_results(account, games, event_slugs, titles, played_final, content)

        heroes = [hero for hero, _ in Counter(game["hero"] for game in games if game["hero"]).most_common(3)]
        rate = round(100 * wins / total)
        event_count = len(event_slugs)
        events_text = f"{event_count} event{'s' if event_count != 1 else ''}"

        parts = [team_story(key, role, list(stints.values()), team_last_day)]
        parts.append(pick(key // 3, [
            f"Played {total} games over {events_text} of the 2026 season and won {rate}% of them.",
            f"{total} games across {events_text} in 2026, with a {rate}% win rate.",
            f"Won {wins} of {total} games across {events_text} in 2026 ({rate}%).",
        ]))
        append_finals(parts, key, won_events, lost_finals)
        if heroes:
            parts.append(pick(key // 11, [
                f"Most played heroes: {name_list(heroes)}.",
                f"Go-to heroes this season: {name_list(heroes)}.",
                f"Played {heroes[0]} most often" + (f", followed by {name_list(heroes[1:])}." if len(heroes) > 1
                                                    else "."),
            ]))
        result[key] = " ".join(parts)
    return result


def render(season: str, dataset: str, content: dict, player_bios: dict[int, str]) -> str:
    lines = [
        f"-- Demo content for season {season} ({dataset}), written by tools/replay/content.py; do not edit by hand.",
        "-- Tournament texts, prize pools and photo links come from content.py (sources there); the bios from the",
        "-- replayed games. scripts/hosted-demo.ps1 applies this file after the replay. Not part of the fingerprint.",
        "begin;",
        "",
    ]
    if content:
        rows = []
        for slug, event in content.items():
            fields = (slug, event["description"], event["prize_pool"], event["image_url"])
            rows.append("  (" + ", ".join(map(sql_text, fields)) + ")")
        lines.extend([
            "update public.tournaments as t",
            "set description = c.description, prize_pool = c.prize_pool, image_url = c.image_url",
            "from (values",
            ",\n".join(rows),
            ") as c(slug, description, prize_pool, image_url)",
            f"where t.slug = c.slug and t.settings->>'dataset' = {sql_text(dataset)};",
            "",
        ])
    for account in sorted(player_bios):
        lines.append(f"update public.profiles set bio = {sql_text(player_bios[account])} "
                     f"where opendota_account_id = {account};")
    lines += ["", "commit;", ""]
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--db-url", default=os.environ.get("SUPABASE_DB_URL") or pgwire.DEFAULT_URL)
    parser.add_argument("--out", type=Path, help="default: content/<season>.sql next to this script")
    args = parser.parse_args()

    if args.season not in SEASONS:
        print(f"No content for season {args.season}.", file=sys.stderr)
        return 2
    content = SEASONS[args.season]
    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        dataset = json.load(handle)["dataset"]

    try:
        conn = pgwire.connect(args.db_url, os.environ.get("SUPABASE_DB_USER") or "postgres",
                              os.environ.get("SUPABASE_DB_PASSWORD") or "postgres")
    except (OSError, pgwire.PgError, pgwire.RemoteDatabaseRefused) as error:
        print(f"Could not connect to {args.db_url}: {error}", file=sys.stderr)
        return 2

    with conn:
        conn.query("begin transaction isolation level repeatable read read only")
        try:
            events, rows, played_final = load(conn, dataset, list(content))
        finally:
            conn.query("rollback")

    missing = sorted(set(content) - {event["slug"] for event in events})
    if missing:
        print(f"These events are not in the database: {', '.join(missing)}", file=sys.stderr)
        return 1
    player_bios = bios(events, rows, played_final, content, SAME_TEAM.get(args.season, {}))

    out = args.out or HERE / "content" / f"{args.season}.sql"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(render(args.season, dataset, content, player_bios), encoding="utf-8", newline="\n")
    print(f"Wrote {len(content)} tournaments and {len(player_bios)} player bios to {out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
