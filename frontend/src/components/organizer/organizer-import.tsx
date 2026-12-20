"use client";

import { useCallback, useState } from "react";
import type { SubmitEvent } from "react";

import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { apiProblem, formatWhen } from "@/components/organizer/organizer-shared";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { importErrorCode, importErrorText } from "@/lib/linked-match-game-data";
import {
  createMatchImport,
  getMatchImportEvents,
  getMatchImportJob,
  retryMatchImportJob,
  type MatchImportJob,
  type MatchImportStatus
} from "@/lib/match-import-data";

const statusText: Record<MatchImportStatus, string> = {
  error: "Failed",
  processing: "Importing…",
  queued: "Queued",
  ready: "Imported"
};

const statusPill: Record<MatchImportStatus, string> = {
  error: "ui-pill ui-pill-accent",
  processing: "ui-pill ui-pill-warn",
  queued: "ui-pill ui-pill-warn",
  ready: "ui-pill ui-pill-ok"
};

function validate(value: string) {
  const trimmed = value.trim();

  if (!trimmed) return null;
  if (!/^\d+$/.test(trimmed)) return "Match IDs are digits only.";
  if (trimmed.length > 20 || Number(trimmed) <= 0) return "That isn't a valid match ID.";
  return null;
}

/** Our own sentence per error code, so provider wording and raw codes never reach the page. */
function jobErrorText(code: string | null) {
  const known = importErrorCode(code);
  return known ? importErrorText(known) : "OpenDota couldn't provide this match. Retry it, or check the match ID.";
}

/** Import one Dota game's stats from OpenDota by match ID, and follow the job until it finishes. */
export function OrganizerImport() {
  const [matchId, setMatchId] = useState("");
  const [job, setJob] = useState<MatchImportJob | null>(null);
  const [error, setError] = useOrganizerFeedback();
  const [isSubmitting, setIsSubmitting] = useState(false);
  const validation = validate(matchId);
  const isActive = job?.status === "queued" || job?.status === "processing";
  const jobId = job?.id ?? null;

  const refresh = useCallback(async () => {
    if (!jobId) return;
    const [next, events] = await Promise.all([getMatchImportJob(jobId), getMatchImportEvents(jobId)]);
    setJob({ ...next, events: events.length > 0 ? events : next.events });
  }, [jobId]);

  useTournamentLiveRefresh({
    enabled: Boolean(jobId && isActive),
    hiddenIntervalMs: 60_000,
    intervalMs: 4_000,
    label: "match import job",
    onRefresh: refresh
  });

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const trimmed = matchId.trim();

    if (!trimmed || validation) return;

    setIsSubmitting(true);
    setError(null);

    try {
      const created = await createMatchImport({ dotaMatchId: trimmed });
      const events = created.id ? await getMatchImportEvents(created.id) : created.events;
      setJob({ ...created, events: events.length > 0 ? events : created.events });
      setMatchId("");
    } catch (error_) {
      const problem = apiProblem(error_, "The import couldn't be started.");
      setError([problem.message, ...problem.fieldErrors.map((item) => item.message)].filter(Boolean).join(" "));
    } finally {
      setIsSubmitting(false);
    }
  }

  async function retry() {
    if (!job?.id) return;

    setIsSubmitting(true);
    setError(null);

    try {
      const retried = await retryMatchImportJob(job.id);
      const events = await getMatchImportEvents(retried.id);
      setJob({ ...retried, events: events.length > 0 ? events : retried.events });
    } catch (error_) {
      setError(apiProblem(error_, "The retry couldn't be started.").message);
    } finally {
      setIsSubmitting(false);
    }
  }

  return (
    <section className="ui-section org-import">
      <div>
        <h2 className="ui-section-title">Import game stats</h2>
        <p className="ui-section-desc">Pull a played game from OpenDota by its match ID to add hero and player stats.</p>
      </div>

      <form className="org-import-form" onSubmit={submit}>
        <input
          aria-describedby="org-import-hint"
          aria-label="Dota match ID"
          className="ui-input"
          disabled={isSubmitting}
          inputMode="numeric"
          onChange={(event) => setMatchId(event.target.value)}
          placeholder="Dota match ID, e.g. 7891234567"
          value={matchId}
        />
        <button className="ui-button ui-button-ghost" disabled={isSubmitting || !matchId.trim() || Boolean(validation)} type="submit">
          {isSubmitting ? "Starting…" : "Import"}
        </button>
      </form>
      {validation ? <p className="org-field-error" id="org-import-hint">{validation}</p> : null}
      {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}

      {job ? (
        <div className="ui-card org-import-job">
          <div className="ui-row org-import-job-head">
            <span className="ui-mono">Match {job.dotaMatchId}</span>
            <span className={statusPill[job.status]}>{statusText[job.status]}</span>
            {job.status === "error" ? (
              <button className="ui-button ui-button-ghost ui-button-sm" disabled={isSubmitting} onClick={() => void retry()} type="button">
                Retry
              </button>
            ) : null}
          </div>
          {job.status === "error" ? (
            <p className="ui-muted">{jobErrorText(job.errorCode)}</p>
          ) : null}
          {job.events.length > 0 ? (
            <ol className="org-import-events">
              {job.events.map((item) => (
                <li key={item.id}>
                  <span>{item.message ?? statusText[item.eventType] ?? item.eventType}</span>
                  <span className="ui-muted">{formatWhen(item.createdAt)}</span>
                </li>
              ))}
            </ol>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}
