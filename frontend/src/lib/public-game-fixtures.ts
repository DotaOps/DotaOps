/**
 * Test fixtures for the public game page: the endpoint's `data` as the contract describes it
 * (docs/reference/public-analytics-api.md sections 10, 12 and 20). Used only by the unit tests. Each function returns a fresh object,
 * so a test may change it.
 */

type Json = Record<string, unknown>;

const HEROES: Record<number, Json> = {
  1: hero(1, "Anti-Mage", "anti-mage"),
  5: hero(5, "Crystal Maiden", "crystal-maiden"),
  8: hero(8, "Juggernaut", "juggernaut"),
  14: hero(14, "Pudge", "pudge"),
  26: hero(26, "Lion", "lion"),
  74: hero(74, "Invoker", "invoker"),
  86: hero(86, "Rubick", "rubick"),
  96: hero(96, "Centaur Warrunner", "centaur-warrunner"),
  106: hero(106, "Ember Spirit", "ember-spirit"),
  129: hero(129, "Mars", "mars")
};

function hero(dotaHeroId: number, name: string, slug: string): Json {
  return {
    dotaHeroId,
    iconUrl: `https://cdn.example.test/heroes/${slug}_icon.png`,
    id: `00000000-0000-4000-8000-${String(dotaHeroId).padStart(12, "0")}`,
    imageUrl: `https://cdn.example.test/heroes/${slug}.png`,
    name,
    slug
  };
}

function item(id: number, key: string, name: string | null, cost: number | null): Json {
  return {
    cost,
    id,
    imageUrl: name ? `https://cdn.example.test/items/${key}.png` : null,
    key,
    name
  };
}

const BLINK = item(1, "blink", "Blink Dagger", 2250);
const BKB = item(116, "black_king_bar", "Black King Bar", 4050);
const BOOTS = item(29, "boots", "Boots of Speed", 500);
const TANGO = item(44, "tango", "Tango", 90);
const WARD = item(42, "ward_observer", "Observer Ward", 0);
const BATTLE_FURY = item(145, "bfury", "Battle Fury", 4100);
const MANTA = item(147, "manta", "Manta Style", 4650);
const NEUTRAL = item(1157, "pupils_gift", "Pupil's Gift", 0);
/** An id the item catalog does not know: the id is kept, everything else is `null`. */
const UNKNOWN_ITEM: Json = { cost: null, id: 9999, imageUrl: null, key: null, name: null };
/** A recipe: the catalog has the key but no name or picture. */
const BKB_RECIPE: Json = { cost: null, id: 117, imageUrl: null, key: "recipe_black_king_bar", name: null };

function ability(id: number, key: string, name: string | null, isTalent: boolean): Json {
  return {
    id,
    imageUrl: isTalent ? null : `https://cdn.example.test/abilities/${key}.png`,
    isTalent,
    key,
    name
  };
}

const SKILL_Q = ability(5003, "antimage_mana_break", "Mana Break", false);
const SKILL_W = ability(5004, "antimage_blink", "Blink", false);
const SKILL_E = ability(5005, "antimage_counterspell", "Counterspell", false);
const SKILL_R = ability(5006, "antimage_mana_void", "Mana Void", false);
const TALENT_10 = ability(6001, "special_bonus_strength_10", "+10 Strength", true);

function fullBuild(): Json {
  return {
    purchases: [
      { item: TANGO, timeSeconds: -89 },
      { item: WARD, timeSeconds: -30 },
      { item: BOOTS, timeSeconds: 182 },
      { item: BATTLE_FURY, timeSeconds: 845 },
      { item: { cost: null, id: null, imageUrl: null, key: "some_new_item", name: null }, timeSeconds: 900 },
      { item: BKB_RECIPE, timeSeconds: 1310 },
      { item: BKB, timeSeconds: 1310 },
      { item: MANTA, timeSeconds: 1500 }
    ],
    skillOrder: [
      { ability: SKILL_Q, level: 1 },
      { ability: SKILL_W, level: 2 },
      { ability: SKILL_Q, level: 3 },
      { ability: SKILL_E, level: 4 },
      { ability: SKILL_Q, level: 5 },
      { ability: SKILL_R, level: 6 },
      { ability: SKILL_Q, level: 7 },
      { ability: SKILL_W, level: 8 },
      { ability: SKILL_W, level: 9 },
      { ability: TALENT_10, level: 10 },
      { ability: { id: 7777, imageUrl: null, isTalent: null, key: null, name: null }, level: 11 }
    ]
  };
}

interface PlayerSpec {
  assists: number;
  deaths: number;
  dotaHeroId: number;
  kills: number;
  lane: number | null;
  name: string | null;
  position: number;
  slot: number;
}

const PLAYERS: PlayerSpec[] = [
  { assists: 8, deaths: 2, dotaHeroId: 1, kills: 12, lane: 1, name: "Carry One", position: 1, slot: 0 },
  { assists: 14, deaths: 4, dotaHeroId: 74, kills: 9, lane: 2, name: "Mid Two", position: 2, slot: 1 },
  { assists: 17, deaths: 6, dotaHeroId: 129, kills: 4, lane: 3, name: "Off Three", position: 3, slot: 2 },
  { assists: 21, deaths: 7, dotaHeroId: 86, kills: 3, lane: 3, name: "Soft Four", position: 4, slot: 3 },
  { assists: 19, deaths: 5, dotaHeroId: 5, kills: 1, lane: 1, name: "Hard Five", position: 5, slot: 4 },
  { assists: 5, deaths: 6, dotaHeroId: 8, kills: 7, lane: 3, name: "Dire Carry", position: 1, slot: 128 },
  { assists: 7, deaths: 8, dotaHeroId: 106, kills: 6, lane: 2, name: "Dire Mid", position: 2, slot: 129 },
  { assists: 9, deaths: 5, dotaHeroId: 96, kills: 3, lane: 1, name: "Dire Off", position: 3, slot: 130 },
  { assists: 10, deaths: 4, dotaHeroId: 14, kills: 4, lane: 5, name: "Dire Roam", position: 4, slot: 131 },
  // An unlinked player: no profile.
  { assists: 9, deaths: 6, dotaHeroId: 26, kills: 2, lane: 3, name: null, position: 5, slot: 132 }
];

function laneRole(position: PlayerSpec["position"]) {
  if (position === 2) return "mid";
  return position === 1 || position === 5 ? "safe" : "off";
}

function player(spec: PlayerSpec, index: number): Json {
  const radiant = spec.slot < 128;
  const items =
    spec.slot === 0
      ? {
          backpack: [TANGO, null, null],
          main: [BATTLE_FURY, MANTA, BKB, BOOTS, null, UNKNOWN_ITEM],
          neutral: NEUTRAL
        }
      : { backpack: [null, null, null], main: [BLINK, BOOTS, null, null, null, null], neutral: null };

  return {
    assists: spec.assists,
    build: fullBuild(),
    deaths: spec.deaths,
    denies: 5 + index,
    gpm: 400 + index * 20,
    healing: index === 3 ? 4200 : 0,
    hero: HEROES[spec.dotaHeroId],
    heroDamage: 10000 + index * 1500,
    isRoaming: spec.slot === 131,
    items,
    kills: spec.kills,
    lane: spec.lane,
    laneRole: laneRole(spec.position),
    laning: {
      deaths10: index % 3 === 0 ? 1 : 0,
      denies10: 3 + index,
      gold10: 3000 + index * 150,
      gold10VsHeroAvg: index % 2 === 0 ? 312.45 : -128.1,
      gold5: 1200 + index * 50,
      heroAvgGold10: 3100.5,
      heroAvgLastHits10: 42.25,
      kills10: index % 4 === 0 ? 1 : 0,
      laneEfficiencyPct: 55 + index * 3.5,
      lastHits10: 30 + index * 4,
      lastHits10VsHeroAvg: index % 2 === 0 ? 4.75 : -2.5,
      xp10: 3500 + index * 120
    },
    lastHits: 120 + index * 30,
    level: 20 + (index % 6),
    netWorth: 12000 + index * 1000,
    player: spec.name ? { name: spec.name, profileId: `10000000-0000-4000-8000-${String(index).padStart(12, "0")}` } : null,
    position: spec.position,
    positionConfidence: spec.slot === 131 ? "medium" : "high",
    side: radiant ? "RADIANT" : "DIRE",
    slot: spec.slot,
    teamId: radiant ? "20000000-0000-4000-8000-000000000001" : "20000000-0000-4000-8000-000000000002",
    towerDamage: 500 + index * 400,
    vision: {
      campsStacked: index % 3,
      firstbloodClaimed: spec.slot === 1,
      observersKilled: index % 2,
      observersPlaced: spec.position >= 4 ? 12 : 0,
      roshanKills: spec.slot === 0 ? 2 : 0,
      sentriesKilled: 1,
      sentriesPlaced: spec.position >= 4 ? 15 : 1,
      stunSeconds: 12.34 + index,
      teamfightParticipation: 0.6 + index * 0.02,
      towerKills: spec.slot === 2 ? 3 : 0
    },
    won: radiant
  };
}

function goldAdvantage() {
  // 41 minutes: Dire ahead early, Radiant ahead from minute 15.
  return Array.from({ length: 41 }, (_, minute) => (minute < 15 ? -minute * 120 : (minute - 15) * 600));
}

function xpAdvantage() {
  return Array.from({ length: 41 }, (_, minute) => (minute < 12 ? -minute * 80 : (minute - 12) * 450));
}

/**
 * Radiant's win chance for the 41 minutes above, with two decimals as the API rounds it (section 20). Made by a
 * stand-in logistic curve, not the real model: Dire is favored from minute 2 to 14, Radiant after.
 */
function winProbabilityLine() {
  return {
    modelVersion: "wp-2026-1",
    radiant: [
      50.75, 50.14, 49.52, 48.88, 48.23, 47.56, 46.88, 46.19, 45.48, 44.76, 44.03, 43.28, 44.65, 45.05, 45.44, 53.78,
      57.44, 61.1, 64.7, 68.21, 71.59, 74.79, 77.8, 80.59, 83.15, 85.46, 87.54, 89.39, 91.02, 92.44, 93.67, 94.72,
      95.62, 96.39, 97.03, 97.57, 98.02, 98.39, 98.7, 98.95, 99.15
    ]
  };
}

/** A parsed game with normalizer version 3: every section has data. */
export function fullGameJson(): Json {
  return {
    dire: {
      score: 29,
      team: {
        id: "20000000-0000-4000-8000-000000000002",
        logoUrl: "https://cdn.example.test/teams/dire.png",
        name: "Team Dire",
        slug: "team-dire",
        tag: "DIRE"
      }
    },
    dotaMatchId: "8412345678",
    draft: [
      { dotaHeroId: 2, hero: hero(2, "Axe", "axe"), isPick: false, order: 0, side: "RADIANT" },
      { dotaHeroId: 3, hero: null, isPick: false, order: 1, side: "DIRE" },
      { dotaHeroId: 1, hero: HEROES[1], isPick: true, order: 7, side: "RADIANT" },
      { dotaHeroId: 8, hero: HEROES[8], isPick: true, order: 8, side: "DIRE" },
      { dotaHeroId: 74, hero: HEROES[74], isPick: true, order: 9, side: "RADIANT" }
    ],
    durationSeconds: 2465,
    firstBloodSeconds: 83,
    gameNumber: 2,
    laning: {
      lanes: [
        {
          direGold10: 6600,
          direSlots: [128, 132],
          direXp10: 7400,
          goldDiff10: 300,
          lane: "TOP",
          radiantGold10: 6900,
          radiantSlots: [2, 3],
          radiantXp10: 7300,
          verdict: "EVEN",
          xpDiff10: -100
        },
        {
          direGold10: 3900,
          direSlots: [129],
          direXp10: 4300,
          goldDiff10: -750,
          lane: "MID",
          radiantGold10: 3150,
          radiantSlots: [1],
          radiantXp10: 3620,
          verdict: "DIRE",
          xpDiff10: -680
        },
        {
          direGold10: 3450,
          direSlots: [130],
          direXp10: 4100,
          goldDiff10: 3150,
          lane: "BOT",
          radiantGold10: 6600,
          radiantSlots: [0, 4],
          radiantXp10: 7100,
          verdict: null,
          xpDiff10: 3000
        }
      ],
      unlaned: [131]
    },
    objectives: [
      { building: null, objective: "first_blood", playerSlot: 1, side: "RADIANT", timeSeconds: 83 },
      { building: "npc_dota_badguys_tower1_top", objective: "tower", playerSlot: null, side: "RADIANT", timeSeconds: 610 },
      { building: "npc_dota_goodguys_tower1_mid", objective: "tower", playerSlot: null, side: "DIRE", timeSeconds: 640 },
      { building: null, objective: "roshan", playerSlot: null, side: "RADIANT", timeSeconds: 1250 },
      { building: null, objective: "aegis", playerSlot: 0, side: "RADIANT", timeSeconds: 1252 },
      { building: "npc_dota_badguys_melee_rax_bot", objective: "barracks", playerSlot: null, side: "RADIANT", timeSeconds: 2100 },
      { building: null, objective: "tormentor", playerSlot: null, side: null, timeSeconds: 1300 },
      { building: "npc_dota_badguys_fort", objective: "ancient", playerSlot: null, side: "RADIANT", timeSeconds: 2460 }
    ],
    parsed: true,
    patch: { id: 60, name: "7.41" },
    players: PLAYERS.map((spec, index) => player(spec, index)),
    radiant: {
      score: 41,
      team: {
        id: "20000000-0000-4000-8000-000000000001",
        logoUrl: null,
        name: "Team Radiant",
        slug: "team-radiant",
        tag: "RAD"
      }
    },
    series: {
      bestOf: 3,
      games: [
        { current: false, dotaMatchId: "8412340000", gameNumber: 1, winnerSide: "DIRE" },
        { current: true, dotaMatchId: "8412345678", gameNumber: 2, winnerSide: "RADIANT" },
        { current: false, dotaMatchId: null, gameNumber: 3, winnerSide: "RADIANT" }
      ],
      id: "30000000-0000-4000-8000-000000000001",
      roundName: "Grand final",
      roundNumber: 5,
      seriesNumber: 1,
      stageName: "playoffs"
    },
    startedAt: "2026-09-14T15:02:11Z",
    state: "FULL",
    timeline: {
      kills: [
        { killerSlot: 1, timeSeconds: 83, victimSlot: 129 },
        { killerSlot: 129, timeSeconds: 300, victimSlot: 1 },
        { killerSlot: 0, timeSeconds: 1240, victimSlot: 128 },
        { killerSlot: 2, timeSeconds: 1241, victimSlot: 130 },
        { killerSlot: 3, timeSeconds: 1242, victimSlot: 131 },
        { killerSlot: 128, timeSeconds: 1243, victimSlot: 4 },
        { killerSlot: 4, timeSeconds: 1244, victimSlot: null }
      ],
      radiantGoldAdv: goldAdvantage(),
      radiantXpAdv: xpAdvantage(),
      teamfights: [
        {
          deaths: 5,
          direGoldDelta: -2100,
          direXpDelta: -1800,
          endSeconds: 1260,
          lastDeathSeconds: 1244,
          radiantGoldDelta: 3400,
          radiantXpDelta: 2900,
          startSeconds: 1230
        }
      ],
      winProbability: winProbabilityLine()
    },
    tournament: { id: "40000000-0000-4000-8000-000000000001", slug: "ti-2026", title: "The International 2026" },
    winnerSide: "RADIANT"
  };
}

/** Parsed, but imported before normalizer version 3: no timeline, no builds, no kills and deaths at minute 10. */
export function partialGameJson(): Json {
  const game = fullGameJson();
  game.state = "PARTIAL";
  game.timeline = null;
  game.players = (game.players as Json[]).map((entry) => ({
    ...entry,
    build: null,
    laning: { ...(entry.laning as Json), deaths10: null, gold5: null, kills10: null }
  }));
  return game;
}

/** Not parsed: no advanced values, no laning, no draft. */
export function unparsedGameJson(): Json {
  const game = partialGameJson();
  game.parsed = false;
  game.laning = null;
  game.draft = [];
  game.firstBloodSeconds = null;
  game.players = (game.players as Json[]).map((entry) => ({
    ...entry,
    isRoaming: null,
    lane: null,
    laneRole: null,
    laning: Object.fromEntries(Object.keys(entry.laning as Json).map((key) => [key, null])),
    position: null,
    positionConfidence: null,
    vision: Object.fromEntries(Object.keys(entry.vision as Json).map((key) => [key, null]))
  }));
  return game;
}
