import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { fullGameJson, unparsedGameJson } from "./public-game-fixtures.ts";
import {
  buildingLabel,
  diffTone,
  formatCompactSigned,
  formatCount,
  formatGameClock,
  formatGameDate,
  formatPct,
  formatShare,
  formatSigned,
  formatSlash,
  gameHeroHref,
  gameOfSeriesLabel,
  gamePageDescription,
  gamePageTitle,
  gamePlayerHref,
  gameTeamHref,
  itemLabel,
  itemTitle,
  laneCodeLabel,
  playerLabel,
  positionTitle,
  roundLabel,
  stageLabel
} from "./public-game-format.ts";
import { mapPublicGame } from "./public-game-parse.ts";

describe("numbers", () => {
  it("shows null as an em dash, never 0", () => {
    assert.equal(formatCount(null), "—");
    assert.equal(formatSigned(null), "—");
    assert.equal(formatPct(null), "—");
    assert.equal(formatShare(null), "—");
    assert.equal(formatGameClock(null), "—");
    assert.equal(formatGameDate(null), "—");
    assert.equal(formatSlash(3, null, 7), "3/—/7");
  });

  it("formats counts and differences", () => {
    assert.equal(formatCount(24512.4), "24,512");
    assert.equal(formatCount(0), "0");
    assert.equal(formatSigned(1234), "+1,234");
    assert.equal(formatSigned(-128.1), "−128");
    assert.equal(formatSigned(-2.5, 1), "−2.5");
    assert.equal(formatSigned(0), "0");
    assert.equal(formatSigned(0.04, 1), "0.0");
    assert.equal(formatShare(0.6234), "62%");
    assert.equal(formatPct(78.5, 0), "79%");
  });

  it("formats axis labels compactly", () => {
    assert.equal(formatCompactSigned(0), "0");
    assert.equal(formatCompactSigned(5000), "+5k");
    assert.equal(formatCompactSigned(-2500), "−2.5k");
    assert.equal(formatCompactSigned(20000), "+20k");
    assert.equal(formatCompactSigned(-500), "−500");
  });

  it("colors only nonzero differences", () => {
    assert.equal(diffTone(4.75), "pos");
    assert.equal(diffTone(-2.5), "neg");
    assert.equal(diffTone(0), null);
    assert.equal(diffTone(null), null);
  });
});

describe("formatGameClock", () => {
  it("shows m:ss and negative times before the horn", () => {
    assert.equal(formatGameClock(2465), "41:05");
    assert.equal(formatGameClock(0), "0:00");
    assert.equal(formatGameClock(-30), "-0:30");
    assert.equal(formatGameClock(-89), "-1:29");
    assert.equal(formatGameClock(3725), "62:05");
    assert.equal(formatGameClock(-0.2), "0:00");
  });
});

describe("labels", () => {
  it("names an unlinked player", () => {
    assert.equal(playerLabel(null), "Unlinked player");
    assert.equal(playerLabel({ name: "Ana", profileId: "x" }), "Ana");
  });

  it("names items, recipes and unknown items", () => {
    assert.equal(itemLabel({ cost: 2250, id: 1, imageUrl: null, key: "blink", name: "Blink Dagger" }), "Blink Dagger");
    assert.equal(itemLabel({ cost: null, id: 9999, imageUrl: null, key: null, name: null }), "Unknown item");
    assert.equal(itemLabel({ cost: null, id: null, imageUrl: null, key: "some_new_item", name: null }), "Unknown item");
    assert.equal(
      itemLabel({ cost: null, id: 117, imageUrl: null, key: "recipe_black_king_bar", name: null }),
      "Recipe: Black King Bar"
    );
    assert.equal(itemLabel(null), "Empty slot");
    assert.equal(itemTitle({ cost: 2250, id: 1, imageUrl: null, key: "blink", name: "Blink Dagger" }), "Blink Dagger (2,250 gold)");
    assert.equal(itemTitle({ cost: 0, id: 42, imageUrl: null, key: "ward_observer", name: "Observer Ward" }), "Observer Ward");
  });

  it("names buildings", () => {
    assert.equal(buildingLabel("npc_dota_badguys_tower1_top"), "Dire tier 1 top tower");
    assert.equal(buildingLabel("npc_dota_goodguys_tower4"), "Radiant tier 4 tower");
    assert.equal(buildingLabel("npc_dota_badguys_melee_rax_bot"), "Dire bot melee barracks");
    assert.equal(buildingLabel("npc_dota_goodguys_range_rax_mid"), "Radiant mid ranged barracks");
    assert.equal(buildingLabel("npc_dota_badguys_fort"), "Dire Ancient");
    assert.equal(buildingLabel("npc_dota_something_else"), "Something else");
    assert.equal(buildingLabel(null), null);
  });

  it("names positions and lanes", () => {
    assert.equal(positionTitle(1, "high"), "Position 1 (carry), high confidence");
    assert.equal(positionTitle(null, null), "Position unknown");
    assert.equal(laneCodeLabel(3, false), "Top");
    assert.equal(laneCodeLabel(1, null), "Bot");
    assert.equal(laneCodeLabel(5, false), "Jungle");
    assert.equal(laneCodeLabel(3, true), "Roaming");
    assert.equal(laneCodeLabel(null, null), "—");
  });

  it("names the stage, round and game of the series", () => {
    const game = mapPublicGame(fullGameJson());

    assert.equal(stageLabel(game.series), "Playoffs");
    assert.equal(stageLabel({ ...game.series!, stageName: "main" }), null);
    assert.equal(roundLabel(game.series), "Grand final");
    assert.equal(roundLabel({ ...game.series!, roundName: null }), "Round 5");
    assert.equal(gameOfSeriesLabel(game), "Game 2 · BO3");
    assert.equal(gameOfSeriesLabel({ gameNumber: 1, series: { ...game.series!, bestOf: 1 } }), "Game 1");
    assert.equal(gameOfSeriesLabel({ gameNumber: null, series: game.series }), null);
    assert.equal(gameOfSeriesLabel({ gameNumber: 1, series: null }), null);
  });
});

describe("page title and description", () => {
  it("names both teams and the game number", () => {
    const game = mapPublicGame(fullGameJson());
    assert.equal(gamePageTitle(game), "Team Radiant vs Team Dire — game 2 · DotaOps");
  });

  it("falls back to the sides when a team is missing", () => {
    const json = unparsedGameJson();
    (json.radiant as Record<string, unknown>).team = null;
    const game = mapPublicGame(json);

    assert.equal(gamePageTitle(game), "Radiant vs Team Dire — game 2 · DotaOps");
  });

  it("leaves out the number of a game outside a series", () => {
    const game = mapPublicGame(fullGameJson());
    assert.equal(gamePageTitle({ ...game, series: null }), "Team Radiant vs Team Dire · DotaOps");
  });

  it("describes the result", () => {
    const game = mapPublicGame(fullGameJson());
    assert.equal(
      gamePageDescription(game),
      "The International 2026 · Game 2 · BO3 · Kill score 41–29 · Team Radiant won in 41:05."
    );
  });
});

describe("links to the hero, player and team pages", () => {
  it("are plain paths without a scope", () => {
    const game = mapPublicGame(fullGameJson());
    const carry = game.players.find((player) => player.slot === 0);

    assert.equal(gameTeamHref(game.radiant.team), "/stats/teams/team-radiant");
    assert.equal(gameTeamHref(game.dire.team), "/stats/teams/team-dire");
    assert.equal(gameHeroHref(carry?.hero ?? null), "/stats/heroes/anti-mage");
    assert.equal(gamePlayerHref(carry?.player ?? null), "/stats/players/10000000-0000-4000-8000-000000000000");
    assert.deepEqual(
      game.draft.map((entry) => gameHeroHref(entry.hero)),
      ["/stats/heroes/axe", null, "/stats/heroes/anti-mage", "/stats/heroes/juggernaut", "/stats/heroes/invoker"]
    );
  });

  it("are null without a page: an unlinked player, an unknown hero, a side without a team or slug", () => {
    const game = mapPublicGame(fullGameJson());
    const unlinked = game.players.find((player) => player.slot === 132);

    assert.equal(unlinked?.player, null);
    assert.equal(gamePlayerHref(unlinked?.player ?? null), null);
    assert.equal(gamePlayerHref({ name: "No profile", profileId: null }), null);
    assert.equal(gameHeroHref(null), null);
    assert.equal(gameHeroHref({ dotaHeroId: 1, iconUrl: null, id: null, imageUrl: null, name: "Anti-Mage", slug: null }), null);
    assert.equal(gameTeamHref(null), null);
    assert.equal(gameTeamHref({ id: null, logoUrl: null, name: "Team", slug: "Not A Slug", tag: null }), null);
  });
});
