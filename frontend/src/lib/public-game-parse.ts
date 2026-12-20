import type {
  GameAbilityRef,
  GameDraftEntry,
  GameHeroRef,
  GameItemRef,
  GameKill,
  GameLane,
  GameLaneName,
  GameLaning,
  GameObjective,
  GamePlayer,
  GamePlayerBuild,
  GamePlayerItems,
  GamePlayerLaning,
  GamePlayerRef,
  GamePlayerVision,
  GameSeries,
  GameSeriesGame,
  GameSide,
  GameSideInfo,
  GameTeamRef,
  GameTeamfight,
  GameTimeline,
  GameWinProbability,
  PublicGame
} from "./public-game-data";

/**
 * Turns the game endpoint's `data` into a `PublicGame`. Pure and without value imports, so it is unit-tested directly.
 * Values of the wrong type become `null` (never 0); lists of the wrong type become empty lists.
 */

type Json = Record<string, unknown>;

/** Dota match ids are 1 to 20 digits (the endpoint answers 400 otherwise). */
export function isValidDotaMatchId(value: string) {
  return /^\d{1,20}$/.test(value);
}

function isRecord(value: unknown): value is Json {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function num(value: unknown) {
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : null;
  }

  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }

  return null;
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() !== "" ? value : null;
}

function bool(value: unknown) {
  return typeof value === "boolean" ? value : null;
}

/**
 * A boolean field named `isX`. Jackson can write a Java record's `boolean isX` component as `x`, so that spelling is
 * read too.
 */
function flag(value: Json, name: "isPick" | "isRoaming" | "isTalent") {
  const short = name.charAt(2).toLowerCase() + name.slice(3);
  return bool(value[name]) ?? bool(value[short]);
}

function records(value: unknown) {
  return Array.isArray(value) ? value.filter(isRecord) : [];
}

function side(value: unknown): GameSide | null {
  return value === "RADIANT" || value === "DIRE" ? value : null;
}

/** An id that may come as a number (Dota match ids are digits). */
function idText(value: unknown) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value >= 0) {
    return String(value);
  }

  return text(value);
}

/** A list of integers that is valid only as a whole: one bad entry makes it empty. */
function intList(value: unknown) {
  if (!Array.isArray(value)) {
    return [];
  }

  const list = value.map(num);
  return list.every((entry): entry is number => entry !== null) ? list : [];
}

function invalidResponse(): never {
  throw new Error("The game response was not in the expected format.");
}

function hero(value: unknown): GameHeroRef | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    dotaHeroId: num(value.dotaHeroId),
    iconUrl: text(value.iconUrl),
    id: text(value.id),
    imageUrl: text(value.imageUrl),
    name: text(value.name),
    slug: text(value.slug)
  };
}

function playerRef(value: unknown): GamePlayerRef | null {
  if (!isRecord(value)) {
    return null;
  }

  return { name: text(value.name), profileId: text(value.profileId) };
}

function team(value: unknown): GameTeamRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const mapped = {
    id: text(value.id),
    logoUrl: text(value.logoUrl),
    name: text(value.name),
    slug: text(value.slug),
    tag: text(value.tag)
  };

  // An empty object (`"team": {}`) is no team.
  return mapped.id || mapped.name ? mapped : null;
}

function sideInfo(value: unknown): GameSideInfo {
  const info = isRecord(value) ? value : {};
  return { score: num(info.score), team: team(info.team) };
}

function item(value: unknown): GameItemRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const mapped = {
    cost: num(value.cost),
    id: num(value.id),
    imageUrl: text(value.imageUrl),
    key: text(value.key),
    name: text(value.name)
  };

  // Id 0 or nothing at all is an empty slot.
  return (mapped.id === null || mapped.id === 0) && !mapped.key && !mapped.name ? null : mapped;
}

function ability(value: unknown): GameAbilityRef | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    id: num(value.id),
    imageUrl: text(value.imageUrl),
    isTalent: flag(value, "isTalent"),
    key: text(value.key),
    name: text(value.name)
  };
}

/** Exactly `length` slots: missing ones are empty, extra ones are dropped. */
function slots(value: unknown, length: number) {
  const list = Array.isArray(value) ? value : [];
  return Array.from({ length }, (_, index) => item(list[index]));
}

function items(value: unknown): GamePlayerItems | null {
  if (!isRecord(value)) {
    return null;
  }

  return { backpack: slots(value.backpack, 3), main: slots(value.main, 6), neutral: item(value.neutral) };
}

function vision(value: unknown): GamePlayerVision | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    campsStacked: num(value.campsStacked),
    firstbloodClaimed: bool(value.firstbloodClaimed),
    observersKilled: num(value.observersKilled),
    observersPlaced: num(value.observersPlaced),
    roshanKills: num(value.roshanKills),
    sentriesKilled: num(value.sentriesKilled),
    sentriesPlaced: num(value.sentriesPlaced),
    stunSeconds: num(value.stunSeconds),
    teamfightParticipation: num(value.teamfightParticipation),
    towerKills: num(value.towerKills)
  };
}

function playerLaning(value: unknown): GamePlayerLaning | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    deaths10: num(value.deaths10),
    denies10: num(value.denies10),
    gold10: num(value.gold10),
    gold10VsHeroAvg: num(value.gold10VsHeroAvg),
    gold5: num(value.gold5),
    heroAvgGold10: num(value.heroAvgGold10),
    heroAvgLastHits10: num(value.heroAvgLastHits10),
    kills10: num(value.kills10),
    laneEfficiencyPct: num(value.laneEfficiencyPct),
    lastHits10: num(value.lastHits10),
    lastHits10VsHeroAvg: num(value.lastHits10VsHeroAvg),
    xp10: num(value.xp10)
  };
}

function build(value: unknown): GamePlayerBuild | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    purchases: records(value.purchases).map((purchase) => ({
      item: item(purchase.item),
      timeSeconds: num(purchase.timeSeconds)
    })),
    skillOrder: records(value.skillOrder).map((skill) => ({ ability: ability(skill.ability), level: num(skill.level) }))
  };
}

function player(value: Json): GamePlayer | null {
  const slot = num(value.slot);

  if (slot === null) {
    return null;
  }

  return {
    assists: num(value.assists),
    build: build(value.build),
    deaths: num(value.deaths),
    denies: num(value.denies),
    gpm: num(value.gpm),
    healing: num(value.healing),
    hero: hero(value.hero),
    heroDamage: num(value.heroDamage),
    isRoaming: flag(value, "isRoaming"),
    items: items(value.items),
    kills: num(value.kills),
    lane: num(value.lane),
    laneRole: text(value.laneRole),
    laning: playerLaning(value.laning),
    lastHits: num(value.lastHits),
    level: num(value.level),
    netWorth: num(value.netWorth),
    player: playerRef(value.player),
    position: num(value.position),
    positionConfidence: text(value.positionConfidence),
    // The slot decides the side (below 128 is Radiant); the API's own field wins when it is valid.
    side: side(value.side) ?? (slot < 128 ? "RADIANT" : "DIRE"),
    slot,
    teamId: text(value.teamId),
    towerDamage: num(value.towerDamage),
    vision: vision(value.vision),
    won: bool(value.won),
    xpm: num(value.xpm)
  };
}

function draftEntry(value: Json): GameDraftEntry | null {
  const isPick = flag(value, "isPick");

  if (isPick === null) {
    return null;
  }

  return {
    dotaHeroId: num(value.dotaHeroId),
    hero: hero(value.hero),
    isPick,
    order: num(value.order),
    side: side(value.side)
  };
}

function objective(value: Json): GameObjective | null {
  const timeSeconds = num(value.timeSeconds);
  const name = text(value.objective);

  if (timeSeconds === null || !name) {
    return null;
  }

  return {
    building: text(value.building),
    objective: name,
    playerSlot: num(value.playerSlot),
    side: side(value.side),
    timeSeconds
  };
}

function kill(value: Json): GameKill | null {
  const timeSeconds = num(value.timeSeconds);

  return timeSeconds === null
    ? null
    : { killerSlot: num(value.killerSlot), timeSeconds, victimSlot: num(value.victimSlot) };
}

function teamfight(value: Json): GameTeamfight | null {
  const startSeconds = num(value.startSeconds);
  const endSeconds = num(value.endSeconds);

  if (startSeconds === null || endSeconds === null || endSeconds < startSeconds) {
    return null;
  }

  return {
    deaths: num(value.deaths),
    direGoldDelta: num(value.direGoldDelta),
    direXpDelta: num(value.direXpDelta),
    endSeconds,
    lastDeathSeconds: num(value.lastDeathSeconds),
    radiantGoldDelta: num(value.radiantGoldDelta),
    radiantXpDelta: num(value.radiantXpDelta),
    startSeconds
  };
}

/** A chance from 0 to 100; anything else is `null`. */
function chance(value: unknown) {
  const parsed = num(value);
  return parsed !== null && parsed >= 0 && parsed <= 100 ? parsed : null;
}

/**
 * The win probability line. A bad entry is `null` in its minute (the line has a gap there); without a model version,
 * without a list, or without a single usable value there is no line.
 */
function winProbability(value: unknown): GameWinProbability | null {
  if (!isRecord(value) || !Array.isArray(value.radiant)) {
    return null;
  }

  const modelVersion = text(value.modelVersion);
  const radiant = value.radiant.map(chance);

  if (!modelVersion || radiant.every((entry) => entry === null)) {
    return null;
  }

  return { modelVersion, radiant };
}

function timeline(value: unknown): GameTimeline | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    kills: records(value.kills).flatMap((entry) => kill(entry) ?? []),
    radiantGoldAdv: intList(value.radiantGoldAdv),
    radiantXpAdv: intList(value.radiantXpAdv),
    teamfights: records(value.teamfights).flatMap((entry) => teamfight(entry) ?? []),
    winProbability: winProbability(value.winProbability)
  };
}

function laneName(value: unknown): GameLaneName | null {
  return value === "TOP" || value === "MID" || value === "BOT" ? value : null;
}

function lane(value: Json): GameLane | null {
  const name = laneName(value.lane);

  if (!name) {
    return null;
  }

  const verdict = value.verdict;

  return {
    direGold10: num(value.direGold10),
    direSlots: intList(value.direSlots),
    direXp10: num(value.direXp10),
    goldDiff10: num(value.goldDiff10),
    lane: name,
    radiantGold10: num(value.radiantGold10),
    radiantSlots: intList(value.radiantSlots),
    radiantXp10: num(value.radiantXp10),
    verdict: verdict === "RADIANT" || verdict === "DIRE" || verdict === "EVEN" ? verdict : null,
    xpDiff10: num(value.xpDiff10)
  };
}

function laning(value: unknown): GameLaning | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    lanes: records(value.lanes).flatMap((entry) => lane(entry) ?? []),
    unlaned: intList(value.unlaned)
  };
}

function seriesGame(value: Json): GameSeriesGame {
  return {
    current: value.current === true,
    dotaMatchId: idText(value.dotaMatchId),
    gameNumber: num(value.gameNumber),
    winnerSide: side(value.winnerSide)
  };
}

function series(value: unknown): GameSeries | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    bestOf: num(value.bestOf),
    games: records(value.games).map(seriesGame),
    id: text(value.id),
    roundName: text(value.roundName),
    roundNumber: num(value.roundNumber),
    seriesNumber: num(value.seriesNumber),
    stageName: text(value.stageName)
  };
}

function byNumber<T>(list: T[], key: (entry: T) => number | null) {
  // Stable: entries without a number keep their place after the numbered ones.
  return list
    .map((entry, index) => ({ entry, index, value: key(entry) }))
    .sort((a, b) => (a.value ?? Infinity) - (b.value ?? Infinity) || a.index - b.index)
    .map(({ entry }) => entry);
}

/** The endpoint's `data` as a typed game; throws when it is not a game at all. */
export function mapPublicGame(value: unknown): PublicGame {
  if (!isRecord(value)) {
    invalidResponse();
  }

  const dotaMatchId = idText(value.dotaMatchId);

  if (!dotaMatchId) {
    invalidResponse();
  }

  const mappedTimeline = timeline(value.timeline);
  const fallbackState = mappedTimeline ? "FULL" : "PARTIAL";
  const patch = isRecord(value.patch) ? value.patch : null;
  const patchId = patch ? num(patch.id) : null;
  const tournament = isRecord(value.tournament) ? value.tournament : null;

  return {
    dire: sideInfo(value.dire),
    dotaMatchId,
    draft: byNumber(
      records(value.draft).flatMap((entry) => draftEntry(entry) ?? []),
      (entry) => entry.order
    ),
    durationSeconds: num(value.durationSeconds),
    firstBloodSeconds: num(value.firstBloodSeconds),
    gameNumber: num(value.gameNumber),
    laning: laning(value.laning),
    objectives: records(value.objectives).flatMap((entry) => objective(entry) ?? []),
    parsed: value.parsed === true,
    patch: patch && patchId !== null ? { id: patchId, name: text(patch.name) } : null,
    players: byNumber(
      records(value.players).flatMap((entry) => player(entry) ?? []),
      (entry) => entry.slot
    ),
    radiant: sideInfo(value.radiant),
    series: series(value.series),
    startedAt: text(value.startedAt),
    // Unknown states fall back to what the data shows: a game without a timeline is partial.
    state: value.state === "FULL" || value.state === "PARTIAL" ? value.state : fallbackState,
    timeline: mappedTimeline,
    tournament: tournament
      ? { id: text(tournament.id), slug: text(tournament.slug), title: text(tournament.title) }
      : null,
    winnerSide: side(value.winnerSide)
  };
}

/* Shared with the series panel's parser (public-series-parse.ts), which reads the same references. */
export {
  bool as parseBool,
  hero as parseHeroRef,
  isRecord as parseIsRecord,
  num as parseNum,
  playerRef as parsePlayerRef,
  records as parseRecords,
  team as parseTeamRef,
  text as parseText
};
