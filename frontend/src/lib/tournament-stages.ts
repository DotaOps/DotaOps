import type { BracketMatch } from "./tournament-bracket-data";
import type { GroupFormat, PublicTournamentGroup } from "./tournament-group-data";

/**
 * A tournament's stages as its page shows them: each stage in the order it was played, drawn the way it was played.
 * A stage whose matches belong to groups is a group stage (round robin, GSL or Swiss, from its groups' format); any
 * other stage is a bracket (single or double elimination, or separate knockout matches).
 */

export type StageKind = "bracket" | "groups";

export interface TournamentStage {
  /** The stage's groups in display order; empty for a bracket stage. */
  groups: PublicTournamentGroup[];
  kind: StageKind;
  /** The stage name as the API stores it, used to load the stage's bracket. */
  name: string;
}

export interface StageMatch {
  groupId: string | null;
  scheduledAt: string | null;
  stageName: string | null;
}

/** The stage the bracket tab opened on before stages had their own views. */
export const DEFAULT_STAGE_NAME = "Playoffs";

/** Matches without a stage are in the database's default stage. */
const UNNAMED_STAGE = "main";

function stageNameOf(match: StageMatch) {
  return match.stageName?.trim() || UNNAMED_STAGE;
}

/** A stage name for people: the database's default stage reads "Main stage". */
export function stageLabel(name: string) {
  return name === UNNAMED_STAGE ? "Main stage" : name;
}

/** The tournament's stages, by their first match (stages without a date go last, by name). */
export function tournamentStages(
  matches: readonly StageMatch[],
  groups: readonly PublicTournamentGroup[]
): TournamentStage[] {
  const knockoutGroups = new Set(groups.filter((group) => group.format === "knockout").map((group) => group.groupId.toLowerCase()));
  const byStage = new Map<string, { first: string | null; groupIds: Set<string> }>();
  for (const match of matches) {
    const name = stageNameOf(match);
    const stage = byStage.get(name) ?? { first: null, groupIds: new Set<string>() };
    if (match.scheduledAt && (!stage.first || match.scheduledAt < stage.first)) {
      stage.first = match.scheduledAt;
    }
    if (match.groupId && !knockoutGroups.has(match.groupId.toLowerCase())) {
      stage.groupIds.add(match.groupId.toLowerCase());
    }
    byStage.set(name, stage);
  }

  return [...byStage.entries()]
    .sort(([leftName, left], [rightName, right]) => {
      if (left.first && right.first && left.first !== right.first) {
        return left.first < right.first ? -1 : 1;
      }
      if (Boolean(left.first) !== Boolean(right.first)) {
        return left.first ? -1 : 1;
      }
      return leftName.localeCompare(rightName, undefined, { numeric: true });
    })
    .map(([name, stage]) => {
      const stageGroups = groups
        .filter((group) => stage.groupIds.has(group.groupId.toLowerCase()) || (stage.groupIds.size > 0 && group.stageName === name))
        .sort((left, right) => left.displayOrder - right.displayOrder);

      return { groups: stageGroups, kind: stage.groupIds.size > 0 ? "groups" : "bracket", name } satisfies TournamentStage;
    });
}

/**
 * The stages the bracket tab shows: none when no stage is a bracket, GSL or Swiss stage (round-robin groups alone have
 * the standings tab), and never the unnamed default stage of matches entered by hand, which is a schedule, not a
 * bracket.
 */
export function bracketTabStages(stages: readonly TournamentStage[]) {
  const shown = stages.filter((stage) => stage.kind === "groups" || stage.name !== UNNAMED_STAGE);
  const drawn = shown.some((stage) => stage.kind === "bracket" || stage.groups.some((group) => group.format !== "round_robin"));
  return drawn ? shown : [];
}

/** The stage the bracket tab opens on: the playoffs when there are any, otherwise the last stage. */
export function defaultStage(stages: readonly TournamentStage[]) {
  return stages.find((stage) => stage.name === DEFAULT_STAGE_NAME) ?? stages.at(-1) ?? null;
}

/** Use the actual playoff field. Replayed events include qualifiers, tiebreakers and variable cutoffs. */
export function playoffTeamIds(matches: readonly (StageMatch & {
  teamA: { id: string | null };
  teamB: { id: string | null };
})[]) {
  const ids = new Set<string>();
  for (const match of matches) {
    if (match.groupId || stageNameOf(match).toLowerCase() !== DEFAULT_STAGE_NAME.toLowerCase()) continue;
    if (match.teamA.id) ids.add(match.teamA.id.toLowerCase());
    if (match.teamB.id) ids.add(match.teamB.id.toLowerCase());
  }
  return ids;
}

/** Preserve the published running order within a stage and keep live series in the first page. */
export function scheduleSections<T extends StageMatch & { status: string }>(matches: readonly T[], limit: number) {
  const ordered = [...matches].sort((a, b) => Number(b.status === "live") - Number(a.status === "live"));
  const sections = new Map<string, T[]>();
  for (const match of ordered.slice(0, limit)) {
    const name = stageNameOf(match);
    const rows = sections.get(name);
    if (rows) rows.push(match);
    else sections.set(name, [match]);
  }
  return [...sections].map(([stage, rows]) => ({ stage, rows }));
}

/** The groups of a stage played in one format. */
export function groupsInFormat(stage: TournamentStage, format: GroupFormat) {
  return stage.groups.filter((group) => group.format === format);
}

/**
 * A match's round as the matches list shows it: the round name when it already names the group ("Group A, decider
 * match"), otherwise the group and the round.
 */
export function matchRoundLabel(match: { groupName: string | null; roundName: string | null; roundNumber: number }) {
  const round = match.roundName ?? `Round ${match.roundNumber || 1}`;
  if (!match.groupName || round.includes(match.groupName)) {
    return round;
  }

  return `${match.groupName} · ${round}`;
}

/** A round name inside its group's own box: "Group A, decider match" becomes "Decider match". */
export function roundNameInGroup(roundName: string | null, groupName: string) {
  if (!roundName) {
    return roundName;
  }

  for (const separator of [", ", " · "]) {
    if (roundName.startsWith(groupName + separator)) {
      const rest = roundName.slice(groupName.length + separator.length);
      return rest.charAt(0).toUpperCase() + rest.slice(1);
    }
  }

  return roundName;
}

/** The team that won a finished match: its winner, or for a match stored without one, the team with more games. */
function winnerOf(match: BracketMatch) {
  if (match.status !== "finished") {
    return null;
  }

  if (match.winnerTeamId) {
    return match.winnerTeamId;
  }

  if (match.scoreA === match.scoreB) {
    return null;
  }

  return (match.scoreA > match.scoreB ? match.slots[0]?.teamId : match.slots[1]?.teamId) ?? null;
}

/** Series won and lost so far in a Swiss stage. */
export interface SwissRecord {
  losses: number;
  wins: number;
}

export interface SwissPool {
  /** The record both teams had before the round, or `null` when they differ (a series missing from the data). */
  record: SwissRecord | null;
  matches: BracketMatch[];
}

export interface SwissRound {
  pools: SwissPool[];
  roundNumber: number;
}

/**
 * A Swiss stage by round, each round split into pools of teams with the same record before it (best record first),
 * the way Swiss pages draw it. Records come from the stage's own results.
 */
export function swissRounds(matches: readonly BracketMatch[]): SwissRound[] {
  const records = new Map<string, SwissRecord>();
  const recordOf = (teamId: string | null) => (teamId ? records.get(teamId) ?? { losses: 0, wins: 0 } : null);
  const roundNumbers = [...new Set(matches.map((match) => match.roundNumber))].sort((left, right) => left - right);

  return roundNumbers.map((roundNumber) => {
    const inRound = matches.filter((match) => match.roundNumber === roundNumber).sort(byStartThenId);
    const pools = poolsByRecord(inRound, recordOf);
    addResults(inRound, records);
    return { pools, roundNumber };
  });
}

/** Earlier start first; series that start together in the order of their ids. */
function byStartThenId(left: BracketMatch, right: BracketMatch) {
  return (left.scheduledAt ?? "").localeCompare(right.scheduledAt ?? "") || left.matchId.localeCompare(right.matchId);
}

/** The record two teams shared before a series, or `null` when the records differ or a team is unknown. */
function sharedRecord(teamA: SwissRecord | null, teamB: SwissRecord | null): SwissRecord | null {
  if (!teamA || !teamB) {
    return null;
  }

  return teamA.wins === teamB.wins && teamA.losses === teamB.losses ? { ...teamA } : null;
}

/** A round's series in pools of the record both teams had before it, best record first, mixed records last. */
function poolsByRecord(inRound: readonly BracketMatch[], recordOf: (teamId: string | null) => SwissRecord | null): SwissPool[] {
  const pools = new Map<string, SwissPool>();
  for (const match of inRound) {
    const record = sharedRecord(recordOf(match.slots[0]?.teamId ?? null), recordOf(match.slots[1]?.teamId ?? null));
    const key = record ? `${record.wins}-${record.losses}` : "other";
    const pool = pools.get(key) ?? { matches: [], record };
    pool.matches.push(match);
    pools.set(key, pool);
  }

  return [...pools.values()].sort(byRecord);
}

function byRecord(left: SwissPool, right: SwissPool) {
  if (left.record && right.record) {
    return right.record.wins - left.record.wins || left.record.losses - right.record.losses;
  }
  if (left.record) {
    return -1;
  }

  return right.record ? 1 : 0;
}

/** Adds a round's finished series to the teams' records. */
function addResults(inRound: readonly BracketMatch[], records: Map<string, SwissRecord>) {
  for (const match of inRound) {
    const winner = winnerOf(match);
    if (!winner) {
      continue;
    }
    for (const slot of match.slots.slice(0, 2)) {
      if (slot.teamId) {
        const record = records.get(slot.teamId) ?? { losses: 0, wins: 0 };
        records.set(slot.teamId, slot.teamId === winner ? { ...record, wins: record.wins + 1 } : { ...record, losses: record.losses + 1 });
      }
    }
  }
}

/**
 * A Swiss group's table ranks by record, the way the stage is decided: series won, then fewest series lost. The points
 * table's order (game difference, then game wins) breaks ties, and the ranks are counted again.
 */
export function swissStandings<T extends { matchLosses: number; matchWins: number; rank: number }>(rows: readonly T[]): T[] {
  return [...rows]
    .sort((left, right) => right.matchWins - left.matchWins || left.matchLosses - right.matchLosses || left.rank - right.rank)
    .map((row, index) => ({ ...row, rank: index + 1 }));
}

/**
 * A stage of single series of different kinds played side by side (BLAST's seeding and elimination matches) is one
 * bracket round with several names. It is drawn as one column per name, in the order the kinds started; any other
 * stage comes back as one part.
 */
export function bracketParts(matches: readonly BracketMatch[]): { matches: BracketMatch[]; roundName: string | null }[] {
  const ordered = [...matches].sort(byStartThenId);
  const names = [...new Set(ordered.map((match) => match.roundName))];
  if (new Set(ordered.map((match) => match.roundNumber)).size !== 1 || names.length < 2) {
    return [{ matches: [...matches], roundName: null }];
  }

  return names.map((roundName) => ({ matches: ordered.filter((match) => match.roundName === roundName), roundName }));
}
