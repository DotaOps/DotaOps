import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { HeroStatsRow, TeamStatsRow } from "@/lib/public-stats-data";

import { averageGameSeconds, homepagePreviewCards } from "./homepage-preview.ts";

function hero(patch: Partial<HeroStatsRow> = {}): HeroStatsRow {
  return {
    avgAssists: null,
    avgDeaths: null,
    avgDenies: null,
    avgGpm: null,
    avgHealing: null,
    avgHeroDamage: null,
    avgKills: null,
    avgLastHits: null,
    avgLevel: null,
    avgNetWorth: null,
    avgTowerDamage: null,
    avgXpm: null,
    banRate: null,
    bans: null,
    contestRate: null,
    direGames: null,
    direWinRate: null,
    dotaHeroId: 123,
    games: 404,
    heroId: "8b564f46-8baa-40f4-84b7-c0b06582cd0b",
    iconUrl: "https://cdn.example/icons/hoodwink.png",
    imageUrl: "https://cdn.example/hoodwink.png",
    kda: null,
    losses: 220,
    name: "Hoodwink",
    pickRate: 44.64,
    radiantGames: null,
    radiantWinRate: null,
    slug: "hoodwink",
    winRate: 45.54,
    wins: 184,
    ...patch
  };
}

function team(patch: Partial<TeamStatsRow> = {}): TeamStatsRow {
  return {
    avgAssists: null,
    avgDeaths: null,
    avgDenies: null,
    avgDurationLossesSeconds: null,
    avgDurationSeconds: null,
    avgDurationWinsSeconds: null,
    avgGpm: null,
    avgKills: null,
    avgLastHits: null,
    avgXpm: null,
    games: 134,
    logoUrl: "https://cdn.example/spirit.png",
    losses: 48,
    name: "Team Spirit",
    series: 64,
    seriesLosses: 17,
    seriesWins: 39,
    slug: "team-spirit",
    tag: "TSpirit",
    teamId: "9f9e1a41-ff21-3f10-9a78-4de7f7022f99",
    winRate: 64.18,
    wins: 86,
    ...patch
  };
}

describe("average game length", () => {
  it("weights each tournament's average by its games", () => {
    assert.equal(
      averageGameSeconds([
        { avgDurationSeconds: 2000, gamesPlayed: 1 },
        { avgDurationSeconds: 3000, gamesPlayed: 3 }
      ]),
      2750
    );
  });

  it("skips tournaments without a length or games, and is null when none is left", () => {
    assert.equal(
      averageGameSeconds([
        { avgDurationSeconds: null, gamesPlayed: 40 },
        { avgDurationSeconds: 2400, gamesPlayed: 0 },
        { avgDurationSeconds: 2600, gamesPlayed: 10 }
      ]),
      2600
    );
    assert.equal(averageGameSeconds([{ avgDurationSeconds: null, gamesPlayed: 5 }]), null);
    assert.equal(averageGameSeconds([]), null);
  });
});

describe("home page preview cards", () => {
  it("shows the hero, the team and the game length as /stats does, linked to their pages", () => {
    const [heroCard, teamCard, durationCard] = homepagePreviewCards({
      analyzedGames: 905,
      averageGameSeconds: 2656,
      topHero: hero(),
      topTeam: team()
    });

    assert.deepEqual(heroCard, {
      href: "/stats/heroes/hoodwink",
      key: "hero",
      label: "Most played hero",
      media: { imageUrl: "https://cdn.example/hoodwink.png", kind: "hero", name: "Hoodwink" },
      note: null,
      stats: [
        { label: "Games", value: "404" },
        { label: "Win rate", value: "45.54%" },
        { label: "Pick rate", value: "44.64%" }
      ],
      title: "Hoodwink"
    });
    assert.equal(teamCard.href, "/stats/teams/team-spirit");
    assert.deepEqual(teamCard.media, { kind: "team", logoUrl: "https://cdn.example/spirit.png", name: "Team Spirit" });
    assert.deepEqual(teamCard.stats, [
      { label: "Games", value: "134" },
      { label: "Win rate", value: "64.18%" },
      { label: "Series", value: "39–17" }
    ]);
    assert.equal(durationCard.title, "44:16");
    assert.equal(durationCard.href, "/stats?tab=matches");
    assert.deepEqual(durationCard.stats, [{ label: "Games", value: "905" }]);
  });

  it("falls back to the icon, dashes and no link where values are missing", () => {
    const [heroCard, teamCard] = homepagePreviewCards({
      analyzedGames: null,
      averageGameSeconds: 2400,
      topHero: hero({ imageUrl: null, pickRate: null, slug: null }),
      topTeam: team({ seriesWins: null, slug: "Not A Slug" })
    });

    assert.deepEqual(heroCard.media, { imageUrl: "https://cdn.example/icons/hoodwink.png", kind: "hero", name: "Hoodwink" });
    assert.equal(heroCard.href, null);
    assert.equal(heroCard.stats[2]?.value, "—");
    assert.equal(teamCard.href, null);
    assert.equal(teamCard.stats[2]?.value, "—");
  });

  it("explains each empty card instead of showing zeros", () => {
    const cards = homepagePreviewCards({ analyzedGames: null, averageGameSeconds: null, topHero: null, topTeam: null });

    for (const card of cards) {
      assert.equal(card.title, "No data");
      assert.equal(card.href, null);
      assert.deepEqual(card.stats, []);
      assert.ok(card.note);
    }
  });
});
