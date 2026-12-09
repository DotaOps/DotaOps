/**
 * Test fixtures for the hero, player and team pages: the endpoints' `data` as the contract describes it
 * (docs/reference/public-analytics-api.md §15–19). Used only by the unit tests. Each function returns a fresh object, so a test
 * may change it.
 */

type Json = Record<string, unknown>;

export const TOURNAMENT_ID = "7f3c2a10-1b2c-4d3e-8f40-5a6b7c8d9e0f";
export const PROFILE_AME = "0b3c1b6e-5a7d-4f1e-9c2a-3d4e5f6a7b8c";
export const PROFILE_SKITER = "1c4d2c7f-6b8e-4a2f-8d3b-4e5f6a7b8c9d";
export const PROFILE_OLD = "2d5e3d80-7c9f-4b30-9e4c-5f6a7b8c9d0e";
export const TEAM_FALCONS = "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d";
export const TEAM_LIQUID = "b2c3d4e5-f6a7-4b8c-9d0e-1f2a3b4c5d6e";

export function heroRef(dotaHeroId: number, name: string, slug: string | null): Json {
  return {
    dotaHeroId,
    iconUrl: `https://cdn.example.test/heroes/${dotaHeroId}_icon.png`,
    id: `00000000-0000-4000-8000-${String(dotaHeroId).padStart(12, "0")}`,
    imageUrl: `https://cdn.example.test/heroes/${dotaHeroId}.png`,
    name,
    slug
  };
}

export function teamRef(id: string, name: string, tag: string | null, slug: string | null): Json {
  return { id, logoUrl: `https://cdn.example.test/teams/${slug ?? "none"}.png`, name, slug, tag };
}

const FALCONS = () => teamRef(TEAM_FALCONS.toUpperCase(), "Team Falcons", "FLCN", "team-falcons");
const LIQUID = () => teamRef(TEAM_LIQUID, "Team Liquid", "TL", "team-liquid");

/** A complete hero page: Anti-Mage over a season (§16). */
export function heroDetailJson(): Json {
  return {
    hero: {
      ...heroRef(1, "Anti-Mage", "anti-mage"),
      attackType: "Melee",
      primaryAttr: "agi",
      roles: ["Carry", "Escape", "Nuker"]
    },
    players: [
      {
        games: 9,
        kda: 5.2,
        avgGpm: 701.3,
        avgXpm: 733,
        losses: 3,
        player: { name: " Ame ", profileId: PROFILE_AME.toUpperCase() },
        team: FALCONS(),
        winRate: 66.67,
        wins: 6
      },
      {
        avgGpm: null,
        avgXpm: null,
        games: 3,
        kda: 2.5,
        losses: 2,
        player: { name: "Skiter", profileId: PROFILE_SKITER },
        team: null,
        winRate: 33.33,
        wins: 1
      }
    ],
    positions: [
      { avgGpm: 410.2, avgXpm: 500.1, games: 3, kda: 2.1, losses: 2, position: 3, winRate: 33.33, wins: 1 },
      { avgGpm: 690.5, avgXpm: 720.1, games: 38, kda: 4.1, losses: 18, position: 1, winRate: 52.63, wins: 20 }
    ],
    row: {
      avgAssists: 6.5,
      avgDeaths: 3.25,
      avgDenies: 8.1,
      avgGpm: 682.4,
      avgHealing: 0,
      avgHeroDamage: 24110.5,
      avgKills: 7.75,
      avgLastHits: 402.33,
      avgLevel: 24.9,
      avgNetWorth: 25840.12,
      avgTowerDamage: 6050.3,
      avgXpm: 711.2,
      banRate: 1.88,
      bans: 17,
      contestRate: 6.31,
      direGames: 20,
      direWinRate: 45,
      dotaHeroId: 1,
      games: 44,
      heroId: "00000000-0000-4000-8000-000000000001",
      iconUrl: "https://cdn.example.test/heroes/1_icon.png",
      imageUrl: "https://cdn.example.test/heroes/1.png",
      kda: 4.38,
      losses: 22,
      name: "Anti-Mage",
      pickRate: 4.86,
      radiantGames: 24,
      radiantWinRate: 54.17,
      slug: "anti-mage",
      winRate: 50,
      wins: 22
    },
    scope: { games: 905, gamesWithDraft: 903 },
    teams: [
      { bans: 5, losses: 3, picks: 7, team: FALCONS(), winRate: 57.14, wins: 4 },
      { bans: 9, losses: null, picks: 0, team: LIQUID(), winRate: null, wins: null }
    ],
    unassignedGames: 3
  };
}

/** A hero with no games in the scope: no row and empty lists (§15, "filters that leave nothing"). */
export function emptyHeroDetailJson(): Json {
  return {
    hero: { ...heroRef(129, "Mars", "mars"), attackType: "Melee", primaryAttr: "str", roles: [] },
    players: [],
    positions: [],
    row: null,
    scope: { games: 0, gamesWithDraft: 0 },
    teams: [],
    unassignedGames: 0
  };
}

/** A complete player page (§17), with games for two teams and some without a team. */
export function playerDetailJson(): Json {
  return {
    bio: "  Carry for Xtreme Gaming. 75 games across 6 events in 2026.  ",
    heroes: [
      { avgGpm: 650.2, avgXpm: 701.9, games: 12, hero: heroRef(1, "Anti-Mage", "anti-mage"), kda: 4.8, losses: 4, winRate: 66.67, wins: 8 },
      { avgGpm: null, avgXpm: null, games: 2, hero: heroRef(145, "Kez", null), kda: null, losses: 2, winRate: 0, wins: 0 }
    ],
    noTeamGames: 2,
    player: { name: "Ame", profileId: PROFILE_AME },
    positions: [{ games: 58, losses: 24, position: 2, winRate: 58.62, wins: 34 }],
    row: {
      avgAssists: 7.1,
      avgDeaths: 2.9,
      avgDenies: 9.4,
      avgGpm: 640.55,
      avgHealing: 120.5,
      avgHeroDamage: 28004.2,
      avgKills: 8.2,
      avgLastHits: 380.4,
      avgLevel: 25.3,
      avgNetWorth: 24011.8,
      avgTowerDamage: 3100.15,
      avgXpm: 690.12,
      games: 62,
      kda: 5.28,
      losses: 26,
      mostPlayedPosition: 2,
      name: "Ame",
      profileId: PROFILE_AME,
      teamId: TEAM_FALCONS,
      teamLogoUrl: "https://cdn.example.test/teams/team-falcons.png",
      teamName: "Team Falcons",
      teamSlug: "team-falcons",
      winRate: 58.06,
      wins: 36
    },
    scope: { games: 905, gamesWithDraft: 903 },
    teams: [
      {
        firstPlayedAt: "2026-03-01T12:00:00Z",
        games: 50,
        lastPlayedAt: "2026-11-29T21:23:00Z",
        losses: 20,
        team: FALCONS(),
        winRate: 60,
        wins: 30
      },
      { firstPlayedAt: null, games: 10, lastPlayedAt: null, losses: 6, team: LIQUID(), winRate: 40, wins: 4 }
    ],
    unassignedGames: 4
  };
}

/** A complete team page (§18) with the latest lineup, an earlier player and an unlinked hero. */
export function teamDetailJson(): Json {
  return {
    heroes: [
      { games: 14, hero: heroRef(1, "Anti-Mage", "anti-mage"), losses: 5, winRate: 64.29, wins: 9 },
      { games: 3, hero: heroRef(145, "Kez", null), losses: 1, winRate: 66.67, wins: 2 }
    ],
    opponentBans: [
      { bans: 17, hero: heroRef(129, "Mars", "mars") },
      { bans: null, hero: null }
    ],
    opponentPicks: [{ games: 11, hero: heroRef(14, "Pudge", "pudge"), losses: 6, winRate: 45.45, wins: 5 }],
    players: [
      {
        firstPlayedAt: "2026-03-01T12:00:00Z",
        games: 58,
        inLatestLineup: true,
        kda: 4.4,
        lastPlayedAt: "2026-11-29T21:23:00Z",
        losses: 24,
        mostPlayedPosition: 2,
        player: { name: "Ame", profileId: PROFILE_AME },
        winRate: 58.62,
        wins: 34
      },
      {
        firstPlayedAt: "2026-02-01T10:00:00Z",
        games: 4,
        inLatestLineup: false,
        kda: null,
        lastPlayedAt: "2026-02-20T18:00:00Z",
        losses: 3,
        mostPlayedPosition: null,
        player: { name: "Oldie", profileId: PROFILE_OLD },
        winRate: 25,
        wins: 1
      }
    ],
    row: {
      avgAssists: 60.5,
      avgDeaths: 22.1,
      avgDenies: 40.2,
      avgDurationLossesSeconds: 2302,
      avgDurationSeconds: 2190.5,
      avgDurationWinsSeconds: 2101,
      avgGpm: 2600.4,
      avgKills: 28.3,
      avgLastHits: 1100.75,
      avgXpm: 3000.1,
      games: 60,
      logoUrl: "https://cdn.example.test/teams/team-falcons.png",
      losses: 25,
      name: "Team Falcons",
      series: 25,
      seriesLosses: 8,
      seriesWins: 15,
      slug: "team-falcons",
      tag: "FLCN",
      teamId: TEAM_FALCONS,
      winRate: 58.33,
      wins: 35
    },
    scope: { games: 61, gamesWithDraft: 60 },
    team: FALCONS()
  };
}

/** A game of the list (§11) with the given heroes and players on Radiant and Dire. */
export function listGameJson(overrides: Json = {}): Json {
  return {
    dire: {
      players: [
        { hero: heroRef(14, "Pudge", "pudge"), player: null, slot: 128 },
        { hero: heroRef(1, "Anti-Mage", "anti-mage"), player: { name: "Other", profileId: PROFILE_SKITER }, slot: 129 }
      ],
      score: 22,
      team: LIQUID()
    },
    dotaMatchId: "8412345678",
    durationSeconds: 2345,
    gameNumber: 2,
    parsed: true,
    patch: { id: 60, name: "7.41" },
    radiant: {
      players: [
        { hero: heroRef(129, "Mars", "mars"), player: { name: "Ame", profileId: PROFILE_AME }, slot: 0 },
        { hero: heroRef(145, "Kez", null), player: null, slot: 1 }
      ],
      score: 31,
      team: FALCONS()
    },
    series: { bestOf: 3, id: "5d2f1a9c-0b3e-4c7d-8e6f-1a2b3c4d5e6f", roundName: "Final", roundNumber: 3, seriesNumber: 1, stageName: "main" },
    startedAt: "2026-09-14T15:02:11Z",
    tournament: { id: TOURNAMENT_ID, slug: "ti-2026", title: "The International 2026" },
    winnerSide: "RADIANT",
    ...overrides
  };
}
