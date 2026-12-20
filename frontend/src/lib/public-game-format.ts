import type {
  GameAbilityRef,
  GameHeroRef,
  GameItemRef,
  GamePlayerRef,
  GameSeries,
  GameSide,
  GameTeamRef,
  PublicGame
} from "./public-game-data";
import { heroPagePath, playerPagePath, teamPagePath } from "./public-stats-paths.ts";
import { formatStatsDuration } from "./public-stats-table.ts";
import { formatDateTime } from "./utils.ts";

/**
 * Text of the public game page. Pure, so it is unit-tested directly. A `null` number is always an em dash, never 0.
 */

export const EM_DASH = "—";

/** U+2212, so a negative difference reads as "minus" and lines up with the plus sign. */
const MINUS = "−";

export function sideLabel(side: GameSide) {
  return side === "RADIANT" ? "Radiant" : "Dire";
}

/** The side of a player slot: below 128 is Radiant. */
export function sideOfSlot(slot: number): GameSide {
  return slot < 128 ? "RADIANT" : "DIRE";
}

export function teamLabel(team: GameTeamRef | null, side: GameSide) {
  return team?.name ?? sideLabel(side);
}

export function playerLabel(player: GamePlayerRef | null) {
  return player?.name ?? "Unlinked player";
}

export function heroLabel(hero: GameHeroRef | null) {
  return hero?.name ?? "Unknown hero";
}

/*
 * Links to the hero, player and team pages. A game page carries no scope, so they open on all public games. `null`
 * means no page (no team or slug, an unlinked player): the name is plain text.
 */

export function gameTeamHref(team: GameTeamRef | null) {
  return teamPagePath(team?.slug);
}

export function gameHeroHref(hero: GameHeroRef | null) {
  return heroPagePath(hero?.slug);
}

export function gamePlayerHref(player: GamePlayerRef | null) {
  return playerPagePath(player?.profileId);
}

/** Game time as m:ss; negative times (before the horn) as -0:30. */
export function formatGameClock(seconds: number | null) {
  if (seconds === null || !Number.isFinite(seconds)) {
    return EM_DASH;
  }

  const rounded = Math.round(seconds);
  return rounded < 0 ? `-${formatStatsDuration(-rounded)}` : formatStatsDuration(rounded);
}

/** A whole number with thousands separators. */
export function formatCount(value: number | null) {
  return value === null || !Number.isFinite(value) ? EM_DASH : Math.round(value).toLocaleString("en-US");
}

/** A number with a fixed number of decimals. */
export function formatDecimal(value: number | null, digits = 1) {
  return value === null || !Number.isFinite(value)
    ? EM_DASH
    : value.toLocaleString("en-US", { maximumFractionDigits: digits, minimumFractionDigits: digits });
}

/** A difference with its sign: +1,234, −1,234 or 0. */
export function formatSigned(value: number | null, digits = 0) {
  if (value === null || !Number.isFinite(value)) {
    return EM_DASH;
  }

  const factor = 10 ** digits;
  const rounded = Math.round(Math.abs(value) * factor) / factor;
  const body = rounded.toLocaleString("en-US", { maximumFractionDigits: digits, minimumFractionDigits: digits });

  if (rounded === 0) {
    return body;
  }

  return value > 0 ? `+${body}` : `${MINUS}${body}`;
}

/** A compact signed amount for chart axes: +12k, −3.5k, 0. */
export function formatCompactSigned(value: number) {
  if (value === 0) {
    return "0";
  }

  const abs = Math.abs(value);
  const precision = abs >= 10000 ? 0 : 1;
  const body = abs >= 1000 ? `${Number((abs / 1000).toFixed(precision))}k` : String(Math.round(abs));
  return `${value > 0 ? "+" : MINUS}${body}`;
}

/** A percentage, rounded to `digits`. */
export function formatPct(value: number | null, digits = 0) {
  return value === null || !Number.isFinite(value) ? EM_DASH : `${formatDecimal(value, digits)}%`;
}

/** A share from 0 to 1 as a percentage. */
export function formatShare(value: number | null) {
  return value === null || !Number.isFinite(value) ? EM_DASH : formatPct(value * 100);
}

/** Two numbers as `a/b` (K/D/A, LH/DN, GPM/XPM); each missing one is a dash. */
export function formatSlash(...values: Array<number | null>) {
  return values.map((value) => (value === null ? EM_DASH : String(Math.round(value)))).join("/");
}

/** The start time in UTC, for example "Sep 14, 2026, 15:02 UTC". */
export function formatGameDate(value: string | null) {
  return value ? formatDateTime(value) : EM_DASH;
}

/** Sign of a difference for coloring: green when positive, red when negative, none at zero or when missing. */
export function diffTone(value: number | null): "pos" | "neg" | null {
  if (value === null || !Number.isFinite(value) || value === 0) {
    return null;
  }

  return value > 0 ? "pos" : "neg";
}

const POSITION_NAMES: Record<number, string> = {
  1: "Carry",
  2: "Mid",
  3: "Offlane",
  4: "Soft support",
  5: "Hard support"
};

/** "Position 1 (carry), high confidence". */
export function positionTitle(position: number | null, confidence: string | null) {
  if (position === null) {
    return "Position unknown";
  }

  const name = POSITION_NAMES[position];
  const base = name ? `Position ${position} (${name.toLowerCase()})` : `Position ${position}`;
  return confidence ? `${base}, ${confidence} confidence` : base;
}

/** OpenDota's lane code: 1 bot, 2 mid, 3 top, 4 and 5 the jungles. */
export function laneCodeLabel(lane: number | null, isRoaming: boolean | null) {
  if (isRoaming) {
    return "Roaming";
  }

  switch (lane) {
    case 1:
      return "Bot";
    case 2:
      return "Mid";
    case 3:
      return "Top";
    case 4:
    case 5:
      return "Jungle";
    default:
      return EM_DASH;
  }
}

/** Words of a key or stage name: "group_stage" → "Group stage". */
export function humanize(value: string) {
  const words = value.replace(/[_-]+/g, " ").replace(/\s+/g, " ").trim();
  return words ? words.charAt(0).toUpperCase() + words.slice(1) : value;
}

function titleCase(value: string) {
  return value
    .split(" ")
    .map((word) => (word ? word.charAt(0).toUpperCase() + word.slice(1) : word))
    .join(" ");
}

/**
 * An item's name. Unknown ids and keys are "Unknown item"; recipes, which the catalog has without a name, are named
 * after their key ("Recipe: Black King Bar").
 */
export function itemLabel(item: GameItemRef | null) {
  if (!item) {
    return "Empty slot";
  }

  if (item.name) {
    return item.name;
  }

  if (item.key?.startsWith("recipe_") && item.key.length > "recipe_".length) {
    return `Recipe: ${titleCase(item.key.slice("recipe_".length).replace(/_/g, " "))}`;
  }

  return "Unknown item";
}

/** The tooltip of an item: its name, and its cost when known. */
export function itemTitle(item: GameItemRef | null) {
  if (!item) {
    return "Empty slot";
  }

  const label = itemLabel(item);
  return item.cost !== null && item.cost > 0 ? `${label} (${formatCount(item.cost)} gold)` : label;
}

export function abilityLabel(ability: GameAbilityRef | null) {
  return ability?.name ?? (ability?.isTalent ? "Unknown talent" : "Unknown ability");
}

/**
 * A building key as words: "npc_dota_badguys_tower1_top" → "Dire tier 1 top tower". Unknown keys come back
 * humanized.
 */
export function buildingLabel(key: string | null) {
  if (!key) {
    return null;
  }

  const match = /(goodguys|badguys)_(tower(\d)|melee_rax|range_rax|fort)(?:_(top|mid|bot))?/.exec(key);

  if (!match) {
    return humanize(key.replace(/^npc_dota_/, ""));
  }

  const owner = match[1] === "goodguys" ? "Radiant" : "Dire";
  const lane = match[4] ? ` ${match[4]}` : "";

  if (match[3]) {
    return `${owner} tier ${match[3]}${lane} tower`;
  }

  if (match[2] === "fort") {
    return `${owner} Ancient`;
  }

  return `${owner}${lane} ${match[2] === "melee_rax" ? "melee" : "ranged"} barracks`;
}

const OBJECTIVE_NAMES: Record<string, string> = {
  aegis: "Aegis",
  ancient: "Ancient",
  barracks: "Barracks",
  first_blood: "First blood",
  roshan: "Roshan",
  tormentor: "Tormentor",
  tower: "Tower"
};

export function objectiveLabel(objective: string) {
  return OBJECTIVE_NAMES[objective] ?? humanize(objective);
}

/** The stage of a series as words; the default stage "main" is left out. */
export function stageLabel(series: GameSeries | null) {
  if (!series?.stageName || series.stageName.toLowerCase() === "main") {
    return null;
  }

  return humanize(series.stageName);
}

export function roundLabel(series: GameSeries | null) {
  if (!series) {
    return null;
  }

  return series.roundName ?? (series.roundNumber !== null ? `Round ${series.roundNumber}` : null);
}

/** "Game 2 · BO3" names the format without implying all three games were played. */
export function gameOfSeriesLabel(game: Pick<PublicGame, "gameNumber" | "series">) {
  // A game outside a series (a player's own import) has no number worth showing.
  if (game.gameNumber === null || game.series === null) {
    return null;
  }

  const bestOf = game.series.bestOf;
  return bestOf !== null && bestOf > 1 ? `Game ${game.gameNumber} · BO${bestOf}` : `Game ${game.gameNumber}`;
}

/** The page title: "Team A vs Team B — game 2 · DotaOps". A game outside a series has no number. */
export function gamePageTitle(game: Pick<PublicGame, "dire" | "dotaMatchId" | "gameNumber" | "radiant" | "series">) {
  const matchup = `${teamLabel(game.radiant.team, "RADIANT")} vs ${teamLabel(game.dire.team, "DIRE")}`;
  const number = game.gameNumber !== null && game.series !== null ? ` — game ${game.gameNumber}` : "";
  return `${matchup}${number} · DotaOps`;
}

/** The page description: tournament, score and winner, for link previews. */
export function gamePageDescription(game: PublicGame) {
  const duration = game.durationSeconds !== null ? formatGameClock(game.durationSeconds) : null;
  let result = duration ? `Duration ${duration}` : null;
  if (game.winnerSide) {
    const team = game.winnerSide === "RADIANT" ? game.radiant.team : game.dire.team;
    const winner = teamLabel(team, game.winnerSide);
    result = duration ? `${winner} won in ${duration}` : `${winner} won`;
  }
  const parts = [
    game.tournament?.title ?? null,
    gameOfSeriesLabel(game),
    game.radiant.score !== null && game.dire.score !== null
      ? `Kill score ${game.radiant.score}–${game.dire.score}`
      : null,
    result
  ].filter((part): part is string => Boolean(part));

  return parts.length > 0 ? `${parts.join(" · ")}.` : `Dota 2 game ${game.dotaMatchId}.`;
}
