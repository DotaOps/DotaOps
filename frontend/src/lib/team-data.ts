import {
  deleteApiAuthenticated,
  getAccessToken,
  getApi,
  getApiAuthenticated,
  patchApiAuthenticated,
  postApiAuthenticated
} from "@/lib/api";
import { getCurrentUserProfile, type CurrentUserProfile } from "@/lib/auth";
import { uploadImageWithSignedUrl } from "@/lib/signed-upload";
import { signedUploadDeps } from "@/lib/signed-upload-client";
import {
  manualPlayerCreatePayload,
  type ManualPlayerInput,
  type ManualPlayerPayload
} from "@/lib/team-manual-players";
import type { TeamSettingsPatch } from "@/lib/team-settings";
import {
  mergeRosterHeroes,
  type BackendRosterHeroMetricsResponse,
  type RosterHeroMetrics
} from "@/lib/team-roster-heroes";

export type { RosterHeroMetrics } from "@/lib/team-roster-heroes";

export type TeamMemberRole =
  | "carry"
  | "mid"
  | "offlane"
  | "support"
  | "hard_support"
  | "roamer"
  | "coach"
  | "substitute";

export type TeamInvitationStatus =
  | "pending"
  | "accepted"
  | "declined"
  | "cancelled"
  | "expired";

export type TeamJoinRequestStatus = "pending" | "accepted" | "declined" | "cancelled";

export interface TeamSummary {
  bannerUrl: string | null;
  captainNickname: string | null;
  captainProfileId: string | null;
  description: string | null;
  id: string;
  logoUrl: string | null;
  manualPlayers: TeamManualPlayer[];
  name: string;
  region: string | null;
  slug: string;
  tag: string | null;
}

export interface TeamManualPlayer {
  createdAt: string | null;
  displayName: string;
  id: string;
  nickname: string | null;
  note: string | null;
  role: TeamMemberRole | null;
  teamId: string;
  updatedAt: string | null;
}

export interface TeamMember {
  active: boolean;
  avatarUrl: string | null;
  displayName: string | null;
  id: string;
  joinedAt: string | null;
  leftAt: string | null;
  nickname: string;
  profileId: string;
  role: TeamMemberRole;
  teamOwner: boolean;
  teamId: string;
  updatedAt: string | null;
}

export interface TeamInvitation {
  acceptedAt: string | null;
  createdAt: string | null;
  expiresAt: string | null;
  id: string;
  inviteeEmail: string | null;
  inviteeNickname: string | null;
  inviteeProfileId: string | null;
  inviterNickname: string | null;
  proposedRole: TeamMemberRole;
  status: TeamInvitationStatus;
  teamId: string;
  teamName: string | null;
  teamSlug: string | null;
  updatedAt: string | null;
}

export interface TournamentRegistration {
  checkedInAt: string | null;
  contactEmail: string | null;
  createdAt: string | null;
  id: string;
  status: string;
  teamId: string;
  tournamentId: string;
  tournamentSlug: string | null;
  tournamentTitle: string | null;
}

export interface TeamJoinRequest {
  createdAt: string | null;
  id: string;
  message: string | null;
  requesterDisplayName: string | null;
  requesterProfileId: string;
  resolvedAt: string | null;
  resolvedByDisplayName: string | null;
  resolvedByProfileId: string | null;
  status: TeamJoinRequestStatus;
  teamId: string;
  teamName: string;
  teamSlug: string;
  updatedAt: string | null;
}

export interface RosterProfileStats {
  avgAssists: number;
  avgDeaths: number;
  avgKills: number;
  gamesPlayed: number;
  kda: number;
  losses: number;
  winRate: number;
  wins: number;
}

export interface RosterMatchHistory {
  [key: string]: unknown;
}

export interface TeamRosterProfile {
  avatarUrl: string | null;
  displayName: string | null;
  joinedAt: string | null;
  mostPlayedHeroes: RosterHeroMetrics[];
  nickname: string;
  profileId: string;
  recentMatches: RosterMatchHistory[];
  role: TeamMemberRole;
  stats: RosterProfileStats;
  teamOwner: boolean;
}

export interface DisbandTeamResponse {
  disbandedAt: string | null;
  status: string;
  teamId: string;
}

export interface TeamManagementViewModel {
  activeEvents: TournamentRegistration[];
  availableTeams: TeamSummary[];
  canCreateTeam: boolean;
  canDisbandTeam: boolean;
  canInvitePlayers: boolean;
  canLeaveTeam: boolean;
  canManageTeam: boolean;
  canManageRoster: boolean;
  canRequestTeamMembership: boolean;
  canTransferOwnership: boolean;
  canViewAnalytics: boolean;
  capacity: number | null;
  currentProfile: CurrentUserProfile;
  currentUserTeamRole: string | null;
  dataSource: "api";
  incomingInvitations: TeamInvitation[];
  isCaptain: boolean;
  isTeamOwner: boolean;
  manualPlayers: TeamManualPlayer[];
  members: TeamMember[];
  isFull: boolean | null;
  outgoingJoinRequests: TeamJoinRequest[];
  outgoingInvitations: TeamInvitation[];
  participantsCount: number | null;
  protectedDataError: string | null;
  slotsFilled: number | null;
  slotsRemaining: number | null;
  team: TeamSummary | null;
  teamJoinRequests: TeamJoinRequest[];
  teamResolution: string;
}

export interface TeamInvitationInput {
  invitee: string;
  proposedRole: TeamMemberRole;
}

export interface CreateTeamInput {
  description?: string;
  name: string;
  region?: string;
  slug?: string;
  tag?: string;
}

interface BackendTeamResponse {
  bannerUrl?: string | null;
  captainNickname?: string | null;
  captainProfileId?: string | null;
  description?: string | null;
  id: string;
  logoUrl?: string | null;
  manualPlayers?: BackendTeamManualPlayerResponse[] | null;
  name: string;
  region?: string | null;
  slug: string;
  tag?: string | null;
}

interface BackendTeamManualPlayerResponse {
  createdAt?: string | null;
  displayName: string;
  id: string;
  nickname?: string | null;
  note?: string | null;
  role?: TeamMemberRole | null;
  teamId: string;
  updatedAt?: string | null;
}

interface BackendTeamMemberResponse {
  active: boolean;
  avatarUrl?: string | null;
  displayName?: string | null;
  id: string;
  joinedAt?: string | null;
  leftAt?: string | null;
  nickname: string;
  profileId: string;
  role: TeamMemberRole;
  teamOwner?: boolean | null;
  teamId: string;
  updatedAt?: string | null;
}

interface BackendCurrentTeamResponse {
  canCreateTeam?: boolean;
  canDisbandTeam?: boolean;
  canInvitePlayers?: boolean;
  canLeaveTeam?: boolean;
  canManageTeam?: boolean;
  canManageRoster?: boolean;
  canTransferOwnership?: boolean;
  canViewAnalytics?: boolean;
  capacity?: number | null;
  captain?: boolean;
  currentUserTeamRole?: string | null;
  isFull?: boolean | null;
  isTeamOwner?: boolean;
  manualPlayers?: BackendTeamManualPlayerResponse[] | null;
  members?: BackendTeamMemberResponse[] | null;
  participantsCount?: number | null;
  slotsFilled?: number | null;
  slotsRemaining?: number | null;
  team?: BackendTeamResponse | null;
  teamResolution?: string | null;
}

interface BackendTeamJoinRequestResponse {
  createdAt?: string | null;
  id: string;
  message?: string | null;
  requesterDisplayName?: string | null;
  requesterProfileId: string;
  resolvedAt?: string | null;
  resolvedByDisplayName?: string | null;
  resolvedByProfileId?: string | null;
  status: TeamJoinRequestStatus;
  teamId: string;
  teamName: string;
  teamSlug: string;
  updatedAt?: string | null;
}

interface BackendRosterProfileStatsResponse {
  avgAssists?: number | null;
  avgDeaths?: number | null;
  avgKills?: number | null;
  gamesPlayed?: number | null;
  kda?: number | null;
  losses?: number | null;
  winRate?: number | null;
  wins?: number | null;
}

interface BackendTeamRosterProfileResponse {
  avatarUrl?: string | null;
  displayName?: string | null;
  joinedAt?: string | null;
  mostPlayedHeroes?: BackendRosterHeroMetricsResponse[] | null;
  nickname: string;
  profileId: string;
  recentMatches?: RosterMatchHistory[] | null;
  role: TeamMemberRole;
  stats?: BackendRosterProfileStatsResponse | null;
  teamOwner?: boolean | null;
}

interface BackendDisbandTeamResponse {
  disbandedAt?: string | null;
  status: string;
  teamId: string;
}

interface BackendTeamInvitationResponse {
  acceptedAt?: string | null;
  createdAt?: string | null;
  expiresAt?: string | null;
  id: string;
  inviteeEmail?: string | null;
  inviteeNickname?: string | null;
  inviteeProfileId?: string | null;
  inviterNickname?: string | null;
  proposedRole?: TeamMemberRole | null;
  status: TeamInvitationStatus;
  teamId: string;
  teamName?: string | null;
  teamSlug?: string | null;
  updatedAt?: string | null;
}

interface BackendTournamentRegistrationResponse {
  checkedInAt?: string | null;
  contactEmail?: string | null;
  createdAt?: string | null;
  id: string;
  status: string;
  teamId: string;
  tournamentId: string;
  tournamentSlug?: string | null;
  tournamentTitle?: string | null;
}

interface BackendTeamPageResponse {
  content?: BackendTeamResponse[];
  data?: BackendTeamResponse[] | BackendTeamPageResponse | null;
  items?: BackendTeamResponse[];
}

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;


function asTeam(response: BackendTeamResponse): TeamSummary {
  return {
    bannerUrl: response.bannerUrl ?? null,
    captainNickname: response.captainNickname ?? null,
    captainProfileId: response.captainProfileId ?? null,
    description: response.description ?? null,
    id: response.id,
    logoUrl: response.logoUrl ?? null,
    manualPlayers: (response.manualPlayers ?? []).map(asManualPlayer),
    name: response.name,
    region: response.region ?? null,
    slug: response.slug,
    tag: response.tag ?? null
  };
}

function asManualPlayer(response: BackendTeamManualPlayerResponse): TeamManualPlayer {
  return {
    createdAt: response.createdAt ?? null,
    displayName: response.displayName,
    id: response.id,
    nickname: response.nickname ?? null,
    note: response.note ?? null,
    role: response.role ?? null,
    teamId: response.teamId,
    updatedAt: response.updatedAt ?? null
  };
}

function asMember(response: BackendTeamMemberResponse): TeamMember {
  return {
    active: response.active,
    avatarUrl: response.avatarUrl ?? null,
    displayName: response.displayName ?? null,
    id: response.id,
    joinedAt: response.joinedAt ?? null,
    leftAt: response.leftAt ?? null,
    nickname: response.nickname,
    profileId: response.profileId,
    role: response.role,
    teamOwner: Boolean(response.teamOwner),
    teamId: response.teamId,
    updatedAt: response.updatedAt ?? null
  };
}

function optionalNonNegativeInteger(value: number | null | undefined) {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 ? value : null;
}

function optionalNumber(value: number | null | undefined) {
  return typeof value === "number" && Number.isFinite(value) ? value : 0;
}

function asInvitation(response: BackendTeamInvitationResponse): TeamInvitation {
  return {
    acceptedAt: response.acceptedAt ?? null,
    createdAt: response.createdAt ?? null,
    expiresAt: response.expiresAt ?? null,
    id: response.id,
    inviteeEmail: response.inviteeEmail ?? null,
    inviteeNickname: response.inviteeNickname ?? null,
    inviteeProfileId: response.inviteeProfileId ?? null,
    inviterNickname: response.inviterNickname ?? null,
    proposedRole: response.proposedRole ?? "support",
    status: response.status,
    teamId: response.teamId,
    teamName: response.teamName ?? null,
    teamSlug: response.teamSlug ?? null,
    updatedAt: response.updatedAt ?? null
  };
}

function asJoinRequest(response: BackendTeamJoinRequestResponse): TeamJoinRequest {
  return {
    createdAt: response.createdAt ?? null,
    id: response.id,
    message: response.message ?? null,
    requesterDisplayName: response.requesterDisplayName ?? null,
    requesterProfileId: response.requesterProfileId,
    resolvedAt: response.resolvedAt ?? null,
    resolvedByDisplayName: response.resolvedByDisplayName ?? null,
    resolvedByProfileId: response.resolvedByProfileId ?? null,
    status: response.status,
    teamId: response.teamId,
    teamName: response.teamName,
    teamSlug: response.teamSlug,
    updatedAt: response.updatedAt ?? null
  };
}

function asRosterProfile(response: BackendTeamRosterProfileResponse): TeamRosterProfile {
  const stats = response.stats ?? {};

  return {
    avatarUrl: response.avatarUrl ?? null,
    displayName: response.displayName ?? null,
    joinedAt: response.joinedAt ?? null,
    mostPlayedHeroes: mergeRosterHeroes(response.mostPlayedHeroes),
    nickname: response.nickname,
    profileId: response.profileId,
    recentMatches: response.recentMatches ?? [],
    role: response.role,
    stats: {
      avgAssists: optionalNumber(stats.avgAssists),
      avgDeaths: optionalNumber(stats.avgDeaths),
      avgKills: optionalNumber(stats.avgKills),
      gamesPlayed: optionalNumber(stats.gamesPlayed),
      kda: optionalNumber(stats.kda),
      losses: optionalNumber(stats.losses),
      winRate: optionalNumber(stats.winRate),
      wins: optionalNumber(stats.wins)
    },
    teamOwner: Boolean(response.teamOwner)
  };
}

function asDisbandResponse(response: BackendDisbandTeamResponse): DisbandTeamResponse {
  return {
    disbandedAt: response.disbandedAt ?? null,
    status: response.status,
    teamId: response.teamId
  };
}

function asRegistration(response: BackendTournamentRegistrationResponse): TournamentRegistration {
  return {
    checkedInAt: response.checkedInAt ?? null,
    contactEmail: response.contactEmail ?? null,
    createdAt: response.createdAt ?? null,
    id: response.id,
    status: response.status,
    teamId: response.teamId,
    tournamentId: response.tournamentId,
    tournamentSlug: response.tournamentSlug ?? null,
    tournamentTitle: response.tournamentTitle ?? null
  };
}

function isBackendTeam(value: unknown): value is BackendTeamResponse {
  return value !== null && typeof value === "object" && "id" in value && "name" in value && "slug" in value;
}

function extractTeamList(value: unknown): BackendTeamResponse[] | null {
  if (Array.isArray(value)) {
    return value.every(isBackendTeam) ? value : null;
  }

  if (!value || typeof value !== "object") {
    return null;
  }

  const payload = value as BackendTeamPageResponse;

  if (Array.isArray(payload.content)) {
    return payload.content.every(isBackendTeam) ? payload.content : null;
  }

  if (Array.isArray(payload.items)) {
    return payload.items.every(isBackendTeam) ? payload.items : null;
  }

  if (payload.data) {
    return extractTeamList(payload.data);
  }

  return null;
}

async function listTeams() {
  try {
    const payload = await getApi<unknown>("/teams");
    const teams = extractTeamList(payload);

    if (!teams) {
      throw new Error("Team list response has an unsupported shape.");
    }

    return { data: teams.map(asTeam), source: "api" as const };
  } catch {
    return { data: [] as TeamSummary[], source: "api" as const };
  }
}

function protectedErrorMessage(error: unknown) {
  return error instanceof Error ? error.message : "Protected team data could not be loaded.";
}

async function settled<T>(promise: Promise<T>, fallback: T) {
  try {
    return { error: null, value: await promise };
  } catch (error) {
    return { error: protectedErrorMessage(error), value: fallback };
  }
}

/**
 * Everything the My Team page needs. Requests that don't depend on each other run in parallel:
 * first the team aggregate, the team list and incoming invitations, then the team-specific lists.
 * Pass the profile when the caller already has it (server rendering, the app shell's context).
 */
export async function loadTeamManagementData(
  profile?: CurrentUserProfile | null
): Promise<TeamManagementViewModel | null> {
  const currentProfile = profile === undefined ? await getCurrentUserProfile() : profile;

  if (!currentProfile) {
    return null;
  }

  const accessToken = await getAccessToken();
  const [aggregateResult, teamsResult, incomingResult] = await Promise.all([
    getApiAuthenticated<BackendCurrentTeamResponse>("/me/team", accessToken).then(
      (value) => ({ error: null, value }),
      (error: unknown) => ({ error, value: null })
    ),
    listTeams(),
    settled(
      getApiAuthenticated<BackendTeamInvitationResponse[]>("/me/team-invitations", accessToken).then((items) =>
        items.map(asInvitation)
      ),
      [] as TeamInvitation[]
    )
  ]);

  if (aggregateResult.error) {
    throw new Error(protectedErrorMessage(aggregateResult.error));
  }

  const currentTeamAggregate: BackendCurrentTeamResponse | null = aggregateResult.value;
  const dataSource: "api" = teamsResult.source;
  const availableTeams = teamsResult.data;
  const selectedTeam = currentTeamAggregate?.team ? asTeam(currentTeamAggregate.team) : null;
  const members = (currentTeamAggregate?.members ?? []).map(asMember);
  const hasAggregateManualPlayers =
    Array.isArray(currentTeamAggregate?.manualPlayers) ||
    Array.isArray(currentTeamAggregate?.team?.manualPlayers);
  const isTeamOwner = Boolean(currentTeamAggregate?.isTeamOwner);
  const isCaptain = isTeamOwner;
  const canCreateTeam = Boolean(currentTeamAggregate?.canCreateTeam);
  const canDisbandTeam = Boolean(currentTeamAggregate?.canDisbandTeam);
  const canManageTeam = Boolean(currentTeamAggregate?.canManageTeam);
  const canManageRoster = Boolean(currentTeamAggregate?.canManageRoster);
  const canInvitePlayers = Boolean(currentTeamAggregate?.canInvitePlayers);
  const canLeaveTeam = Boolean(currentTeamAggregate?.canLeaveTeam);
  const canTransferOwnership = Boolean(currentTeamAggregate?.canTransferOwnership);
  const canViewAnalytics = Boolean(currentTeamAggregate?.canViewAnalytics);
  const capacity = optionalNonNegativeInteger(currentTeamAggregate?.capacity);
  const canRequestTeamMembership =
    currentProfile.role === "player" && currentTeamAggregate?.team === null;
  const currentUserTeamRole = currentTeamAggregate?.currentUserTeamRole ?? null;
  const isFull =
    typeof currentTeamAggregate?.isFull === "boolean" ? currentTeamAggregate.isFull : null;
  const participantsCount = optionalNonNegativeInteger(currentTeamAggregate?.participantsCount);
  const slotsFilled = optionalNonNegativeInteger(currentTeamAggregate?.slotsFilled);
  const slotsRemaining = optionalNonNegativeInteger(currentTeamAggregate?.slotsRemaining);
  const teamResolution =
    currentTeamAggregate?.teamResolution ?? "No team found for the current profile.";
  const aggregateManualPlayers = (
    currentTeamAggregate?.manualPlayers ?? currentTeamAggregate?.team?.manualPlayers ?? []
  ).map(asManualPlayer);

  const [manualPlayersResult, outgoingJoinResult, outgoingInvitationResult, teamJoinResult, eventsResult] =
    await Promise.all([
      selectedTeam && !hasAggregateManualPlayers
        ? getApi<BackendTeamManualPlayerResponse[]>(`/teams/${selectedTeam.id}/manual-players`).then(
            (items) => items.map(asManualPlayer),
            () => selectedTeam.manualPlayers
          )
        : Promise.resolve(aggregateManualPlayers),
      canRequestTeamMembership
        ? settled(
            getApiAuthenticated<BackendTeamJoinRequestResponse[]>("/me/team-join-requests", accessToken).then(
              (items) => items.map(asJoinRequest)
            ),
            [] as TeamJoinRequest[]
          )
        : Promise.resolve({ error: null, value: [] as TeamJoinRequest[] }),
      selectedTeam && canInvitePlayers
        ? settled(
            getApiAuthenticated<BackendTeamInvitationResponse[]>(
              `/teams/${selectedTeam.id}/invitations`,
              accessToken
            ).then((items) => items.map(asInvitation)),
            [] as TeamInvitation[]
          )
        : Promise.resolve({ error: null, value: [] as TeamInvitation[] }),
      selectedTeam && canManageTeam
        ? settled(
            getApiAuthenticated<BackendTeamJoinRequestResponse[]>(
              `/teams/${selectedTeam.id}/join-requests`,
              accessToken
            ).then((items) => items.map(asJoinRequest)),
            [] as TeamJoinRequest[]
          )
        : Promise.resolve({ error: null, value: [] as TeamJoinRequest[] }),
      selectedTeam
        ? settled(
            getApiAuthenticated<BackendTournamentRegistrationResponse[]>(
              `/teams/${selectedTeam.id}/tournament-registrations`,
              accessToken
            ).then((items) => items.map(asRegistration)),
            [] as TournamentRegistration[]
          )
        : Promise.resolve({ error: null, value: [] as TournamentRegistration[] })
    ]);
  const protectedDataError =
    [incomingResult, outgoingJoinResult, outgoingInvitationResult, teamJoinResult, eventsResult].find(
      (result) => result.error
    )?.error ?? null;

  return {
    activeEvents: eventsResult.value,
    availableTeams,
    canCreateTeam,
    canDisbandTeam,
    canInvitePlayers,
    canLeaveTeam,
    canManageTeam,
    canManageRoster,
    canRequestTeamMembership,
    canTransferOwnership,
    canViewAnalytics,
    capacity,
    currentProfile,
    currentUserTeamRole,
    dataSource,
    incomingInvitations: incomingResult.value,
    isCaptain,
    isFull,
    isTeamOwner,
    manualPlayers: manualPlayersResult,
    members,
    outgoingJoinRequests: outgoingJoinResult.value,
    outgoingInvitations: outgoingInvitationResult.value,
    participantsCount,
    protectedDataError,
    slotsFilled,
    slotsRemaining,
    team: selectedTeam,
    teamJoinRequests: teamJoinResult.value,
    teamResolution
  };
}

export async function sendTeamInvitation(teamId: string, input: TeamInvitationInput) {
  const accessToken = await getAccessToken();
  const invitee = input.invitee.trim();

  if (!invitee) {
    throw new Error("Player id or email is required.");
  }

  return asInvitation(
    await postApiAuthenticated<BackendTeamInvitationResponse>(
      `/teams/${teamId}/invitations`,
      {
        inviteeEmail: uuidPattern.test(invitee) ? null : invitee,
        inviteeProfileId: uuidPattern.test(invitee) ? invitee : null,
        proposedRole: input.proposedRole
      },
      accessToken
    )
  );
}

export async function createTeam(input: CreateTeamInput) {
  const accessToken = await getAccessToken();

  return asTeam(
    await postApiAuthenticated<BackendTeamResponse>(
      "/teams",
      {
        description: input.description?.trim() || null,
        name: input.name.trim(),
        region: input.region?.trim() || null,
        slug: input.slug?.trim() || null,
        tag: input.tag?.trim() || null
      },
      accessToken
    )
  );
}

/** Saves the owner's changes to the team's name, tag, slug or description (only the fields in `patch`). */
export async function updateTeamSettings(teamId: string, patch: TeamSettingsPatch) {
  const accessToken = await getAccessToken();

  return asTeam(await patchApiAuthenticated<BackendTeamResponse>(`/teams/${teamId}`, patch, accessToken));
}

/** Uploads a team logo through a signed URL; the backend checks the stored file before it saves it. */
export async function uploadTeamLogo(teamId: string, file: File) {
  return asTeam(await uploadImageWithSignedUrl<BackendTeamResponse>(`/teams/${teamId}/logo`, file, signedUploadDeps()));
}

/** Uploads a team banner the same way as the logo. */
export async function uploadTeamBanner(teamId: string, file: File) {
  return asTeam(
    await uploadImageWithSignedUrl<BackendTeamResponse>(`/teams/${teamId}/banner`, file, signedUploadDeps())
  );
}

export async function deleteTeamLogo(teamId: string) {
  const accessToken = await getAccessToken();

  return asTeam(await deleteApiAuthenticated<BackendTeamResponse>(`/teams/${teamId}/logo`, accessToken));
}

export async function deleteTeamBanner(teamId: string) {
  const accessToken = await getAccessToken();

  return asTeam(await deleteApiAuthenticated<BackendTeamResponse>(`/teams/${teamId}/banner`, accessToken));
}

export async function createTeamManualPlayer(teamId: string, input: ManualPlayerInput) {
  const accessToken = await getAccessToken();

  return asManualPlayer(
    await postApiAuthenticated<BackendTeamManualPlayerResponse>(
      `/teams/${teamId}/manual-players`,
      manualPlayerCreatePayload(input),
      accessToken
    )
  );
}

/** Sends only the changed fields (`manualPlayerPatch`). */
export async function updateTeamManualPlayer(teamId: string, playerId: string, patch: ManualPlayerPayload) {
  const accessToken = await getAccessToken();

  return asManualPlayer(
    await patchApiAuthenticated<BackendTeamManualPlayerResponse>(
      `/teams/${teamId}/manual-players/${playerId}`,
      patch,
      accessToken
    )
  );
}

export async function deleteTeamManualPlayer(teamId: string, playerId: string) {
  const accessToken = await getAccessToken();

  return asManualPlayer(
    await deleteApiAuthenticated<BackendTeamManualPlayerResponse>(
      `/teams/${teamId}/manual-players/${playerId}`,
      accessToken
    )
  );
}

export async function updateTeamMemberRole(teamId: string, memberId: string, role: TeamMemberRole) {
  const accessToken = await getAccessToken();

  return asMember(
    await patchApiAuthenticated<BackendTeamMemberResponse>(
      `/teams/${teamId}/members/${memberId}`,
      { role },
      accessToken
    )
  );
}

export async function removeTeamMember(teamId: string, memberId: string) {
  const accessToken = await getAccessToken();

  return asMember(
    await deleteApiAuthenticated<BackendTeamMemberResponse>(
      `/teams/${teamId}/members/${memberId}`,
      accessToken
    )
  );
}

export async function acceptTeamInvitation(invitationId: string) {
  const accessToken = await getAccessToken();

  return asInvitation(
    await postApiAuthenticated<BackendTeamInvitationResponse>(
      `/team-invitations/${invitationId}/accept`,
      {},
      accessToken
    )
  );
}

export async function declineTeamInvitation(invitationId: string) {
  const accessToken = await getAccessToken();

  return asInvitation(
    await postApiAuthenticated<BackendTeamInvitationResponse>(
      `/team-invitations/${invitationId}/decline`,
      {},
      accessToken
    )
  );
}

export async function cancelTeamInvitation(invitationId: string) {
  const accessToken = await getAccessToken();

  return asInvitation(
    await postApiAuthenticated<BackendTeamInvitationResponse>(
      `/team-invitations/${invitationId}/cancel`,
      {},
      accessToken
    )
  );
}

export async function transferTeamOwnership(teamId: string, newOwnerProfileId: string) {
  const accessToken = await getAccessToken();

  return postApiAuthenticated<BackendCurrentTeamResponse>(
    `/teams/${teamId}/transfer-ownership`,
    { newOwnerProfileId },
    accessToken
  );
}

export async function leaveCurrentTeam() {
  const accessToken = await getAccessToken();

  return postApiAuthenticated<BackendCurrentTeamResponse>("/me/team/leave", {}, accessToken);
}

export async function disbandTeam(teamId: string) {
  const accessToken = await getAccessToken();

  return asDisbandResponse(
    await postApiAuthenticated<BackendDisbandTeamResponse>(
      `/teams/${teamId}/disband`,
      {},
      accessToken
    )
  );
}

export async function getTeamRosterProfile(teamId: string, profileId: string) {
  const accessToken = await getAccessToken();

  return asRosterProfile(
    await getApiAuthenticated<BackendTeamRosterProfileResponse>(
      `/teams/${teamId}/members/${profileId}/profile`,
      accessToken
    )
  );
}

export async function createTeamJoinRequest(teamId: string, message?: string) {
  const accessToken = await getAccessToken();

  return asJoinRequest(
    await postApiAuthenticated<BackendTeamJoinRequestResponse>(
      `/teams/${teamId}/join-requests`,
      { message: message?.trim() || null },
      accessToken
    )
  );
}

export async function getMyTeamJoinRequests() {
  const accessToken = await getAccessToken();

  return (
    await getApiAuthenticated<BackendTeamJoinRequestResponse[]>("/me/team-join-requests", accessToken)
  ).map(asJoinRequest);
}

export async function getTeamJoinRequests(teamId: string) {
  const accessToken = await getAccessToken();

  return (
    await getApiAuthenticated<BackendTeamJoinRequestResponse[]>(
      `/teams/${teamId}/join-requests`,
      accessToken
    )
  ).map(asJoinRequest);
}

export async function acceptTeamJoinRequest(requestId: string) {
  const accessToken = await getAccessToken();

  return asJoinRequest(
    await postApiAuthenticated<BackendTeamJoinRequestResponse>(
      `/team-join-requests/${requestId}/accept`,
      {},
      accessToken
    )
  );
}

export async function declineTeamJoinRequest(requestId: string) {
  const accessToken = await getAccessToken();

  return asJoinRequest(
    await postApiAuthenticated<BackendTeamJoinRequestResponse>(
      `/team-join-requests/${requestId}/decline`,
      {},
      accessToken
    )
  );
}

export async function cancelTeamJoinRequest(requestId: string) {
  const accessToken = await getAccessToken();

  return asJoinRequest(
    await postApiAuthenticated<BackendTeamJoinRequestResponse>(
      `/team-join-requests/${requestId}/cancel`,
      {},
      accessToken
    )
  );
}
