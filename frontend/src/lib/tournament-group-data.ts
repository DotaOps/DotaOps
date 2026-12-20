import {
  deleteApiAuthenticated,
  getApi,
  getApiAuthenticated,
  postApiAuthenticated
} from "@/lib/api";
import { mapOrganizerBracket, type TournamentBracket } from "@/lib/tournament-bracket-data";

export interface PublicTournamentTeam {
  bannerUrl: string | null;
  id: string;
  logoUrl: string | null;
  manualPlayers: PublicTournamentManualPlayer[];
  name: string;
  seedNumber: number | null;
  slug: string | null;
  tag: string | null;
}

export interface PublicTournamentManualPlayer {
  displayName: string;
  id: string;
  nickname: string | null;
}

/**
 * How a group is played: every team against every other (`round_robin`), a GSL group of four as a small
 * double-elimination bracket (`gsl`), a Swiss pool (`swiss`) or a group bracket (`knockout`). A group that does not say is a round robin.
 */
export type GroupFormat = "round_robin" | "gsl" | "swiss" | "knockout";

export interface PublicTournamentGroup {
  displayOrder: number;
  format: GroupFormat;
  groupId: string;
  groupName: string;
  /** The stage the group belongs to; `null` for a group without one. */
  stageName: string | null;
  teams: PublicTournamentTeam[];
  tournamentId: string;
}

export interface TournamentGroup {
  createdAt: string | null;
  hasMatches: boolean;
  id: string;
  name: string;
  sortOrder: number;
  teams: TournamentGroupTeam[];
  tournamentId: string;
  updatedAt: string | null;
}

export interface TournamentGroupTeam {
  createdAt: string | null;
  groupId: string;
  id: string;
  registrationId: string | null;
  seedNumber: number | null;
  teamId: string;
  teamName: string;
  teamSlug: string | null;
  teamTag: string | null;
  tournamentId: string;
  updatedAt: string | null;
}

export interface GroupStanding {
  gameDiff: number;
  gameLosses: number;
  gameWins: number;
  groupId: string;
  groupName: string | null;
  matchDraws: number;
  matchLosses: number;
  matchWins: number;
  matchesPlayed: number;
  points: number;
  rank: number;
  teamId: string;
  teamName: string;
  tournamentId: string;
}

export interface PublicGroupsStandingsData {
  groups: PublicTournamentGroup[];
  standings: GroupStanding[];
}

export interface OrganizerGroupsData {
  brackets: TournamentBracket[];
  groups: TournamentGroup[];
  standings: GroupStanding[];
  revision: string;
  matches: number;
  finished: number;
  locked: boolean;
  playoffs: boolean;
}

export interface CreateTournamentGroupInput {
  name: string;
  sortOrder?: number | null;
}

export interface AddTeamToGroupInput {
  seedNumber?: number | null;
  teamId: string;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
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

function mapPublicTeam(value: unknown): PublicTournamentTeam {
  if (!isRecord(value)) {
    return {
      bannerUrl: null,
      id: "unknown-team",
      logoUrl: null,
      manualPlayers: [],
      name: "Unknown team",
      seedNumber: null,
      slug: null,
      tag: null
    };
  }

  return {
    bannerUrl: nullableText(value.bannerUrl),
    id: text(value.id, "unknown-team"),
    logoUrl: nullableText(value.logoUrl),
    manualPlayers: arrayPayload(value.manualPlayers)
      .filter(isRecord)
      .map((player) => ({
        displayName: text(player.displayName, "Manual player"),
        id: text(player.id),
        nickname: nullableText(player.nickname)
      })),
    name: text(value.name, "Unknown team"),
    seedNumber: nullableNumber(value.seedNumber),
    slug: nullableText(value.slug),
    tag: nullableText(value.tag)
  };
}

function mapPublicGroup(value: unknown): PublicTournamentGroup {
  if (!isRecord(value)) {
    throw new Error("Public tournament group API returned an unexpected group shape.");
  }

  return {
    displayOrder: numberValue(value.displayOrder ?? value.sortOrder, 0),
    format: value.format === "knockout" || value.format === "gsl" || value.format === "swiss" ? value.format : "round_robin",
    groupId: text(value.groupId ?? value.id),
    groupName: text(value.groupName ?? value.name, "Unnamed group"),
    stageName: nullableText(value.stageName),
    teams: arrayPayload(value.teams).map(mapPublicTeam),
    tournamentId: text(value.tournamentId)
  };
}

function mapOrganizerGroup(value: unknown, teams: TournamentGroupTeam[] = []): TournamentGroup {
  if (!isRecord(value) || typeof value.id !== "string") {
    throw new Error("Organizer tournament group API returned an unexpected group shape.");
  }

  return {
    createdAt: nullableText(value.createdAt),
    hasMatches: value.hasMatches === true,
    id: value.id,
    name: text(value.name, "Unnamed group"),
    sortOrder: numberValue(value.sortOrder, 0),
    teams,
    tournamentId: text(value.tournamentId),
    updatedAt: nullableText(value.updatedAt)
  };
}

function mapOrganizerGroupTeam(value: unknown): TournamentGroupTeam {
  if (!isRecord(value) || typeof value.id !== "string" || typeof value.teamId !== "string") {
    throw new Error("Organizer group team API returned an unexpected team assignment shape.");
  }

  return {
    createdAt: nullableText(value.createdAt),
    groupId: text(value.groupId),
    id: value.id,
    registrationId: nullableText(value.registrationId),
    seedNumber: nullableNumber(value.seedNumber),
    teamId: value.teamId,
    teamName: text(value.teamName, "Unknown team"),
    teamSlug: nullableText(value.teamSlug),
    teamTag: nullableText(value.teamTag),
    tournamentId: text(value.tournamentId),
    updatedAt: nullableText(value.updatedAt)
  };
}

function mapStanding(value: unknown): GroupStanding {
  if (!isRecord(value) || typeof value.teamId !== "string") {
    throw new Error("Group standings API returned an unexpected standing shape.");
  }

  return {
    gameDiff: numberValue(value.gameDiff),
    gameLosses: numberValue(value.gameLosses),
    gameWins: numberValue(value.gameWins),
    groupId: text(value.groupId),
    groupName: nullableText(value.groupName),
    matchDraws: numberValue(value.matchDraws),
    matchLosses: numberValue(value.matchLosses),
    matchWins: numberValue(value.matchWins),
    matchesPlayed: numberValue(value.matchesPlayed),
    points: numberValue(value.points),
    rank: numberValue(value.rank),
    teamId: value.teamId,
    teamName: text(value.teamName, "Unknown team"),
    tournamentId: text(value.tournamentId)
  };
}

function mapPublicGroups(value: unknown) {
  return arrayPayload(value).map(mapPublicGroup);
}

function mapOrganizerGroups(value: unknown) {
  return arrayPayload(value).map((item) => mapOrganizerGroup(item));
}

function mapOrganizerGroupTeams(value: unknown) {
  return arrayPayload(value).map(mapOrganizerGroupTeam);
}

function mapStandings(value: unknown) {
  return arrayPayload(value).map(mapStanding);
}

/**
 * The groups with their teams as the public tournament detail embeds them (`GET /public/tournaments/{idOrSlug}`), the
 * same shape as `GET /public/tournaments/{id}/groups`; the tournament page reads them from the detail (#168).
 */
export function mapPublicTournamentGroups(value: unknown): PublicTournamentGroup[] {
  return mapPublicGroups(value);
}

export async function getPublicTournamentStandings(tournamentId: string): Promise<GroupStanding[]> {
  return mapStandings(await getApi<unknown>(`/public/tournaments/${tournamentId}/standings`));
}

export async function listOrganizerTournamentGroups(tournamentId: string) {
  return mapOrganizerGroups(
    await getApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/groups`)
  );
}

export async function listOrganizerGroupTeams(groupId: string) {
  return mapOrganizerGroupTeams(
    await getApiAuthenticated<unknown>(`/organizer/tournament-groups/${groupId}/teams`)
  );
}

function mapStage(value: unknown): OrganizerGroupsData {
  if (!isRecord(value) || typeof value.revision !== "string") {
    throw new Error("The group stage could not be loaded.");
  }
  const teams = mapOrganizerGroupTeams(value.teams);
  return {
    revision: value.revision,
    brackets: Array.isArray(value.brackets) ? value.brackets.map(mapOrganizerBracket) : [],
    groups: mapOrganizerGroups(value.groups).map((group) => ({
      ...group, teams: teams.filter((team) => team.groupId === group.id)
    })),
    standings: mapStandings(value.standings),
    matches: numberValue(value.matches),
    finished: numberValue(value.finished),
    locked: value.locked === true,
    playoffs: value.playoffs === true
  };
}

export async function getOrganizerGroupsData(tournamentId: string) {
  return mapStage(await getApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/group-stage`));
}

export async function saveGroupStage(tournamentId: string, input: {
  expectedRevision: string;
  groups: { name: string; teamIds: string[] }[];
  generateMatches: boolean;
  replaceFixtures: boolean;
}) {
  return mapStage(await postApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/group-stage`, input));
}

export async function createOrganizerTournamentGroup(
  tournamentId: string,
  input: CreateTournamentGroupInput
) {
  return mapOrganizerGroup(
    await postApiAuthenticated<unknown>(`/organizer/tournaments/${tournamentId}/groups`, {
      name: input.name,
      sortOrder: input.sortOrder ?? null
    })
  );
}

export async function addTeamToOrganizerGroup(
  groupId: string,
  input: AddTeamToGroupInput
) {
  return mapOrganizerGroupTeam(
    await postApiAuthenticated<unknown>(`/organizer/tournament-groups/${groupId}/teams`, {
      seedNumber: input.seedNumber ?? null,
      teamId: input.teamId
    })
  );
}

export async function removeTeamFromOrganizerGroup(groupId: string, teamId: string) {
  await deleteApiAuthenticated<unknown>(`/organizer/tournament-groups/${groupId}/teams/${teamId}`);
}

export async function generateOrganizerGroupMatches(groupId: string) {
  return postApiAuthenticated<number>(`/organizer/tournament-groups/${groupId}/matches`, {});
}
