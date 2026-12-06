"use client";

import { useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import { ApiRequestError } from "@/lib/api";
import type { CurrentUserProfile } from "@/lib/auth";
import { isOrganizerRole } from "@/lib/route-access";
import type { TeamManagementViewModel } from "@/lib/team-data";
import {
  loadTournamentRegistrationContext,
  type TournamentRegistrationContext
} from "@/lib/tournament-registration-context";
import { formatShortDate } from "@/lib/tournament-phase";
import {
  checkInTournamentRegistration,
  submitTeamTournamentRegistration,
  type TournamentRegistration
} from "@/lib/tournament-registration-data";
import type { Tournament } from "@/lib/types";

export type RegistrationLoadState = "loading" | "anonymous" | "ready" | "error";

export interface RegistrationWarning {
  fix?: { href: string; label: string };
  text: string;
}

const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function requestErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError) {
    if (error.status === 401) {
      return "Your session expired. Sign in again.";
    }

    if (error.status === 403) {
      return "You don't have permission to do that.";
    }

    if (error.status === 409) {
      return error.message || "This team is already registered.";
    }
  }

  return error instanceof Error ? error.message : "Registration request failed.";
}

/** Team, registration and organizer context for one tournament, shared by the header CTA and the registration panel. */
export function useTournamentRegistration(
  tournament: Tournament,
  referenceTime: number,
  /** From the app shell: null skips the team lookup for signed-out visitors, undefined means unknown. */
  profile?: CurrentUserProfile | null,
  /** Server-rendered context: null means signed out, undefined means the client loads it. */
  initial?: TournamentRegistrationContext | null
) {
  const [data, setData] = useState<TeamManagementViewModel | null>(initial?.data ?? null);
  const [error, setError] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [manageableTournamentId, setManageableTournamentId] = useState<string | null>(
    initial?.manageableTournamentId ?? null
  );
  const [notice, setNotice] = useState<string | null>(null);
  const [registration, setRegistration] = useState<TournamentRegistration | null>(initial?.registration ?? null);
  const [state, setState] = useState<RegistrationLoadState>(
    initial === undefined ? "loading" : initial ? "ready" : "anonymous"
  );
  const [hasServerContext] = useState(initial !== undefined);
  const router = useRouter();

  const load = useCallback(async () => {
    try {
      const next = await loadTournamentRegistrationContext(tournament, profile);

      if (!next) {
        setData(null);
        setRegistration(null);
        setState("anonymous");
        return;
      }

      setData(next.data);
      setRegistration(next.registration);
      setManageableTournamentId(next.manageableTournamentId);
      setError(null);
      setState("ready");
    } catch (caught) {
      setError(requestErrorMessage(caught));
      setState((current) => (current === "ready" ? current : "error"));
      throw caught;
    }
  }, [profile, tournament]);

  useEffect(() => {
    if (profile === null || hasServerContext) {
      return;
    }

    // Microtask, not a timer: starts immediately but outside the effect body.
    Promise.resolve().then(load).catch(() => undefined);
  }, [hasServerContext, load, profile]);

  const activeMembers = useMemo(() => data?.members.filter((member) => member.active) ?? [], [data?.members]);
  const rosterCount = activeMembers.length + (data?.manualPlayers.length ?? 0);
  const requiredTeamSize = tournament.teamSize ?? null;
  const hasRealTournamentId = uuidPattern.test(tournament.id);
  const hasTeam = Boolean(data?.team);
  const isCaptain = Boolean(data?.isCaptain && hasTeam);
  const isOrganizer = isOrganizerRole(data?.currentProfile.role);
  const acceptsRegistrations = tournament.status === "registration" || tournament.status === "published";
  const canSubmit = isCaptain && !registration && hasRealTournamentId;
  const canCheckIn = Boolean(registration && registration.status === "approved" && !registration.checkedInAt);
  const organizerHref = `/organizator?tournamentId=${encodeURIComponent(manageableTournamentId ?? tournament.id)}&slug=${encodeURIComponent(tournament.slug)}&view=registrations`;

  // Warnings only: the backend is the source of truth and still decides.
  const warnings = useMemo(() => {
    const now = referenceTime;
    const list: RegistrationWarning[] = [];
    const opensAt = tournament.registrationOpensAt ? new Date(tournament.registrationOpensAt).getTime() : null;
    const closesAt = tournament.registrationClosesAt ? new Date(tournament.registrationClosesAt).getTime() : null;

    if (!acceptsRegistrations) {
      list.push({ text: "This tournament isn't taking registrations." });
    } else if (closesAt !== null && closesAt < now) {
      list.push({ text: `Registration closed on ${formatShortDate(tournament.registrationClosesAt)}.` });
    } else if (opensAt !== null && opensAt > now) {
      list.push({ text: `Registration opens on ${formatShortDate(tournament.registrationOpensAt)}.` });
    }

    if (requiredTeamSize !== null && rosterCount !== requiredTeamSize) {
      list.push({
        fix: { href: "/ekipe", label: rosterCount < requiredTeamSize ? "Invite players" : "Manage roster" },
        text: `Your roster has ${rosterCount} of the ${requiredTeamSize} players this tournament requires.`
      });
    }

    if (tournament.teamsCount > 0 && tournament.registrationsCount >= tournament.teamsCount) {
      list.push({ text: `All ${tournament.teamsCount} slots are taken, so your team may be waitlisted.` });
    }

    return list;
  }, [acceptsRegistrations, referenceTime, requiredTeamSize, rosterCount, tournament]);

  async function submit(input: { contactEmail: string; message: string }) {
    if (!data?.team || !canSubmit) {
      setError(!hasRealTournamentId
        ? "Registration isn't available for this listing."
        : "Only your team captain can register the team.");
      return false;
    }

    setIsMutating(true);
    setError(null);
    setNotice(null);

    try {
      setRegistration(await submitTeamTournamentRegistration(tournament.id, { ...input, teamId: data.team.id }));
      setNotice("Registration sent. The organizer will review it.");
      // Cached pages (this one, My Team, the dashboard) were rendered before the change.
      router.refresh();
      return true;
    } catch (caught) {
      setError(requestErrorMessage(caught));
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  async function checkIn() {
    if (!registration) {
      return;
    }

    setIsMutating(true);
    setError(null);
    setNotice(null);

    try {
      setRegistration(await checkInTournamentRegistration(tournament.id, registration.id));
      setNotice("Checked in.");
      router.refresh();
    } catch (caught) {
      setError(requestErrorMessage(caught));
    } finally {
      setIsMutating(false);
    }
  }

  return {
    acceptsRegistrations,
    activeMembers,
    canCheckIn,
    canSubmit,
    checkIn,
    data,
    error,
    hasTeam,
    isCaptain,
    isMutating,
    isOrganizer,
    manageableTournamentId,
    notice,
    organizerHref,
    registration,
    reload: load,
    requiredTeamSize,
    rosterCount,
    state: profile === null ? ("anonymous" as const) : state,
    submit,
    warnings
  };
}

export type TournamentRegistrationState = ReturnType<typeof useTournamentRegistration>;
