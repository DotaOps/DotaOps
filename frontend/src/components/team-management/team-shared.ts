import { ApiRequestError } from "@/lib/api";
import type { TeamMember, TeamMemberRole, TeamSummary } from "@/lib/team-data";

export const roleOptions: Array<{ label: string; value: TeamMemberRole }> = [
  { label: "Carry (Pos 1)", value: "carry" },
  { label: "Mid (Pos 2)", value: "mid" },
  { label: "Offlane (Pos 3)", value: "offlane" },
  { label: "Soft support (Pos 4)", value: "support" },
  { label: "Hard support (Pos 5)", value: "hard_support" },
  { label: "Roamer (Pos 4)", value: "roamer" },
  { label: "Coach", value: "coach" },
  { label: "Substitute", value: "substitute" }
];

export function roleLabel(role: TeamMemberRole) {
  return roleOptions.find((option) => option.value === role)?.label ?? role;
}

export function isTeamOwnerMember(team: TeamSummary, member: TeamMember) {
  return member.teamOwner || Boolean(team.captainProfileId && member.profileId === team.captainProfileId);
}

/** The owner sometimes has no active member row; the roster still shows them. */
export function needsDerivedOwnerRow(team: TeamSummary, members: TeamMember[]) {
  return Boolean(team.captainProfileId) && !members.some((member) => member.active && isTeamOwnerMember(team, member));
}

export function readableError(caught: unknown, fallback: string) {
  if (caught instanceof ApiRequestError && caught.errors.length > 0) {
    const details = caught.errors
      .map((fieldError) => [fieldError.field, fieldError.message].filter(Boolean).join(": "))
      .filter(Boolean)
      .join(" ");

    return details ? `${caught.message} ${details}` : caught.message;
  }

  return caught instanceof Error ? caught.message : fallback;
}

export function formatJoined(value: string | null) {
  return value
    ? new Date(value).toLocaleDateString("en", { month: "short", year: "numeric" })
    : null;
}

export function formatSent(value: string | null, now: number) {
  if (!value) {
    return null;
  }

  const hours = Math.max(0, Math.round((now - new Date(value).getTime()) / 3_600_000));

  if (hours < 1) {
    return "just now";
  }

  return hours < 24 ? `${hours}h ago` : `${Math.round(hours / 24)}d ago`;
}
