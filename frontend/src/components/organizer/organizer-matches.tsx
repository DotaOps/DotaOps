"use client";

import { ChevronDown } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";

import { OrganizerImport } from "@/components/organizer/organizer-import";
import { OrganizerMatchGames } from "@/components/organizer/organizer-match-games";
import { apiProblem, formatWhen, fromLocalInput, openDateTimePicker, toLocalInput } from "@/components/organizer/organizer-shared";
import { useMatchFilters } from "@/components/tournaments/match-filters";
import { EmptyState } from "@/components/ui/ui";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { isStaleState } from "@/lib/api";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import {
  cancelOrganizerMatch,
  changeOrganizerMatchFormat,
  finishOrganizerMatch,
  getOrganizerTournamentMatches,
  restoreOrganizerMatch,
  scheduleOrganizerMatch,
  startOrganizerMatch,
  submitOrganizerMatchResult,
  type TournamentMatch
} from "@/lib/tournament-match-data";
import { finalScores, seriesWinner } from "@/lib/tournament-operations";
import "@/components/tournaments/tournaments.css";
import { classNames } from "@/lib/utils";

type Group = { key: string; label: string; matches: TournamentMatch[] };

function hasBothTeams(match: TournamentMatch) {
  return Boolean(
    match.teamA.id && match.teamB.id && !match.teamA.isBye && !match.teamB.isBye && !match.teamA.isTbd && !match.teamB.isTbd
  );
}

function statusOf(match: TournamentMatch) {
  return match.status.toLowerCase();
}

function isClosed(match: TournamentMatch) {
  const status = statusOf(match);
  return status === "finished" || status === "cancelled";
}

function groupMatches(matches: TournamentMatch[]): Group[] {
  const byTime = (left: TournamentMatch, right: TournamentMatch) =>
    (left.scheduledAt ? new Date(left.scheduledAt).getTime() : Infinity) -
      (right.scheduledAt ? new Date(right.scheduledAt).getTime() : Infinity) ||
    left.roundNumber - right.roundNumber ||
    (left.bracketPosition ?? 0) - (right.bracketPosition ?? 0);

  const live = matches.filter((match) => statusOf(match) === "live");
  const ready = matches.filter((match) => !isClosed(match) && statusOf(match) !== "live" && hasBothTeams(match)).sort(byTime);
  const waiting = matches.filter((match) => !isClosed(match) && statusOf(match) !== "live" && !hasBothTeams(match)).sort(byTime);
  const finished = matches.filter((match) => statusOf(match) === "finished").sort((left, right) => byTime(right, left));
  const cancelled = matches.filter((match) => statusOf(match) === "cancelled");

  return [
    { key: "live", label: "Live", matches: live },
    { key: "ready", label: "Ready to play", matches: ready },
    { key: "waiting", label: "Waiting for teams", matches: waiting },
    { key: "finished", label: "Finished", matches: finished },
    { key: "cancelled", label: "Cancelled", matches: cancelled }
  ].filter((group) => group.matches.length > 0);
}

/** Every match as a row; expanding a row gives exactly the actions its state allows. */
export function OrganizerMatches({ canImportStandalone, onChanged, onSetup, onShowAll, selectedMatch, tournament }: {
  selectedMatch: string | null;
  onShowAll: () => void;
  onSetup?: () => void;
  canImportStandalone: boolean;
  onChanged: () => void;
  tournament: OrganizerTournament;
}) {
  const [matches, setMatches] = useState<TournamentMatch[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [openId, setOpenId] = useState<string | null>(selectedMatch);

  const load = useCallback(async () => {
    try {
      setMatches(await getOrganizerTournamentMatches(tournament.id));
      setLoadError(null);
    } catch (caught) {
      setLoadError(apiProblem(caught, "Matches couldn't be loaded.").message);
    }
  }, [tournament.id]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  const editable = tournament.status !== "finished" && tournament.status !== "archived";
  useTournamentLiveRefresh({
    enabled: editable && openId === null,
    hiddenIntervalMs: 0,
    intervalMs: 30_000,
    label: "organizer matches",
    onRefresh: load
  });

  const { controls, filtered, limit, more } = useMatchFilters(matches, () => setOpenId(null));
  const groups = useMemo(() => groupMatches(selectedMatch
    ? filtered.filter((match) => match.id === selectedMatch)
    : filtered), [filtered, selectedMatch]);

  const played = matches?.filter((match) => statusOf(match) === "finished").length ?? 0;
  const needsPlayoffs = tournament.format === "groups_playoff" && !matches?.some((match) => !match.groupId);
  const setupLabel = tournament.format === "round_robin" ? "Schedule & standings"
    : tournament.format === "groups_playoff" ? "Groups & bracket" : "Bracket";

  async function afterChange() {
    await load();
    onChanged();
  }

  return (
    <div className="ui-stack org-stack-lg">
      {loadError ? <p className="ui-alert ui-alert-error" role="alert">{loadError}</p> : null}

      {matches === null && !loadError ? <span aria-hidden="true" className="ui-bone org-block-bone" /> : null}

      {matches !== null && matches.length === 0 ? (
        <EmptyState
          action={onSetup && editable ? (
            <button type="button" className="ui-button ui-button-primary" onClick={onSetup}>{setupLabel}</button>
          ) : undefined}
          detail={onSetup && editable ? `Open ${setupLabel} to generate fixtures for approved teams.` : undefined}
          title="No matches yet."
        />
      ) : null}

      {matches?.length ? (
        <section className="ui-section">
          <div className="ui-section-head">
            <h2 className="ui-section-title">{played} of {matches.length} matches finished</h2>
            {onSetup ? (
              <button type="button" className="ui-button ui-button-ghost ui-button-sm" onClick={onSetup}>
                {needsPlayoffs && played === matches.length && editable ? "Review qualifiers & create playoffs" : setupLabel}
              </button>
            ) : null}
          </div>
          {tournament.status === "live" && played === matches.length && !needsPlayoffs && onSetup ? (
            <p className="ui-muted">All matches are complete. Review the results before finishing the tournament.</p>
          ) : null}
          {selectedMatch ? (
            <div className="ui-row">
              <button type="button" className="ui-button ui-button-quiet ui-button-sm"
                onClick={() => { setOpenId(null); onShowAll(); }}>
                Show all matches
              </button>
              {!groups.length ? <span className="ui-muted">This match is no longer in the bracket.</span> : null}
            </div>
          ) : (
            <>
              {controls}
              {!groups.length ? <span className="ui-muted">No matches found for these filters.</span> : null}
            </>
          )}
        </section>
      ) : null}

      {groups.map((group) => (
        <section className="ui-section" key={group.key}>
          <h2 className="ui-section-title">
            {group.label} <span className="ui-muted org-count">{group.matches.length}</span>
          </h2>
          <ul className="ui-card ui-card-flush org-matches">
            {group.matches.slice(0, limit).map((match) => (
              <MatchRow
                isOpen={openId === match.id}
                key={match.id}
                match={match}
                canEdit={tournament.status !== "finished" && tournament.status !== "archived"}
                onChanged={afterChange}
                onToggle={() => setOpenId((current) => (current === match.id ? null : match.id))}
              />
            ))}
          </ul>
          {more(group.matches.length)}
        </section>
      ))}

      {canImportStandalone ? <OrganizerImport /> : null}
    </div>
  );
}

function SeriesSummary({ match }: { match: TournamentMatch }) {
  const finished = statusOf(match) === "finished";
  const bye = finished && Boolean(match.winnerTeamId) && !hasBothTeams(match);
  const score = finished || statusOf(match) === "live"
    ? `${match.scoreA} – ${match.scoreB}`
    : <span className="ui-muted">vs</span>;

  function teamLabel(team: TournamentMatch["teamA"]) {
    const won = finished && match.winnerTeamId !== null && match.winnerTeamId === team.id;
    return (
      <span className={classNames("org-match-team", won && "is-winner", (team.isTbd || team.isBye) && "is-tbd")}>
        {bye && !team.id ? "—" : team.name}
      </span>
    );
  }

  return (
    <span className="org-match-teams">
      {teamLabel(match.teamA)}
      <span className="org-match-score ui-num">{bye ? "BYE" : score}</span>
      {teamLabel(match.teamB)}
    </span>
  );
}

function MatchRow({
  canEdit,
  isOpen,
  match,
  onChanged,
  onToggle
}: {
  canEdit: boolean;
  isOpen: boolean;
  match: TournamentMatch;
  onChanged: () => Promise<void>;
  onToggle: () => void;
}) {
  const status = statusOf(match);
  const when = status === "finished" ? formatWhen(match.finishedAt) : formatWhen(match.scheduledAt);
  const round = [match.groupName, match.roundName ?? `Round ${match.roundNumber}`].filter(Boolean).join(" · ");

  return (
    <li className={classNames("org-match", isOpen && "is-open")}>
      <button aria-expanded={isOpen} className="org-match-summary" onClick={onToggle} type="button">
        <span className="org-match-round ui-muted">{round}</span>
        <SeriesSummary match={match} />
        <span className="org-match-meta ui-muted">
          {status === "live" ? <span className="ui-pill ui-pill-accent">Live</span> : null}
          {status === "cancelled" ? "Cancelled" : when ?? (isClosed(match) ? "" : "Not scheduled")}
          <span className="ui-muted">BO{match.bestOf}</span>
        </span>
        <ChevronDown aria-hidden="true" className="org-match-chevron" size={16} />
      </button>

      {isOpen ? <MatchActions canEdit={canEdit} key={match.updatedAt ?? match.id} match={match} onChanged={onChanged} /> : null}
    </li>
  );
}

function MatchActions({ canEdit, match, onChanged }: {
  canEdit: boolean;
  match: TournamentMatch;
  onChanged: () => Promise<void>;
}) {
  const status = statusOf(match);
  const ready = hasBothTeams(match);
  const closed = isClosed(match);
  const [scheduledAt, setScheduledAt] = useState(toLocalInput(match.scheduledAt));
  const [scoreA, setScoreA] = useState(String(match.scoreA ?? 0));
  const [scoreB, setScoreB] = useState(String(match.scoreB ?? 0));
  const [isCancelling, setIsCancelling] = useState(false);
  const [cancelReason, setCancelReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [hasGames, setHasGames] = useState(false);
  const [isCorrecting, setIsCorrecting] = useState(false);

  const a = Number(scoreA);
  const b = Number(scoreB);
  const winsNeeded = Math.floor(match.bestOf / 2) + 1;
  const side = seriesWinner(match.bestOf, scoreA, scoreB);
  const winner = side ? match[`team${side}`] : null;
  const resultChanged = a !== match.scoreA || b !== match.scoreB;
  const hasDraft = scoreA === "" || scoreB === "" || resultChanged || scheduledAt !== toLocalInput(match.scheduledAt);
  const formatHint = hasDraft ? "Save or reset your edits first." : "Applies immediately to this match only.";
  const canStart = ready && status !== "live" && !closed;
  const canFinish = Boolean(match.winnerTeamId) && !closed;

  // The version every action sends back, so a change someone else made first is refused, not overwritten (#151).
  const version = match.updatedAt ?? undefined;

  async function run(action: () => Promise<unknown>, fallback: string) {
    if (!canEdit || isMutating) return false;
    setIsMutating(true);
    setError(null);

    try {
      await action();
      await onChanged();
      return true;
    } catch (caught) {
      const problem = apiProblem(caught, fallback);
      setError([problem.message, ...problem.fieldErrors.map((item) => item.message)].filter(Boolean).join(" "));
      if (isStaleState(caught)) {
        // Someone changed the match first: show it as it is now.
        void onChanged();
      }
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  function saveResult(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();

    if (winner?.id && (!isCorrecting || resultChanged)) {
      void run(
        () => submitOrganizerMatchResult(match.id, {
          expectedUpdatedAt: version,
          scoreA: a,
          scoreB: b,
          winnerTeamId: winner.id as string
        }),
        "The result couldn't be saved."
      ).then((saved) => { if (saved) setIsCorrecting(false); });
    }
  }

  function saveSchedule(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const iso = fromLocalInput(scheduledAt);

    if (iso) {
      void run(() => scheduleOrganizerMatch(match.id, { expectedUpdatedAt: version, scheduledAt: iso }), "The time couldn't be saved.");
    }
  }

  if (!canEdit || (closed && !isCorrecting)) {
    return (
      <div className="org-match-panel">
        <p className="ui-muted">
          {status === "cancelled"
            ? match.cancellationReason
              ? `Cancelled: ${match.cancellationReason}`
              : "This match was cancelled."
            : status === "finished" ? (ready
              ? `${match.winnerTeamName ?? "The winner"} won ${Math.max(match.scoreA, match.scoreB)}–${Math.min(match.scoreA, match.scoreB)}.`
              : `${match.winnerTeamName ?? "The seeded team"} advanced by bye.`)
            : "This match is closed for editing."}
        </p>
        {canEdit && status === "cancelled" ? (
          <button type="button" className="ui-button ui-button-ghost ui-button-sm" disabled={isMutating}
            onClick={() => void run(() => restoreOrganizerMatch(match.id, { expectedUpdatedAt: version }),
              "The match couldn't be restored.")}>Restore match</button>
        ) : null}
        {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}
        {canEdit && status === "finished" && ready ? (
          <button className="ui-button ui-button-ghost ui-button-sm" onClick={() => setIsCorrecting(true)} type="button">
            Correct result
          </button>
        ) : null}
        {status === "finished" && ready ? <OrganizerMatchGames match={match} /> : null}
      </div>
    );
  }

  return (
    <div className="org-match-panel">
      {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}

      {!closed ? (
        <fieldset className="ui-row org-choice-row" aria-label="Series format">
          <span className="ui-label">Series</span>
          {[1, 3, 5].map((bestOf) => (
            <button
              aria-pressed={bestOf === match.bestOf}
              className={classNames("ui-button ui-button-sm", bestOf === match.bestOf ? "ui-button-primary" : "ui-button-ghost")}
              disabled={isMutating || hasGames || hasDraft}
              key={bestOf}
              onClick={() => {
                if (bestOf !== match.bestOf) {
                  void run(() => changeOrganizerMatchFormat(match.id, bestOf, version), "The series format couldn't be saved.");
                }
              }}
              type="button"
            >
              BO{bestOf}
            </button>
          ))}
          {hasDraft ? (
            <button type="button" className="ui-button ui-button-quiet ui-button-sm" disabled={isMutating}
              onClick={() => {
                setScheduledAt(toLocalInput(match.scheduledAt));
                setScoreA(String(match.scoreA));
                setScoreB(String(match.scoreB));
                setError(null);
              }}>
              Reset edits
            </button>
          ) : null}
          <span className="ui-field-hint">
            {hasGames ? "Locked after game import." : formatHint}
          </span>
        </fieldset>
      ) : null}

      {ready ? (
        <form className="org-result" onSubmit={saveResult}>
          <fieldset className="ui-row org-choice-row" aria-label="Fill final score">
            <span className="ui-label">Result</span>
            {finalScores(match.bestOf).map(([left, right]) => (
              <button
                aria-label={`${match.teamA.name} ${left}, ${match.teamB.name} ${right}`}
                aria-pressed={Boolean(winner) && a === left && b === right}
                className="ui-button ui-button-ghost ui-button-sm ui-num"
                disabled={isMutating}
                key={`${left}-${right}`}
                onClick={() => {
                  setScoreA(String(left));
                  setScoreB(String(right));
                }}
                type="button"
              >
                {left}–{right}
              </button>
            ))}
          </fieldset>
          <div className="org-result-row">
            <label className="org-result-team">
              <span>{match.teamA.name}</span>
              <input
                aria-label={`${match.teamA.name} games won`}
                className="ui-input org-score-input"
                disabled={isMutating}
                max={winsNeeded}
                min={0}
                onChange={(event) => setScoreA(event.target.value)}
                type="number"
                value={scoreA}
              />
            </label>
            <span className="ui-muted">–</span>
            <label className="org-result-team">
              <input
                aria-label={`${match.teamB.name} games won`}
                className="ui-input org-score-input"
                disabled={isMutating}
                max={winsNeeded}
                min={0}
                onChange={(event) => setScoreB(event.target.value)}
                type="number"
                value={scoreB}
              />
              <span>{match.teamB.name}</span>
            </label>
            <button className="ui-button ui-button-primary ui-button-sm" disabled={isMutating || !winner || (isCorrecting && !resultChanged)} type="submit">
              {isCorrecting ? "Save correction" : "Save result"}
            </button>
            {isCorrecting ? (
              <button
                className="ui-button ui-button-quiet ui-button-sm"
                disabled={isMutating}
                onClick={() => {
                  setScoreA(String(match.scoreA));
                  setScoreB(String(match.scoreB));
                  setError(null);
                  setIsCorrecting(false);
                }}
                type="button"
              >
                Cancel
              </button>
            ) : null}
          </div>
          <span className="ui-field-hint">
            {winner
              ? `${winner.name} wins ${Math.max(a, b)}–${Math.min(a, b)}.`
              : `Enter the final score. The first team to ${winsNeeded} ${winsNeeded === 1 ? "win" : "wins"} takes the series.`}
          </span>
        </form>
      ) : (
        <p className="ui-muted">Results and game imports open once both teams are known.</p>
      )}

      {ready ? <OrganizerMatchGames match={match} onRecordedChange={setHasGames} /> : null}

      {!closed ? <div className="org-match-tools">
        <form className="org-schedule" onSubmit={saveSchedule}>
          <input
            aria-label="Match time"
            className="ui-input"
            disabled={isMutating || status === "live"}
            onChange={(event) => setScheduledAt(event.target.value)}
            onClick={openDateTimePicker}
            type="datetime-local"
            value={scheduledAt}
          />
          <button
            className="ui-button ui-button-ghost ui-button-sm"
            disabled={isMutating || status === "live" || !scheduledAt || scheduledAt === toLocalInput(match.scheduledAt)}
            type="submit"
          >
            {match.scheduledAt ? "Reschedule" : "Schedule"}
          </button>
        </form>

        <div className="ui-row org-match-buttons">
          {canStart ? (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isMutating}
              onClick={() => void run(() => startOrganizerMatch(match.id, { expectedUpdatedAt: version }), "The match couldn't be started.")}
              type="button"
            >
              Mark live
            </button>
          ) : null}
          {canFinish ? (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isMutating}
              onClick={() => void run(() => finishOrganizerMatch(match.id, { expectedUpdatedAt: version }), "The match couldn't be finished.")}
              type="button"
            >
              Finish match
            </button>
          ) : null}
          {!isCancelling ? (
            <button className="ui-button ui-button-quiet ui-button-sm org-danger-text" onClick={() => setIsCancelling(true)} type="button">
              Cancel match
            </button>
          ) : null}
        </div>
      </div> : null}

      {isCancelling ? (
        <form
          className="org-cancel"
          onSubmit={(event) => {
            event.preventDefault();
            void run(() => cancelOrganizerMatch(match.id, {
              expectedUpdatedAt: version,
              reason: cancelReason.trim() || undefined
            }), "The match couldn't be cancelled.");
          }}
        >
          <input
            aria-label="Reason for cancelling"
            autoFocus
            className="ui-input"
            maxLength={500}
            onChange={(event) => setCancelReason(event.target.value)}
            placeholder="Reason (optional)"
            value={cancelReason}
          />
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => setIsCancelling(false)} type="button">
            Keep match
          </button>
          <button className="ui-button ui-button-danger ui-button-sm" disabled={isMutating} type="submit">
            Cancel match
          </button>
        </form>
      ) : null}
    </div>
  );
}
