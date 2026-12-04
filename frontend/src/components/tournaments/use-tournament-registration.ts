"use client";

import { useCallback, useEffect, useMemo, useState } from "react";

import { ApiRequestError } from "@/lib/api";
import { listOrganizerTournaments } from "@/lib/organizer-tournament-data";
import { isOrganizerRole } from "@/lib/route-access";
import { loadTeamManagementData, type TeamManagementViewModel } from "@/lib/team-data";
import { formatShortDate } from "@/lib/tournament-phase";
import {
  checkInTournamentRegistration,
  listTeamTournamentRegistrations,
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

function findRegistration(registrations: TournamentRegistration[], tournament: Tournament) {
  return registrations.find(
    (registration) => registration.tournamentId === tournament.id || registration.tournamentSlug === tournament.slug
  ) ?? null;
}

/** Team, registration and organizer context for one tournament, shared by the header CTA and the registration panel. */
export function useTournamentRegistration(
  tournament: Tournament,
  referenceTime: number,
  /** From the app shell: false skips the team lookup for signed-out visitors, undefined means unknown. */
  isSignedIn?: boolean
) {
  const [data, setData] = useState<TeamManagementViewModel | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [manageableTournamentId, setManageableTournamentId] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [registration, setRegistration] = useState<TournamentRegistration | null>(null);
  const [state, setState] = useState<RegistrationLoadState>("loading");

  const load = useCallback(async () => {
    try {
      const nextData = await loadTeamManagementData();

      if (!nextData) {
        setData(null);
        setRegistration(null);
        setState("anonymous");
        return;
      }

      setData(nextData);
      setRegistration(
        nextData.team
          ? findRegistration(await listTeamTournamentRegistrations(nextData.team.id), tournament)
          : null
      );

      if (isOrganizerRole(nextData.currentProfile.role)) {
        try {
          const managed = (await listOrganizerTournaments()).find(
            (item) => item.id === tournament.id || item.slug === tournament.slug
          );
          setManageableTournamentId(managed?.id ?? null);
        } catch {
          setManageableTournamentId(null);
        }
      }

      setError(null);
      setState("ready");
    } catch (caught) {
      setError(requestErrorMessage(caught));
      setState((current) => (current === "ready" ? current : "error"));
      throw caught;
    }
  }, [tournament]);

  useEffect(() => {
    if (isSignedIn === false) {
      return;
    }

    // Microtask, not a timer: starts immediately but outside the effect body.
    Promise.resolve().then(load).catch(() => undefined);
  }, [isSignedIn, load]);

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
    state: isSignedIn === false ? ("anonymous" as const) : state,
    submit,
    warnings
  };
}

export type TournamentRegistrationState = ReturnType<typeof useTournamentRegistration>;
