import {
  getApi,
  getApiAuthenticated,
  postApiAuthenticated
} from "@/lib/api";
import { tournamentTeamVisual } from "@/lib/tournament-team-ref";

export type BracketSlotSourceType = "manual" | "seed" | "bye" | "winner" | "loser" | "tbd" | "unknown";
/** Where a match sits in a double-elimination stage; `null` for a single-elimination bracket. */
export type BracketSection = "upper" | "lower" | "grand_final" | "third_place";

export interface BracketSlot {
  isBye: boolean;
  label: string;
  /** The team's logo; `null` without a team or a logo. */
  logoUrl: string | null;
  seedNumber: number | null;
  slotNumber: number;
  sourceMatchId: string | null;
  sourceType: BracketSlotSourceType;
  state: "team" | "bye" | "source" | "tbd";
  teamId: string | null;
  teamName: string | null;
  /** The team's stats page slug; `null` without a team or a slug. */
  teamSlug: string | null;
}

export interface BracketMatch {
  bestOf: number;
  bracketPosition: number | null;
  bracketSection: BracketSection | null;
  /** The match's group in a group stage; `null` elsewhere. */
  groupId: string | null;
  matchCode: string;
  matchId: string;
  roundName: string | null;
  roundNumber: number;
  scheduledAt: string | null;
  scoreA: number;
  scoreB: number;
  slots: BracketSlot[];
  stageName: string | null;
  status: string;
  winnerTeamId: string | null;
  winnerTeamName: string | null;
}

export interface BracketRound {
  bracketSection: BracketSection | null;
  matches: BracketMatch[];
  roundName: string | null;
  roundNumber: number;
}

export interface TournamentBracket {
  bracketSize: number;
  bracketType: string;
  matches: BracketMatch[];
  rounds: BracketRound[];
  source: "public" | "organizer";
  stageName: string;
  tournamentId: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function text(value: unknown, fallback = "") {
  return typeof value === "string" ? value : fallback;
}

function nullableText(value: unknown) {
  return typeof value === "string" && value.length > 0 ? value : null;
}

function numberValue(value: unknown, fallback = 0) {
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

function nullableNumber(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function arrayPayload(value: unknown): unknown[] {
  if (Array.isArray(value)) {
    return value;
  }

  if (isRecord(value) && Array.isArray(value.content)) {
    return value.content;
  }

  if (isRecord(value) && Array.isArray(value.items)) {
    return value.items;
  }

  return [];
}

function normalizeSourceType(value: unknown): BracketSlotSourceType {
  const sourceType = text(value, "tbd").toLowerCase().replace(/_/g, "-");

  if (sourceType === "manual" || sourceType === "seed" || sourceType === "bye" || sourceType === "winner" || sourceType === "loser") {
    return sourceType;
  }

  if (sourceType === "tbd" || sourceType === "pending") {
    return "tbd";
  }

  return "unknown";
}

function normalizeSection(value: unknown): BracketSection | null {
  return value === "upper" || value === "lower" || value === "grand_final" || value === "third_place" ? value : null;
}

function shortMatchId(matchId: string | null) {
  return matchId ? matchId.slice(0, 8).toUpperCase() : "TBD";
}

function sourceLabel(sourceType: BracketSlotSourceType, sourceMatchId: string | null) {
  if (sourceType === "winner") {
    return `Winner of Match ${shortMatchId(sourceMatchId)}`;
  }

  if (sourceType === "loser") {
    return `Loser of Match ${shortMatchId(sourceMatchId)}`;
  }

  if (sourceType === "seed") {
    return "Seeded slot";
  }

  if (sourceType === "manual") {
    return "Manual slot";
  }

  return "Awaiting slot";
}

function mapSlot(value: unknown, fallbackSlotNumber: number): BracketSlot {
  if (!isRecord(value)) {
    return {
      isBye: false,
      label: "TBD",
      logoUrl: null,
      seedNumber: null,
      slotNumber: fallbackSlotNumber,
      sourceMatchId: null,
      sourceType: "tbd",
      state: "tbd",
      teamId: null,
      teamName: null,
      teamSlug: null
    };
  }

  const teamRecord = isRecord(value.team) ? value.team : null;
  const teamId = nullableText(value.teamId ?? teamRecord?.id);
  const teamName = nullableText(value.teamName ?? teamRecord?.name);
  const seedNumber = nullableNumber(value.seedNumber ?? teamRecord?.seedNumber);
  const sourceType = normalizeSourceType(value.sourceType);
  const sourceMatchId = nullableText(value.sourceMatchId);
  const isBye = value.bye === true || sourceType === "bye";
  let state: BracketSlot["state"] = "tbd";
  let label = "TBD";
  if (teamName) {
    state = "team";
    label = teamName;
  } else if (isBye) {
    state = "bye";
    label = "BYE";
  } else if (sourceType === "winner" || sourceType === "loser") {
    state = "source";
    label = sourceLabel(sourceType, sourceMatchId);
  }
  const visual = tournamentTeamVisual(teamName ? teamRecord : null);

  return {
    isBye,
    label,
    logoUrl: visual.logoUrl,
    seedNumber,
    slotNumber: numberValue(value.slotNumber ?? value.slot, fallbackSlotNumber),
    sourceMatchId,
    sourceType,
    state,
    teamId,
    teamName,
    teamSlug: visual.slug
  };
}

function fallbackTeamSlot(match: Record<string, unknown>, side: "A" | "B", slotNumber: number): BracketSlot {
  const team = isRecord(match[`team${side}`]) ? match[`team${side}`] as Record<string, unknown> : null;
  const teamId = nullableText(match[`team${side}Id`] ?? team?.id);
  const teamName = nullableText(match[`team${side}Name`] ?? team?.name);
  const visual = tournamentTeamVisual(teamName ? team : null);

  return {
    isBye: false,
    label: teamName ?? "TBD",
    logoUrl: visual.logoUrl,
    seedNumber: nullableNumber(team?.seedNumber),
    slotNumber,
    sourceMatchId: null,
    sourceType: teamName ? "manual" : "tbd",
    state: teamName ? "team" : "tbd",
    teamId,
    teamName,
    teamSlug: visual.slug
  };
}

function mapMatch(value: unknown): BracketMatch {
  if (!isRecord(value)) {
    throw new Error("Bracket API returned an unexpected match shape.");
  }

  const matchId = text(value.matchId ?? value.id);
  const roundNumber = numberValue(value.roundNumber, 1);
  const bracketPosition = nullableNumber(value.bracketPosition);
  const slots = arrayPayload(value.slots).map((slot, index) => mapSlot(slot, index + 1));
  const normalizedSlots = slots.length > 0
    ? slots
    : [fallbackTeamSlot(value, "A", 1), fallbackTeamSlot(value, "B", 2)];

  return {
    bestOf: numberValue(value.bestOf, 1),
    bracketPosition,
    bracketSection: normalizeSection(value.bracketSection),
    groupId: nullableText(value.groupId),
    matchCode: bracketPosition ? `R${roundNumber}-M${bracketPosition}` : `R${roundNumber}-${shortMatchId(matchId)}`,
    matchId,
    roundName: nullableText(value.roundName),
    roundNumber,
    scheduledAt: nullableText(value.scheduledAt),
    scoreA: numberValue(value.scoreA),
    scoreB: numberValue(value.scoreB),
    slots: normalizedSlots,
    stageName: nullableText(value.stageName),
    status: text(value.status, "pending"),
    winnerTeamId: nullableText(value.winnerTeamId),
    winnerTeamName: nullableText(value.winnerTeamName ?? (isRecord(value.winnerTeam) ? value.winnerTeam.name : null))
  };
}

function roundFromMatches(roundNumber: number, matches: BracketMatch[]): BracketRound {
  const sortedMatches = [...matches].sort((left, right) =>
    (left.bracketPosition ?? 9999) - (right.bracketPosition ?? 9999) || left.matchId.localeCompare(right.matchId)
  );

  return {
    bracketSection: sortedMatches[0]?.bracketSection ?? null,
    matches: sortedMatches,
    roundName: sortedMatches[0]?.roundName ?? null,
    roundNumber
  };
}

function roundsFromMatches(matches: BracketMatch[]) {
  const byRound = matches.reduce<Map<number, BracketMatch[]>>((accumulator, match) => {
    const rows = accumulator.get(match.roundNumber) ?? [];
    rows.push(match);
    accumulator.set(match.roundNumber, rows);
    return accumulator;
  }, new Map());

  return [...byRound.entries()]
    .sort(([left], [right]) => left - right)
    .map(([roundNumber, roundMatches]) => roundFromMatches(roundNumber, roundMatches));
}

function groupSourceLabel(source: BracketMatch, type: BracketSlotSourceType) {
  const round = source.roundName === "1st place" ? "upper final" : source.roundName;
  const position = source.bracketPosition && round !== "upper final" ? ` #${source.bracketPosition}` : "";
  return `${type === "loser" ? "Loser" : "Winner"} of ${round}${position}`;
}

/** Name the source round while a group match is waiting for one of its teams. */
function labelGroupSources(matches: BracketMatch[]) {
  const sources = new Map(matches.map((match) => [match.matchId, match]));
  for (const match of matches) {
    if (!match.groupId) continue;
    for (const slot of match.slots) {
      if (slot.teamId || !slot.sourceMatchId || (slot.sourceType !== "loser" && slot.sourceType !== "winner")) continue;
      const source = sources.get(slot.sourceMatchId);
      if (!source?.roundName || source.groupId !== match.groupId) continue;
      slot.label = groupSourceLabel(source, slot.sourceType);
    }
  }
}

function mapPublicBracket(value: unknown): TournamentBracket {
  if (!isRecord(value)) {
    throw new Error("Public bracket API returned an unexpected bracket shape.");
  }

  const rounds = arrayPayload(value.rounds).map((round) => {
    if (!isRecord(round)) {
      throw new Error("Public bracket API returned an unexpected round shape.");
    }

    const matches = arrayPayload(round.matches).map(mapMatch);

    return {
      bracketSection: normalizeSection(round.bracketSection) ?? matches[0]?.bracketSection ?? null,
      matches,
      roundName: nullableText(round.roundName) ?? matches[0]?.roundName ?? null,
      roundNumber: numberValue(round.roundNumber, matches[0]?.roundNumber ?? 1)
    };
  });

  const matches = rounds.flatMap((round) => round.matches);
  labelGroupSources(matches);

  return {
    bracketSize: numberValue(value.bracketSize),
    bracketType: text(value.bracketType, "single_elimination"),
    matches,
    rounds,
    source: "public",
    stageName: text(value.stageName, "Playoffs"),
    tournamentId: text(value.tournamentId)
  };
}

export function mapOrganizerBracket(value: unknown): TournamentBracket {
  if (!isRecord(value)) {
    throw new Error("Organizer bracket API returned an unexpected bracket shape.");
  }

  const matches = arrayPayload(value.matches).map(mapMatch);
  labelGroupSources(matches);

  return {
    bracketSize: numberValue(value.bracketSize),
    bracketType: text(value.bracketType, "single_elimination"),
    matches,
    rounds: roundsFromMatches(matches),
    source: "organizer",
    stageName: text(value.stageName, "Playoffs"),
    tournamentId: text(value.tournamentId)
  };
}

function stageQuery(stageName: string) {
  return `stageName=${encodeURIComponent(stageName)}`;
}

export async function getPublicTournamentBracket(
  tournamentId: string,
  stageName = "Playoffs"
) {
  return mapPublicBracket(
    await getApi<unknown>(`/public/tournaments/${tournamentId}/bracket?${stageQuery(stageName)}`)
  );
}

export async function getOrganizerTournamentBracket(
  tournamentId: string,
  stageName = "Playoffs"
) {
  return mapOrganizerBracket(
    await getApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/bracket?${stageQuery(stageName)}`)
  );
}

export async function generateOrganizerTournamentBracket(
  tournamentId: string,
  options: { stageName?: string; forceRegenerate?: boolean } = {}
) {
  return mapOrganizerBracket(
    await postApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/bracket/generate`, {
      forceRegenerate: options.forceRegenerate ?? false,
      stageName: options.stageName ?? "Playoffs"
    })
  );
}

export function resetOrganizerBracket(tournamentId: string, matches: readonly BracketMatch[]) {
  return postApiAuthenticated<number>(`/organizer/tournaments/${tournamentId}/bracket/reset`, {
    expectedMatchIds: matches.map((match) => match.matchId)
  });
}
