"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { ImportActivity, rowNote } from "@/components/analytics/personal/own-match-imports-panel";
import { formatCount, formatDuration, formatPlayedAt, sideLabel } from "@/components/analytics/personal/personal-analytics-format";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { Section } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import type { OwnMatchImports } from "@/hooks/use-own-match-imports";
import { ownGamePath } from "@/lib/own-game-data";
import type { OwnMatchImport } from "@/lib/own-match-import-data";
import { getPersonalMatchHistory, type PersonalRecentMatch } from "@/lib/personal-analytics-data";

type HistoryItem = Readonly<{ match: PersonalRecentMatch; job?: OwnMatchImport }>;

function DetailStatus({ match, job }: HistoryItem) {
  if (job && job.status !== "ready") {
    const status = { error: "Details failed", queued: "Details queued", processing: "Importing details" };
    return <span className="ui-muted">{status[job.status]} {rowNote(job)}</span>;
  }
  if (!match.matchGameId) {
    return <span className="ui-muted">Personal stats</span>;
  }
  return (
    <span className="ui-muted" title={job ? rowNote(job) ?? undefined : undefined}>
      {match.parsed ? "Full stats" : "Basic stats"}
    </span>
  );
}

function HistoryRow({ match, job }: HistoryItem) {
  const href = match.matchGameId && match.dotaMatchId ? ownGamePath(match.dotaMatchId) : null;
  const label = `Match ${match.dotaMatchId}`;
  const stats = [
    match.side ? sideLabel[match.side] : null,
    match.gpm === null ? null : `${match.gpm} GPM`,
    match.xpm === null ? null : `${match.xpm} XPM`
  ].filter(Boolean).join(" · ");
  return (
    <li {...rowNavigation} className="an-imports-row an-history-row">
      <span className="an-history-hero">
        <HeroIcon iconUrl={match.heroIconUrl} name={match.heroName} size={28} />
        {match.heroName ?? "Unknown hero"}
      </span>
      <span className="ui-muted">{formatPlayedAt(match.playedAt, true)}</span>
      <span className="ui-mono">
        {match.won === null ? "—" : <strong className={match.won ? "an-history-win" : "an-history-loss"}>{match.won ? "Win" : "Loss"}</strong>}
        {" · "}{formatCount(match.kills)}/{formatCount(match.deaths)}/{formatCount(match.assists)}
        {" · "}{formatDuration(match.durationSeconds)}
        {stats ? <small className="an-history-stats ui-muted">{stats}</small> : null}
      </span>
      <span className="an-imports-id">
        {href ? <Link className="an-imports-link" data-row-link href={href} prefetch={false}>{label}</Link> : label}
        {" · "}<DetailStatus match={match} job={job} />
      </span>
    </li>
  );
}

/** Saved games are independent of analytics filters and the bounded replay worker queue. */
export function PersonalHistoryPanel({ imports }: Readonly<{ imports: OwnMatchImports }>) {
  const [page, setPage] = useState(0);
  const jobs = new Map(imports.rows?.map((row) => [row.dotaMatchId, row]));
  const previousReady = useRef<Set<string> | null>(null);
  const { data, error, reload } = useAnalyticsResource({
    enabled: true,
    errorMessage: () => "Your saved games couldn't be loaded.",
    key: String(page),
    load: (signal) => getPersonalMatchHistory(page, signal)
  });

  // Only refresh when a new detail finishes. A rolling list can stay at 100 ready jobs.
  useEffect(() => {
    if (!imports.rows) {
      return;
    }
    const ready = imports.rows.filter((row) => row.status === "ready").map((row) => row.dotaMatchId);
    const previous = previousReady.current;
    previousReady.current = new Set(ready);
    if (previous && ready.some((id) => !previous.has(id))) {
      reload();
    }
  }, [imports.rows, reload]);

  function content() {
    if (error) {
      return <PanelError message={error} onRetry={page ? () => setPage(0) : reload} />;
    }
    if (!data) {
      return <PanelLoading label="Loading saved games" />;
    }
    if (!data.total) {
      return <p className="ui-muted">No saved games yet. Choose Import full history to load your public games.</p>;
    }
    const first = page * data.size;
    const last = first + data.games.length;
    return (
      <>
        <p className="ui-muted" data-testid="history-total">
          <strong>{formatCount(data.total)} saved {data.total === 1 ? "game" : "games"}</strong>
          {" · "}{formatCount(data.withDetails)} with match details
          {" · "}{formatCount(data.total - data.withDetails)} with personal stats only
        </p>
        {data.total > data.size ? (
          <nav aria-label="Saved games" className="an-history-pages">
            <button type="button" className="ui-button ui-button-quiet ui-button-sm" disabled={!page}
              onClick={() => setPage(page - 1)}>Previous</button>
            <span className="ui-muted">{first + 1}–{last} of {formatCount(data.total)}</span>
            <button type="button" className="ui-button ui-button-quiet ui-button-sm" disabled={last >= data.total}
              onClick={() => setPage(page + 1)}>Next</button>
          </nav>
        ) : null}
        <ul className="ui-card ui-card-flush an-imports-list" data-testid="saved-games">
          {data.games.map((game) => (
            <HistoryRow key={game.dotaMatchId} match={game} job={jobs.get(game.dotaMatchId ?? "")} />
          ))}
        </ul>
      </>
    );
  }

  return (
    <Section className="an-imports" title="Your imports"
      description="All saved games, newest first. Analytics filters do not change this list.">
      <ImportActivity imports={imports} visibleIds={new Set(data?.games.map((game) => game.dotaMatchId ?? ""))} />
      {content()}
    </Section>
  );
}
