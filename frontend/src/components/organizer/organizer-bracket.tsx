"use client";

import { useCallback, useEffect, useState, type ReactNode } from "react";

import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { OrganizerGroups } from "@/components/organizer/organizer-groups";
import { apiProblem } from "@/components/organizer/organizer-shared";
import { StagesView } from "@/components/tournaments/tournament-stages";
import { teamSlugsById } from "@/lib/public-tournament-teams";
import { getPublicTournamentPage, type PublicTournamentPage } from "@/lib/tournament-data";
import { getPublicTournamentStandings, type GroupStanding } from "@/lib/tournament-group-data";
import { bracketTabStages, tournamentStages } from "@/lib/tournament-stages";
import { BracketView } from "@/components/tournaments/tournament-views";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { EmptyState } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import {
  generateOrganizerTournamentBracket,
  getOrganizerTournamentBracket,
  resetOrganizerBracket,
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
    const editor = (
      <OrganizerGroups {...props}>
        {(refresh) => tournament.format === "groups_playoff"
          ? <BracketSection {...props} onChanged={() => { refresh(); onChanged(); }} />
          : null}
      </OrganizerGroups>
    );
    return tournament.format === "groups_playoff" && tournament.status === "finished"
      ? <CompletedStages key={tournament.id} id={tournament.id} fallback={editor} />
      : editor;
  }
  return <BracketSection {...props} />;
}

/** Imported events can contain Swiss, GSL and extra qualification rounds, all available on the public schedule. */
function CompletedStages({ id, fallback }: Readonly<{ id: string; fallback: ReactNode }>) {
  const [data, setData] = useState<{ page: PublicTournamentPage; standings: GroupStanding[] } | null>();
  useEffect(() => {
    let current = true;
    Promise.all([getPublicTournamentPage(id), getPublicTournamentStandings(id)])
      .then(([page, standings]) => {
        if (current) setData(page ? { page, standings } : null);
      })
      .catch(() => { if (current) setData(null); });
    return () => { current = false; };
  }, [id]);

  if (data === undefined) return <span aria-hidden="true" className="ui-bone org-block-bone" />;
  if (!data) return fallback;
  const { groups, matches, teams } = data.page;
  const stages = bracketTabStages(tournamentStages(matches, groups));
  if (!stages.length) return fallback;
  return (
    <StagesView bracket={null} matches={matches} refreshKey={0} stages={stages} standings={data.standings}
      teamSlugs={teamSlugsById(teams)} tournamentId={id} />
  );
}

function bracketPreview(approvedCount: number, format: OrganizerTournament["format"]) {
  if (approvedCount < 2) return "Approve at least two teams first.";
  if (format === "groups_playoff") return "The top two teams from each completed group qualify for the playoffs.";
  const byes = bracketByes(approvedCount);
  if (!byes) return `${approvedCount} approved teams will be placed automatically.`;
  const advance = byes === 1 ? "One team advances" : `${byes} teams advance`;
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

function seedingPlan(bracket: TournamentBracket | null, approved: TournamentRegistration[], tournament: OrganizerTournament) {
  const hasBracket = Boolean(bracket && bracket.matches.length > 0);
  const seeded = new Set(bracket?.matches
    .filter((match) => match.roundNumber === 1)
    .flatMap((match) => match.slots.map((slot) => slot.teamId).filter(Boolean)));
  const rosterChanged = hasBracket && tournament.format !== "groups_playoff" &&
    (seeded.size !== approved.length || approved.some((team) => !seeded.has(team.teamId)));
  return { hasBracket, rosterChanged };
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
  const [confirmReset, setConfirmReset] = useState<TournamentBracket | null>(null);
  const [notice, setNotice] = useOrganizerFeedback("success");
  const issue = seedingProblem(tournament, approved);
  const canGenerate = tournament.status !== "finished" && tournament.status !== "archived";
  const [state, setState] = useState<Load<TournamentBracket | null>>({ status: "loading" });
  const [error, setError] = useOrganizerFeedback();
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

  async function generate() {
    if (!canGenerate || isGenerating || issue) return;
    setIsGenerating(true);
    setError(null);

    try {
      const data = await generateOrganizerTournamentBracket(tournamentId);
      setState({ data, status: "ready" });
      setNotice("Bracket generated.");
      onChanged();
    } catch (error_) {
      setError(apiProblem(error_, "The bracket couldn't be generated.").message);
    } finally {
      setIsGenerating(false);
    }
  }

  const bracket = state.status === "ready" ? state.data : null;
  const { hasBracket, rosterChanged } = seedingPlan(bracket, approved, tournament);
  const playoffs = tournament.format === "groups_playoff";
  const canClear = canGenerate && bracket && hasBracket && bracket.matches.every((match) =>
    !match.groupId && (match.bracketPosition ?? 0) > 0 && (
      ["scheduled", "ready"].includes(match.status) ||
      (match.status === "finished" && match.slots.some((slot) => slot.isBye))
    )
  );

  async function clearBracket() {
    if (!confirmReset || isGenerating) return;
    setIsGenerating(true);
    setError(null);
    try {
      await resetOrganizerBracket(tournamentId, confirmReset.matches);
      setState({ status: "ready", data: null });
      setNotice(playoffs ? "Playoffs reset. Group results are unchanged." : "Bracket reset. Approvals and attendance are unchanged.");
      onChanged();
    } catch (reason) {
      setError(apiProblem(reason, "The bracket couldn't be reset.").message);
      await load();
    } finally {
      setConfirmReset(null);
      setIsGenerating(false);
    }
  }

  return (
    <section className="ui-section">
      <div className="ui-section-head">
        <h2 className="ui-section-title">{tournament.format === "groups_playoff" ? "Playoffs" : "Bracket"}</h2>
      </div>

      {notice && <output className="ui-alert ui-alert-success">{notice}</output>}
      {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}

      {state.status === "loading" && <span aria-hidden="true" className="ui-bone org-block-bone" />}
      {state.status === "error" && <p className="ui-alert ui-alert-error">{state.message}</p>}

      {hasBracket && canGenerate && <p className="ui-muted">{tournament.status === "live"
        ? "Enter results in Matches. Winners advance automatically."
        : "Select Start tournament to unlock match controls and results."}</p>}
      {rosterChanged && canGenerate && (
        <p className="ui-alert">The approved teams have changed. Reset and generate the bracket again before entering results. {issue}</p>
      )}
      {hasBracket && bracket && <BracketView bracket={bracket} onMatch={onMatches} />}
      {canClear && (
        <div>
          <button type="button" className="ui-button ui-button-ghost ui-button-sm org-danger-text"
            disabled={isGenerating} onClick={() => setConfirmReset(bracket)}>
            {playoffs ? "Reset playoffs" : "Reset bracket"}
          </button>
        </div>
      )}
      {confirmReset && (
        <ConfirmDialog
          title={playoffs ? "Reset the playoff bracket?" : "Reset the bracket?"}
          confirmLabel={playoffs ? "Reset playoffs" : "Reset bracket"}
          cancelLabel="Cancel"
          danger
          isWorking={isGenerating}
          onCancel={() => setConfirmReset(null)}
          onConfirm={() => void clearBracket()}
        >
          <p className="ui-muted">
            This removes the unplayed bracket and its series settings.
            {playoffs ? " Group results and qualifiers will be kept." : " Approved teams and check-ins will be kept."}
          </p>
        </ConfirmDialog>
      )}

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
          title={tournament.format === "groups_playoff" ? "Group results confirmed" : "Create the bracket"}
        />
      )}
    </section>
  );
}
