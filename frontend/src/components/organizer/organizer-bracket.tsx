"use client";

import { useCallback, useEffect, useState } from "react";

import { OrganizerGroups } from "@/components/organizer/organizer-groups";

import { apiProblem } from "@/components/organizer/organizer-shared";
import { BracketView } from "@/components/tournaments/tournament-views";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { EmptyState } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import { orderedTeams, swapSeeds } from "@/lib/group-stage";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import {
  generateOrganizerTournamentBracket,
  getOrganizerTournamentBracket,
  type TournamentBracket
} from "@/lib/tournament-bracket-data";
import { bracketByes } from "@/lib/tournament-operations";
import type { TournamentRegistration } from "@/lib/tournament-registration-data";

import "@/components/tournaments/tournaments.css";

type Load<T> = { status: "loading" } | { message: string; status: "error" } | { data: T; status: "ready" };

/** Bracket (and groups, for group formats): view it, generate it, assign teams. Results are entered in Matches. */
export function OrganizerBracket({
  onChanged,
  onMatches,
  registrations,
  tournament
}: Readonly<{
  onChanged: () => void;
  onMatches: (id?: string) => void;
  registrations: TournamentRegistration[];
  tournament: OrganizerTournament;
}>) {
  const approved = registrations.filter((registration) => registration.status === "approved");
  const props = { approved, onChanged, onMatches, tournament };
  if (tournament.format === "groups_playoff" || tournament.format === "round_robin") {
    return (
      <OrganizerGroups {...props}>
        {tournament.format === "groups_playoff" ? <BracketSection {...props} /> : null}
      </OrganizerGroups>
    );
  }
  return <BracketSection {...props} />;
}

function bracketPreview(approvedCount: number, format: OrganizerTournament["format"]) {
  if (approvedCount < 2) return "Approve at least two teams first.";
  if (format === "groups_playoff") return "The top two teams from each completed group qualify for the playoffs.";
  const byes = bracketByes(approvedCount);
  if (!byes) return `${approvedCount} approved teams will be seeded into the bracket.`;
  const advance = byes === 1 ? "The top seed advances" : `The top ${byes} seeds advance`;
  return `${approvedCount} approved teams. ${advance} automatically to round 2.`;
}

function seedingProblem(tournament: OrganizerTournament, approved: TournamentRegistration[]) {
  const minimum = Math.max(2, tournament.settings.minTeams);
  if (approved.length < minimum) return `Approve at least ${minimum} teams first.`;
  if (tournament.settings.checkInEnabled && approved.some((team) => !team.checkedInAt)) {
    return "Confirm attendance for all teams in Registrations first.";
  }
  return null;
}

function seedingPlan(bracket: TournamentBracket | null, approved: TournamentRegistration[], tournament: OrganizerTournament, customOrder: string[] | null) {
  const hasBracket = Boolean(bracket && bracket.matches.length > 0);
  const seeded = new Set(bracket?.matches
    .filter((match) => match.roundNumber === 1)
    .flatMap((match) => match.slots.map((slot) => slot.teamId).filter(Boolean)));
  const rosterChanged = hasBracket && tournament.format !== "groups_playoff" &&
    (seeded.size !== approved.length || approved.some((team) => !seeded.has(team.teamId)));
  const teams = orderedTeams(approved);
  const currentOrder = bracket?.matches.filter((match) => match.roundNumber === 1)
    .flatMap((match) => match.slots)
    .sort((a, b) => (a.seedNumber ?? Infinity) - (b.seedNumber ?? Infinity))
    .flatMap((slot) => slot.teamId ? [slot.teamId] : []);
  const initial = hasBracket && !rosterChanged && currentOrder ? currentOrder : teams.map((team) => team.teamId);
  const order = customOrder && customOrder.length === initial.length && initial.every((id) => customOrder.includes(id))
    ? customOrder : initial;
  const reseeded = order.some((id, i) => initial[i] !== id);
  return { hasBracket, order, reseeded, rosterChanged, seeded, teams };
}

function BracketSection({
  approved,
  onChanged,
  onMatches,
  tournament
}: Readonly<{
  approved: TournamentRegistration[];
  onChanged: () => void;
  onMatches: (id?: string) => void;
  tournament: OrganizerTournament;
}>) {
  const tournamentId = tournament.id;
  const approvedCount = approved.length;
  const [customOrder, setCustomOrder] = useState<string[] | null>(null);
  const [confirmRebuild, setConfirmRebuild] = useState(false);
  const issue = seedingProblem(tournament, approved);
  const canGenerate = tournament.status !== "finished" && tournament.status !== "archived";
  const [state, setState] = useState<Load<TournamentBracket | null>>({ status: "loading" });
  const [error, setError] = useState<string | null>(null);
  const [isGenerating, setIsGenerating] = useState(false);

  const load = useCallback(async () => {
    try {
      setState({ data: await getOrganizerTournamentBracket(tournamentId), status: "ready" });
    } catch (error_) {
      // No bracket yet is a normal state, not an error.
      if (error_ instanceof ApiRequestError && error_.status === 404) {
        setState({ data: null, status: "ready" });
        return;
      }

      setState({ message: apiProblem(error_, "The bracket couldn't be loaded.").message, status: "error" });
    }
  }, [tournamentId]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  async function generate(forceRegenerate = false) {
    if (!canGenerate || isGenerating || issue) return;
    setIsGenerating(true);
    setError(null);

    try {
      const data = await generateOrganizerTournamentBracket(tournamentId, {
        stageName: "Playoffs", forceRegenerate, teamOrder: tournament.format === "groups_playoff" ? undefined : order
      });
      setState({ data, status: "ready" });
      setCustomOrder(null);
      onChanged();
    } catch (error_) {
      setError(apiProblem(error_, "The bracket couldn't be generated.").message);
    } finally {
      setIsGenerating(false);
      setConfirmRebuild(false);
    }
  }

  const bracket = state.status === "ready" ? state.data : null;
  const { hasBracket, order, reseeded, rosterChanged, seeded, teams } = seedingPlan(bracket, approved, tournament, customOrder);
  const replaceable = canGenerate && bracket?.matches.every((match) =>
    ["scheduled", "ready"].includes(match.status) ||
    (match.status === "finished" && match.slots.some((slot) => slot.isBye))
  );

  return (
    <section className="ui-section">
      <div className="ui-section-head">
        <h2 className="ui-section-title">{tournament.format === "groups_playoff" ? "Playoffs" : "Bracket"}</h2>
        {hasBracket && (
          <button type="button" className="ui-button ui-button-ghost ui-button-sm" onClick={() => onMatches()}>
            View matches
          </button>
        )}
      </div>

      {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}

      {state.status === "loading" && <span aria-hidden="true" className="ui-bone org-block-bone" />}
      {state.status === "error" && <p className="ui-alert ui-alert-error">{state.message}</p>}

      {hasBracket && canGenerate && <p className="ui-muted">{tournament.status === "live"
        ? "Enter results in Matches. Winners advance automatically."
        : "Select Start tournament to unlock match controls and results."}</p>}
      {rosterChanged && canGenerate && (
        <p className="ui-alert">The approved teams have changed. Rebuild this bracket before entering results. {issue}</p>
      )}
      {(state.status === "ready" && tournament.format !== "groups_playoff" && canGenerate &&
        approvedCount >= 2 && (!hasBracket || replaceable)) && (
        <details className="ui-card org-seeding">
          <summary>Seed order · {approvedCount} teams</summary>
          <p className="ui-muted">Choose a team to swap two seeds. The highest seeds receive any automatic advances.</p>
          <div className="org-groups">
            {order.map((id, i) => (
              <label className="ui-row" key={id}>
                <span className="ui-num">#{i + 1}</span>
                <select
                  aria-label={`Seed ${i + 1}`}
                  className="ui-input"
                  value={id}
                  disabled={isGenerating}
                  onChange={(event) => setCustomOrder(swapSeeds(order, i, event.target.value))}
                >
                  {teams.map((team) => <option key={team.teamId} value={team.teamId}>{team.teamName}</option>)}
                </select>
                {i < bracketByes(approvedCount) && <span className="ui-label">Bye</span>}
              </label>
            ))}
          </div>
          {reseeded && <button className="ui-button ui-button-quiet ui-button-sm" type="button"
            onClick={() => setCustomOrder(null)}>Reset seeds</button>}
        </details>
      )}
      {(hasBracket && (rosterChanged || reseeded) && replaceable) && (
        <div>
          <button type="button" className="ui-button ui-button-ghost ui-button-sm" disabled={Boolean(issue)}
            onClick={() => setConfirmRebuild(true)}>Rebuild bracket</button>
        </div>
      )}
      {confirmRebuild && replaceable && (
        <ConfirmDialog
          confirmLabel="Rebuild bracket"
          danger
          isWorking={isGenerating}
          onCancel={() => setConfirmRebuild(false)}
          onConfirm={() => void generate(true)}
          title="Replace the existing bracket?"
        >
          <p className="ui-muted">
            This will reseed {tournament.format === "groups_playoff" ? seeded.size : approvedCount} teams and clear individual series settings.
            A bracket with live matches, results or imports cannot be replaced.
          </p>
        </ConfirmDialog>
      )}

      {state.status === "ready" && hasBracket && bracket && <BracketView bracket={bracket} onMatch={onMatches} />}

      {state.status === "ready" && !hasBracket && (
        <EmptyState
          action={
            canGenerate ? <button
              className="ui-button ui-button-primary"
              disabled={isGenerating || Boolean(issue)}
              onClick={() => void generate()}
              type="button"
            >
              {isGenerating ? "Generating…" : "Generate bracket"}
            </button> : undefined
          }
          detail={canGenerate ? issue ?? bracketPreview(approvedCount, tournament.format) : undefined}
          title={tournament.format === "groups_playoff" ? "Group results confirmed" : "Seed the bracket"}
        />
      )}
    </section>
  );
}
