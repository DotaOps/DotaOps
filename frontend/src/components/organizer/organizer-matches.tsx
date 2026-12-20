"use client";

import { ChevronDown } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import type { SubmitEvent } from "react";

import { TournamentTeamLink } from "@/components/tournaments/tournament-team-link";
import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { OrganizerImport } from "@/components/organizer/organizer-import";
import { OrganizerMatchGames } from "@/components/organizer/organizer-match-games";
import { apiProblem, tournamentSetup, formatWhen } from "@/components/organizer/organizer-shared";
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
  const finished = matches.filter((match) => statusOf(match) === "finished").sort((left, right) => -byTime(left, right));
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
export function OrganizerMatches({ canImportStandalone, canManage, onChanged, onShowAll, selectedMatch, tournament }: Readonly<{
  selectedMatch: string | null;
  onShowAll: () => void;
  canManage: boolean;
  canImportStandalone: boolean;
  onChanged: () => void;
  tournament: OrganizerTournament;
}>) {
  const [matches, setMatches] = useState<TournamentMatch[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [openId, setOpenId] = useState<string | null>(selectedMatch);

  const load = useCallback(async () => {
    try {
      setMatches(await getOrganizerTournamentMatches(tournament.id));
      setLoadError(null);
    } catch (error_) {
      setLoadError(apiProblem(error_, "Matches couldn't be loaded.").message);
    }
  }, [tournament.id]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  const canEdit = tournament.status === "live";
  const canPrepare = tournament.status !== "finished" && tournament.status !== "archived";
  useTournamentLiveRefresh({
    enabled: canPrepare && openId === null,
    hiddenIntervalMs: 0,
    intervalMs: 30_000,
    label: "organizer matches",
    onRefresh: load
  });

  const { controls, filtered, limit, more } = useMatchFilters(matches, () => setOpenId(null));
  const groups = useMemo(() => groupMatches(selectedMatch
    ? filtered.filter((match) => match.id === selectedMatch)
    : filtered), [filtered, selectedMatch]);

  const playable = matches?.filter((match) => statusOf(match) !== "finished" || hasBothTeams(match)) ?? [];
  const played = playable.filter((match) => statusOf(match) === "finished").length;
  const needsPlayoffs = tournament.format === "groups_playoff" && !matches?.some((match) => !match.groupId);
  const setupLabel = tournamentSetup[tournament.format];

  async function afterChange() {
    await load();
    onChanged();
  }

  return (
    <div className="ui-stack org-stack-lg">
      {loadError && <p className="ui-alert ui-alert-error" role="alert">{loadError}</p>}

      {matches === null && !loadError && <span aria-hidden="true" className="ui-bone org-block-bone" />}

      {matches !== null && matches.length === 0 && (
        <EmptyState
          detail={canManage && canPrepare ? `Open ${setupLabel} to generate fixtures for approved teams.` : undefined}
          title="No matches yet."
        />
      )}

      {!!matches?.length && (
        <section className="ui-section">
          <div className="ui-section-head">
            <h2 className="ui-section-title">{played} of {playable.length} matches finished</h2>
          </div>
          {canPrepare && !canEdit && (
            <p className="ui-alert">Select Start tournament to manage matches, enter results and link games.</p>
          )}
          {canManage && canEdit && played === playable.length && (
            <p className="ui-muted">{needsPlayoffs
              ? "Group matches are complete. Review qualifiers and generate the playoffs in Groups & bracket."
              : "All matches are complete. Review the results before finishing the tournament."}</p>
          )}
          {selectedMatch ? (
            <div className="ui-row">
              <button type="button" className="ui-button ui-button-quiet ui-button-sm"
                onClick={() => { setOpenId(null); onShowAll(); }}>
                Show all matches
              </button>
              {!groups.length && <span className="ui-muted">This match is no longer in the bracket.</span>}
            </div>
          ) : (
            <>
              {controls}
              {!groups.length && <span className="ui-muted">No matches found for these filters.</span>}
            </>
          )}
        </section>
      )}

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
                canEdit={canEdit}
                onChanged={afterChange}
                onToggle={() => setOpenId((current) => (current === match.id ? null : match.id))}
              />
            ))}
          </ul>
          {more(group.matches.length)}
        </section>
      ))}

      {canEdit && canImportStandalone && <OrganizerImport />}
    </div>
  );
}

function SeriesSummary({ match }: Readonly<{ match: TournamentMatch }>) {
  const finished = statusOf(match) === "finished";
  const bye = finished && Boolean(match.winnerTeamId) && !hasBothTeams(match);
  const score = finished || statusOf(match) === "live"
    ? `${match.scoreA} – ${match.scoreB}`
    : <span className="ui-muted">vs</span>;

  function teamLabel(team: TournamentMatch["teamA"]) {
    if (bye && !team.id) return <span className="org-match-team is-tbd">—</span>;
    const won = finished && match.winnerTeamId !== null && match.winnerTeamId === team.id;
    return (
      <span className={classNames("org-match-team", won && "is-winner", (team.isTbd || team.isBye) && "is-tbd")}>
        {team.id ? <TournamentTeamLink teamId={team.id} slug={team.slug}>{team.name}</TournamentTeamLink> : team.name}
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
}: Readonly<{
  canEdit: boolean;
  isOpen: boolean;
  match: TournamentMatch;
  onChanged: () => Promise<void>;
  onToggle: () => void;
}>) {
  const status = statusOf(match);
  const when = status === "finished" ? formatWhen(match.finishedAt) : null;
  const round = [match.groupName ?? match.stageName, match.roundName ?? `Round ${match.roundNumber}`].filter(Boolean).join(" · ");

  return (
    <li className={classNames("org-match", isOpen && "is-open")}>
      <div className="org-match-summary">
        <span className="org-match-round ui-muted">{round}</span>
        <SeriesSummary match={match} />
        <span className="org-match-meta ui-muted">
          {status === "live" ? <span className="ui-pill ui-pill-accent">Live</span> : null}
          {status === "cancelled" ? "Cancelled" : when}
          <span className="ui-muted">BO{match.bestOf}</span>
        </span>
        <button aria-expanded={isOpen} className="org-match-toggle" onClick={onToggle} type="button"
          aria-label={`Manage ${match.teamA.name} vs ${match.teamB.name}`}>
          <ChevronDown aria-hidden="true" className="org-match-chevron" size={16} />
        </button>
      </div>

      {isOpen ? <MatchActions canEdit={canEdit} key={match.updatedAt ?? match.id} match={match} onChanged={onChanged} /> : null}
    </li>
  );
}

function closedMatchSummary(match: TournamentMatch, ready: boolean) {
  const status = statusOf(match);
  if (status === "cancelled") {
    return match.cancellationReason ? `Cancelled: ${match.cancellationReason}` : "This match was cancelled.";
  }
  if (status !== "finished") return "This match is closed for editing.";
  if (!ready) return `${match.winnerTeamName ?? "The seeded team"} advanced by bye.`;
  return `${match.winnerTeamName ?? "The winner"} won ${Math.max(match.scoreA, match.scoreB)}–${Math.min(match.scoreA, match.scoreB)}.`;
}

function scoreDraft(match: TournamentMatch, scoreA: string, scoreB: string) {
  const a = Number(scoreA);
  const b = Number(scoreB);
  const winsNeeded = Math.floor(match.bestOf / 2) + 1;
  const winUnit = winsNeeded === 1 ? "win" : "wins";
  const side = seriesWinner(match.bestOf, scoreA, scoreB);
  const winner = side ? match[`team${side}`] : null;
  const resultChanged = a !== match.scoreA || b !== match.scoreB;
  const hasDraft = scoreA === "" || scoreB === "" || resultChanged;
  const formatHint = hasDraft ? "Save or reset your edits first." : "Applies immediately to this match only.";
  return { a, b, formatHint, hasDraft, resultChanged, winner, winsNeeded, winUnit };
}

function MatchActions({ canEdit, match, onChanged }: Readonly<{
  canEdit: boolean;
  match: TournamentMatch;
  onChanged: () => Promise<void>;
}>) {
  const status = statusOf(match);
  const ready = hasBothTeams(match);
  const closed = isClosed(match);
  const [scoreA, setScoreA] = useState(String(match.scoreA ?? 0));
  const [scoreB, setScoreB] = useState(String(match.scoreB ?? 0));
  const [isCancelling, setIsCancelling] = useState(false);
  const [cancelReason, setCancelReason] = useState("");
  const [error, setError] = useOrganizerFeedback();
  const [isMutating, setIsMutating] = useState(false);
  const [hasGames, setHasGames] = useState(false);
  const [isCorrecting, setIsCorrecting] = useState(false);

  const { a, b, formatHint, hasDraft, resultChanged, winner, winsNeeded, winUnit } = scoreDraft(match, scoreA, scoreB);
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
    } catch (error_) {
      const problem = apiProblem(error_, fallback);
      setError([problem.message, ...problem.fieldErrors.map((item) => item.message)].filter(Boolean).join(" "));
      if (isStaleState(error_)) {
        // Someone changed the match first: show it as it is now.
        void onChanged();
      }
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  function saveResult(event: SubmitEvent<HTMLFormElement>) {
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

  if (!canEdit || (closed && !isCorrecting)) {
    return (
      <div className="org-match-panel">
        <p className="ui-muted">
          {closedMatchSummary(match, ready)}
        </p>
        {canEdit && status === "cancelled" && (
          <button type="button" className="ui-button ui-button-ghost ui-button-sm" disabled={isMutating}
            onClick={() => void run(() => restoreOrganizerMatch(match.id, { expectedUpdatedAt: version }),
              "The match couldn't be restored.")}>Restore match</button>
        )}
        {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}
        {canEdit && status === "finished" && ready && (
          <button className="ui-button ui-button-ghost ui-button-sm" onClick={() => setIsCorrecting(true)} type="button">
            Correct result
          </button>
        )}
        {canEdit && status === "finished" && ready && <OrganizerMatchGames match={match} />}
      </div>
    );
  }

  return (
    <div className="org-match-panel">
      {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}

      {!closed && (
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
          {hasDraft && (
            <button type="button" className="ui-button ui-button-quiet ui-button-sm" disabled={isMutating}
              onClick={() => {
                setScoreA(String(match.scoreA));
                setScoreB(String(match.scoreB));
                setError(null);
              }}>
              Reset edits
            </button>
          )}
          <span className="ui-field-hint">
            {hasGames ? "Locked after game import." : formatHint}
          </span>
        </fieldset>
      )}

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
            {isCorrecting && (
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
            )}
          </div>
          <span className="ui-field-hint">
            {winner
              ? `${winner.name} wins ${Math.max(a, b)}–${Math.min(a, b)}.`
              : `Enter the final score. The first team to ${winsNeeded} ${winUnit} takes the series.`}
          </span>
        </form>
      ) : (
        <p className="ui-muted">Results and game imports open once both teams are known.</p>
      )}

      {ready && <OrganizerMatchGames match={match} onRecordedChange={setHasGames} />}

      {!closed && <div className="org-match-tools">
        <div className="ui-row org-match-buttons">
          {canStart && (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isMutating}
              onClick={() => void run(() => startOrganizerMatch(match.id, { expectedUpdatedAt: version }), "The match couldn't be started.")}
              type="button"
            >
              Mark live
            </button>
          )}
          {canFinish && (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isMutating}
              onClick={() => void run(() => finishOrganizerMatch(match.id, { expectedUpdatedAt: version }), "The match couldn't be finished.")}
              type="button"
            >
              Finish match
            </button>
          )}
          {ready && !isCancelling && (
            <button className="ui-button ui-button-quiet ui-button-sm org-danger-text" onClick={() => setIsCancelling(true)} type="button">
              Cancel match
            </button>
          )}
        </div>
      </div>}

      {isCancelling && (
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
      )}
    </div>
  );
}
