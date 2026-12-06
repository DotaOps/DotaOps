import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  PROFILE_AME,
  PROFILE_OLD,
  TEAM_FALCONS,
  TEAM_LIQUID,
  heroDetailJson,
  listGameJson,
  playerDetailJson,
  teamDetailJson
} from "./public-detail-fixtures.ts";
import {
  EM_DASH,
  detailDate,
  detailGameRow,
  detailPositionRows,
  detailScopeCountText,
  detailScopeText,
  heroPageDescription,
  heroPageTitle,
  heroStatGroups,
  playerPageTitle,
  playerStatGroups,
  positionLabel,
  primaryAttrLabel,
  recordText,
  teamPageDescription,
  teamPlayerGroups,
  teamStatGroups,
  type DetailStatGroup
} from "./public-detail-model.ts";
import { mapHeroDetail, mapPlayerDetail, mapTeamDetail } from "./public-detail-parse.ts";
import { EMPTY_DETAIL_SCOPE } from "./public-detail-scope.ts";
import { mapPublicGamesPage, type PublicGameListItem } from "./public-games-model.ts";

function statOf(groups: DetailStatGroup[], key: string) {
  const found = groups.flatMap((group) => group.stats).find((entry) => entry.key === key);
  assert.ok(found, `stat ${key}`);
  return found;
}

function game(overrides: Record<string, unknown> = {}): PublicGameListItem {
  const [item] = mapPublicGamesPage({ items: [listGameJson(overrides)] }, 25).items;
  assert.ok(item);
  return item;
}

describe("small formatters", () => {
  it("formats records, positions, attributes and days", () => {
    assert.equal(recordText(20, 18), "20–18");
    assert.equal(recordText(1200, null), `1,200–${EM_DASH}`);
    assert.equal(recordText(null, null), EM_DASH);
    assert.equal(positionLabel(1), "1 · Carry");
    assert.equal(positionLabel(6), "Position 6");
    assert.equal(positionLabel(null), EM_DASH);
    assert.equal(primaryAttrLabel("all"), "Universal");
    assert.equal(primaryAttrLabel("odd"), "odd");
    assert.equal(primaryAttrLabel(null), null);
    assert.equal(detailDate("2026-11-29T21:23:00Z"), "2026-11-29");
    assert.equal(detailDate("not a date"), EM_DASH);
    assert.equal(detailDate(null), EM_DASH);
  });
});

describe("numbers blocks", () => {
  it("shows the hero's numbers with their denominators", () => {
    const detail = mapHeroDetail(heroDetailJson());
    assert.ok(detail.row);
    const groups = heroStatGroups(detail.row, detail.scope);

    assert.deepEqual(
      groups.map((group) => [group.id, group.layout]),
      [
        ["summary", "tiles"],
        ["sides", "facts"],
        ["averages", "facts"]
      ]
    );
    assert.equal(statOf(groups, "games").value, "44");
    assert.equal(statOf(groups, "games").sub, "22 won · 22 lost");
    assert.equal(statOf(groups, "winRate").value, "50.00%");
    assert.equal(statOf(groups, "pickRate").sub, "of 905 games");
    assert.equal(statOf(groups, "banRate").sub, "17 bans · 903 games with a draft");
    assert.equal(statOf(groups, "kda").sub, "7.75 / 3.25 / 6.50 K/D/A");
    assert.equal(statOf(groups, "avgHeroDamage").value, "24,110.50");
    assert.equal(statOf(groups, "avgHealing").value, "0.00", "a real zero stays zero");
  });

  it("shows a dash for every missing number", () => {
    const detail = mapHeroDetail({ ...heroDetailJson(), row: { games: 0, bans: 3, pickRate: 0 }, scope: {} });
    assert.ok(detail.row);
    const groups = heroStatGroups(detail.row, detail.scope);

    assert.equal(statOf(groups, "games").value, "0");
    assert.equal(statOf(groups, "games").sub, null);
    assert.equal(statOf(groups, "winRate").value, EM_DASH);
    assert.equal(statOf(groups, "kda").value, EM_DASH);
    assert.equal(statOf(groups, "kda").sub, null);
    assert.equal(statOf(groups, "pickRate").sub, `of ${EM_DASH} games`);
    assert.equal(statOf(groups, "avgGpm").value, EM_DASH);
  });

  it("shows the player's numbers", () => {
    const detail = mapPlayerDetail(playerDetailJson());
    assert.ok(detail.row);
    const groups = playerStatGroups(detail.row);

    assert.equal(statOf(groups, "mostPlayedPosition").value, "2 · Mid");
    assert.equal(statOf(groups, "avgGpm").value, "640.55");
    assert.equal(statOf(groups, "avgNetWorth").value, "24,011.80");
  });

  it("shows the team's series and durations", () => {
    const detail = mapTeamDetail(teamDetailJson());
    assert.ok(detail.row);
    const groups = teamStatGroups(detail.row);

    assert.equal(statOf(groups, "series").value, "25");
    assert.equal(statOf(groups, "series").sub, "15 won · 8 lost · 2 without a winner");
    assert.equal(statOf(groups, "avgDurationSeconds").value, "36:31");
    assert.equal(statOf(groups, "avgDurationSeconds").sub, "35:01 in wins · 38:22 in losses");
    assert.equal(statOf(groups, "avgGpm").value, "2,600.40");

    const decided = teamStatGroups({ ...detail.row, series: 23 });
    assert.equal(statOf(decided, "series").sub, "15 won · 8 lost");
  });
});

describe("detailPositionRows", () => {
  it("adds the label and the share of the entity's games", () => {
    const detail = mapHeroDetail(heroDetailJson());
    const rows = detailPositionRows(detail.positions, detail.row?.games ?? null, detail.unassignedGames);

    assert.deepEqual(
      rows.map((row) => [row.label, row.share]),
      [
        ["1 · Carry", 86.36],
        ["3 · Offlane", 6.82]
      ]
    );
  });

  it("falls back to the counted games without a row", () => {
    const detail = mapPlayerDetail(playerDetailJson());
    const rows = detailPositionRows(detail.positions, null, 2);

    assert.equal(rows[0]?.share, 96.67);
    assert.equal(detailPositionRows([], null, 0).length, 0);
  });
});

describe("teamPlayerGroups", () => {
  it("splits the latest lineup from earlier players", () => {
    const groups = teamPlayerGroups(mapTeamDetail(teamDetailJson()).players);

    assert.deepEqual(
      groups.map((group) => [group.key, group.title, group.players.map((player) => player.player?.profileId)]),
      [
        ["latest", "Latest lineup", [PROFILE_AME]],
        ["earlier", "Earlier players", [PROFILE_OLD]]
      ]
    );
  });

  it("needs no headings without earlier players", () => {
    const players = mapTeamDetail(teamDetailJson()).players.filter((player) => player.inLatestLineup);
    const groups = teamPlayerGroups(players);

    assert.equal(groups.length, 1);
    assert.equal(groups[0]?.title, null);
    assert.deepEqual(teamPlayerGroups([]), []);
  });
});

describe("scope line", () => {
  it("names the scope", () => {
    assert.equal(detailScopeText(EMPTY_DETAIL_SCOPE), "All public tournament games");
    assert.equal(
      detailScopeText(
        { from: "2026-03-01T00:00:00Z", patchId: 60, to: "2026-11-30T00:00:00Z", tournamentId: "t" },
        { patch: "Patch 7.41", tournament: "The International 2026" }
      ),
      "The International 2026 · Patch 7.41 · 2026-03-01 to 2026-11-29 (UTC)"
    );
    assert.equal(detailScopeText({ ...EMPTY_DETAIL_SCOPE, patchId: 61, tournamentId: "t" }), "One tournament · Patch id 61");
  });

  it("counts the scope's games", () => {
    assert.equal(detailScopeCountText("hero", { games: 905, gamesWithDraft: 903 }), "905 games in scope · 903 with a draft");
    assert.equal(detailScopeCountText("team", { games: 1, gamesWithDraft: 1 }), "1 game of the team in scope");
    assert.equal(detailScopeCountText("player", { games: 905, gamesWithDraft: 903 }), null);
    assert.equal(detailScopeCountText("hero", { games: null, gamesWithDraft: null }), null);
  });
});

describe("detailGameRow", () => {
  const scope = { ...EMPTY_DETAIL_SCOPE, patchId: 60 };

  it("marks a hero, its side and the result", () => {
    const row = detailGameRow(game(), { heroId: "00000000-0000-4000-8000-000000000129", kind: "hero" }, scope);

    assert.equal(row.focusSide, "radiant");
    assert.deepEqual(row.radiantFocus, [0]);
    assert.deepEqual(row.direFocus, []);
    assert.equal(row.result, "won");
    assert.equal(row.radiantHref, "/stats/teams/team-falcons?patchId=60");
    assert.equal(row.direHref, "/stats/teams/team-liquid?patchId=60");
    assert.equal(row.base.href, "/stats/matches/8412345678");
  });

  it("marks a player on the losing side", () => {
    const row = detailGameRow(game(), { kind: "player", profileId: "1C4D2C7F-6B8E-4A2F-8D3B-4E5F6A7B8C9D" }, scope);

    assert.equal(row.focusSide, "dire");
    assert.deepEqual(row.direFocus, [1]);
    assert.equal(row.result, "lost");
  });

  it("marks a team's side without a hero", () => {
    const row = detailGameRow(game(), { kind: "team", teamId: TEAM_LIQUID }, scope);

    assert.equal(row.focusSide, "dire");
    assert.deepEqual(row.direFocus, []);
    assert.equal(row.result, "lost");
    assert.equal(detailGameRow(game(), { kind: "team", teamId: TEAM_FALCONS.toUpperCase() }, scope).result, "won");
  });

  it("has no result without a winner, a side or a team slug", () => {
    assert.equal(detailGameRow(game({ winnerSide: null }), { kind: "team", teamId: TEAM_LIQUID }, scope).result, null);

    const antiMage = { hero: { id: "00000000-0000-4000-8000-000000000001", name: "Anti-Mage" }, player: null, slot: 2 };
    const mirror = game({ radiant: { players: [antiMage], score: 31, team: null } });
    const both = detailGameRow(mirror, { heroId: "00000000-0000-4000-8000-000000000001", kind: "hero" }, scope);
    assert.deepEqual(both.radiantFocus, [0]);
    assert.deepEqual(both.direFocus, [1]);
    assert.equal(both.focusSide, null, "a hero on both sides has no one side");
    assert.equal(both.result, null);

    const absent = detailGameRow(game(), { heroId: "00000000-0000-4000-8000-000000000002", kind: "hero" }, scope);
    assert.equal(absent.focusSide, null);
    assert.equal(absent.result, null);

    const noTeams = detailGameRow(
      game({ dire: { players: [], score: null, team: null }, radiant: { players: [], score: null, team: { id: "x", name: "No slug" } } }),
      { kind: "team", teamId: "x" },
      scope
    );
    assert.equal(noTeams.radiantHref, null);
    assert.equal(noTeams.direHref, null);
    assert.equal(noTeams.result, "won");
  });
});

describe("page titles", () => {
  it("names the page and sums it up", () => {
    const hero = mapHeroDetail(heroDetailJson());

    assert.equal(heroPageTitle(hero), "Anti-Mage · Hero stats · DotaOps");
    assert.equal(
      heroPageDescription(hero),
      "Anti-Mage in public Dota 2 tournament games: 44 games, 50.00% won, picked in 4.86% of games."
    );
    assert.equal(heroPageDescription({ ...hero, row: null }), "Anti-Mage in public Dota 2 tournament games.");
    assert.equal(playerPageTitle(mapPlayerDetail(playerDetailJson())), "Ame · Player stats · DotaOps");

    const team = mapTeamDetail(teamDetailJson());
    assert.equal(teamPageDescription(team), "Team Falcons in public Dota 2 tournament games: 60 games, 58.33% won.");
  });
});
