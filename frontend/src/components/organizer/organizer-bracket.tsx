"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";

import { apiProblem } from "@/components/organizer/organizer-shared";
import { BracketView } from "@/components/tournaments/tournament-views";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { EmptyState } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import {
  generateOrganizerTournamentBracket,
  getOrganizerTournamentBracket,
  type TournamentBracket
} from "@/lib/tournament-bracket-data";
import {
  addTeamToOrganizerGroup,
  createOrganizerTournamentGroup,
  generateOrganizerGroupMatches,
  getOrganizerGroupsData,
  removeTeamFromOrganizerGroup,
  type OrganizerGroupsData,
  type TournamentGroup
} from "@/lib/tournament-group-data";
import { bracketByes } from "@/lib/tournament-operations";
import type { TournamentRegistration } from "@/lib/tournament-registration-data";

import "@/components/tournaments/tournaments.css";

type Load<T> = { status: "loading" } | { message: string; status: "error" } | { data: T; status: "ready" };

/** Bracket (and groups, for group formats): view it, generate it, assign teams. Results are entered in Matches. */
export function OrganizerBracket({
  onChanged,
  registrations,
  tournament
}: {
  onChanged: () => void;
  registrations: TournamentRegistration[];
  tournament: OrganizerTournament;
}) {
  const approved = registrations.filter((registration) => registration.status === "approved");
  const roundRobin = tournament.format === "round_robin";

  return (
    <div className="ui-stack org-stack-lg">
      {tournament.format === "groups_playoff" || roundRobin ? (
        <OrganizerGroups approved={approved} onChanged={onChanged} tournament={tournament} />
      ) : null}
      {!roundRobin ? <BracketSection approved={approved} onChanged={onChanged} tournament={tournament} /> : null}
    </div>
  );
}

function bracketPreview(approvedCount: number, format: OrganizerTournament["format"]) {
  if (approvedCount < 2) return "Approve at least two teams first.";
  if (format === "groups_playoff") return "The top two teams from each completed group qualify for the playoffs.";
  const byes = bracketByes(approvedCount);
  if (!byes) return `${approvedCount} approved teams will be seeded into the bracket.`;
  const advance = byes === 1 ? "The top seed advances" : `The top ${byes} seeds advance`;
  return `${approvedCount} approved teams. ${advance} automatically to round 2.`;
}

function BracketSection({
  approved,
  onChanged,
  tournament
}: {
  approved: TournamentRegistration[];
  onChanged: () => void;
  tournament: OrganizerTournament;
}) {
  const tournamentId = tournament.id;
  const approvedCount = approved.length;
  const [confirmRebuild, setConfirmRebuild] = useState(false);
  const canGenerate = tournament.status !== "finished" && tournament.status !== "archived";
  const [state, setState] = useState<Load<TournamentBracket | null>>({ status: "loading" });
  const [error, setError] = useState<string | null>(null);
  const [isGenerating, setIsGenerating] = useState(false);

  const load = useCallback(async () => {
    try {
      setState({ data: await getOrganizerTournamentBracket(tournamentId), status: "ready" });
    } catch (caught) {
      // No bracket yet is a normal state, not an error.
      if (caught instanceof ApiRequestError && caught.status === 404) {
        setState({ data: null, status: "ready" });
        return;
      }

      setState({ message: apiProblem(caught, "The bracket couldn't be loaded.").message, status: "error" });
    }
  }, [tournamentId]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  async function generate(forceRegenerate = false) {
    if (!canGenerate || isGenerating) return;
    setIsGenerating(true);
    setError(null);

    try {
      setState({ data: await generateOrganizerTournamentBracket(tournamentId, { stageName: "Playoffs", forceRegenerate }), status: "ready" });
      onChanged();
    } catch (caught) {
      setError(apiProblem(caught, "The bracket couldn't be generated.").message);
    } finally {
      setIsGenerating(false);
      setConfirmRebuild(false);
    }
  }

  const bracket = state.status === "ready" ? state.data : null;
  const hasBracket = Boolean(bracket && bracket.matches.length > 0);
  const seeded = new Set(bracket?.matches
    .filter((match) => match.roundNumber === 1)
    .flatMap((match) => match.slots.map((slot) => slot.teamId).filter(Boolean)));
  const rosterChanged = hasBracket && tournament.format !== "groups_playoff" &&
    (seeded.size !== approvedCount || approved.some((team) => !seeded.has(team.teamId)));
  const replaceable = canGenerate && bracket?.matches.every((match) =>
    ["scheduled", "ready"].includes(match.status) ||
    (match.status === "finished" && match.slots.some((slot) => slot.isBye))
  );

  return (
    <section className="ui-section">
      <div className="ui-section-head">
        <h2 className="ui-section-title">Bracket</h2>
        {hasBracket ? <span className="ui-muted">Enter results in Matches; winners advance automatically.</span> : null}
      </div>

      {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}

      {state.status === "loading" ? <span aria-hidden="true" className="ui-bone org-block-bone" /> : null}
      {state.status === "error" ? <p className="ui-alert ui-alert-error">{state.message}</p> : null}

      {rosterChanged && canGenerate ? (
        <div className="ui-alert">
          The approved teams have changed since this bracket was created.
          {replaceable && approvedCount >= 2 ? (
            <button type="button" className="ui-button ui-button-ghost ui-button-sm" onClick={() => setConfirmRebuild(true)}>
              Rebuild bracket
            </button>
          ) : null}
        </div>
      ) : null}
      {confirmRebuild && rosterChanged && replaceable ? (
        <ConfirmDialog
          confirmLabel="Rebuild bracket"
          danger
          isWorking={isGenerating}
          onCancel={() => setConfirmRebuild(false)}
          onConfirm={() => void generate(true)}
          title="Replace the existing bracket?"
        >
          <p className="ui-muted">
            This will reseed {approvedCount} teams and clear individual match times and format changes.
            A bracket with live matches, results or imports cannot be replaced.
          </p>
        </ConfirmDialog>
      ) : null}

      {state.status === "ready" && hasBracket && bracket ? <BracketView bracket={bracket} /> : null}

      {state.status === "ready" && !hasBracket ? (
        <EmptyState
          action={
            canGenerate ? <button
              className="ui-button ui-button-primary"
              disabled={isGenerating || approvedCount < 2}
              onClick={() => void generate()}
              type="button"
            >
              {isGenerating ? "Generating…" : "Generate bracket"}
            </button> : undefined
          }
          detail={canGenerate ? bracketPreview(approvedCount, tournament.format) : undefined}
          title="No bracket yet."
        />
      ) : null}
    </section>
  );
}

function OrganizerGroups({
  approved,
  onChanged,
  tournament
}: {
  approved: TournamentRegistration[];
  onChanged: () => void;
  tournament: OrganizerTournament;
}) {
  const tournamentId = tournament.id;
  const canEdit = tournament.status !== "finished" && tournament.status !== "archived";
  const [state, setState] = useState<Load<OrganizerGroupsData>>({ status: "loading" });
  const [error, setError] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [newGroupName, setNewGroupName] = useState("");
  const [assign, setAssign] = useState<Record<string, string>>({});

  const load = useCallback(async () => {
    try {
      setState({ data: await getOrganizerGroupsData(tournamentId), status: "ready" });
    } catch (caught) {
      setState({ message: apiProblem(caught, "Groups couldn't be loaded.").message, status: "error" });
    }
  }, [tournamentId]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  const groups = useMemo(
    () => (state.status === "ready" ? [...state.data.groups].sort((left, right) => left.sortOrder - right.sortOrder) : []),
    [state]
  );
  const standings = state.status === "ready" ? state.data.standings : [];
  const assignedIds = new Set(groups.flatMap((group) => group.teams.map((team) => team.teamId)));
  const unassigned = approved.filter((registration) => !assignedIds.has(registration.teamId));

  async function mutate(action: () => Promise<unknown>, fallback: string) {
    if (isMutating || !canEdit) return false;
    setIsMutating(true);
    setError(null);

    try {
      await action();
      await load();
      return true;
    } catch (caught) {
      setError(apiProblem(caught, fallback).message);
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  async function createGroup(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const name = newGroupName.trim();

    if (name && (await mutate(() => createOrganizerTournamentGroup(tournamentId, { name }), "The group couldn't be created."))) {
      setNewGroupName("");
    }
  }

  function addTeam(group: TournamentGroup) {
    const teamId = assign[group.id];

    if (teamId) {
      void mutate(() => addTeamToOrganizerGroup(group.id, { seedNumber: null, teamId }), "The team couldn't be added.").then(
        (ok) => ok && setAssign((current) => ({ ...current, [group.id]: "" }))
      );
    }
  }

  return (
    <section className="ui-section">
      <div className="ui-section-head">
        <h2 className="ui-section-title">Groups</h2>
        {unassigned.length > 0 && groups.length > 0 ? (
          <span className="ui-muted">{unassigned.length} approved {unassigned.length === 1 ? "team" : "teams"} not in a group</span>
        ) : null}
      </div>

      {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}
      {state.status === "loading" ? <span aria-hidden="true" className="ui-bone org-block-bone" /> : null}
      {state.status === "error" ? <p className="ui-alert ui-alert-error">{state.message}</p> : null}

      {state.status === "ready" ? (
        <div className="org-groups">
          {groups.map((group) => {
            const groupStandings = standings
              .filter((standing) => standing.groupId === group.id)
              .sort((left, right) => left.rank - right.rank);
            const standingByTeam = new Map(groupStandings.map((standing) => [standing.teamId, standing]));
            const teams = [...group.teams].sort(
              (left, right) =>
                (standingByTeam.get(left.teamId)?.rank ?? 99) - (standingByTeam.get(right.teamId)?.rank ?? 99) ||
                (left.seedNumber ?? 99) - (right.seedNumber ?? 99)
            );

            return (
              <article className="ui-card ui-card-flush org-group" key={group.id}>
                <header className="org-group-head">
                  <h3 className="org-group-name">{group.name}</h3>
                  {groupStandings.length > 0 ? <span className="ui-label">W–D–L · Games · Pts</span> : null}
                </header>
                <ul className="org-group-teams">
                  {teams.map((team) => {
                    const standing = standingByTeam.get(team.teamId);

                    return (
                      <li key={team.teamId}>
                        <span className="org-group-team">{team.teamName}</span>
                        {standing ? (
                          <span className="ui-num ui-muted">
                            {standing.matchWins}–{standing.matchDraws}–{standing.matchLosses} · {standing.gameWins}–{standing.gameLosses} · <strong className="org-points">{standing.points}</strong>
                          </span>
                        ) : null}
                        {canEdit && !group.hasMatches ? <button
                          aria-label={`Remove ${team.teamName} from ${group.name}`}
                          className="ui-button ui-button-quiet ui-button-sm"
                          disabled={isMutating}
                          onClick={() => void mutate(() => removeTeamFromOrganizerGroup(group.id, team.teamId), "The team couldn't be removed.")}
                          type="button"
                        >
                          Remove
                        </button> : null}
                      </li>
                    );
                  })}
                  {teams.length === 0 ? <li className="ui-muted">No teams yet.</li> : null}
                </ul>
                {canEdit && !group.hasMatches && (unassigned.length > 0 || group.teams.length >= 2) ? (
                  <div className="org-group-add">
                    {unassigned.length > 0 ? (
                      <>
                        <select
                          aria-label={`Team to add to ${group.name}`}
                          className="ui-input"
                          disabled={isMutating}
                          onChange={(event) => setAssign((current) => ({ ...current, [group.id]: event.target.value }))}
                          value={assign[group.id] ?? ""}
                        >
                          <option value="">Add a team…</option>
                          {unassigned.map((registration) => (
                            <option key={registration.teamId} value={registration.teamId}>
                              {registration.teamName}
                            </option>
                          ))}
                        </select>
                        <button
                          className="ui-button ui-button-ghost ui-button-sm"
                          disabled={isMutating || !assign[group.id]}
                          onClick={() => addTeam(group)}
                          type="button"
                        >
                          Add
                        </button>
                      </>
                    ) : null}
                    {group.teams.length >= 2 ? (
                      <button
                        className="ui-button ui-button-ghost ui-button-sm"
                        disabled={isMutating}
                        onClick={() => void mutate(
                          () => generateOrganizerGroupMatches(group.id),
                          "Group matches couldn't be generated."
                        ).then((generated) => { if (generated) onChanged(); })}
                        type="button"
                      >
                        Generate matches
                      </button>
                    ) : null}
                  </div>
                ) : null}
              </article>
            );
          })}

          {canEdit && (tournament.format !== "round_robin" || groups.length === 0) ? (
            <form className="org-group-new" onSubmit={createGroup}>
              <input
                aria-label="New group name"
                className="ui-input"
                disabled={isMutating}
                maxLength={80}
                onChange={(event) => setNewGroupName(event.target.value)}
                placeholder={`Group ${String.fromCharCode(65 + groups.length)}`}
                value={newGroupName}
              />
              <button className="ui-button ui-button-ghost" disabled={isMutating || !newGroupName.trim()} type="submit">
                Add group
              </button>
            </form>
          ) : null}
        </div>
      ) : null}

      {state.status === "ready" && state.data.standingsError && groups.length > 0 ? (
        <p className="ui-muted">Standings aren&apos;t available yet: {state.data.standingsError}</p>
      ) : null}
    </section>
  );
}
