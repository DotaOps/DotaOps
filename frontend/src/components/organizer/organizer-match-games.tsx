"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { SubmitEvent } from "react";

import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { formatWhen } from "@/components/organizer/organizer-shared";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import {
  dotaMatchIdProblem,
  formatDuration,
  freeGameNumbers,
  importErrorText,
  importWaitingText,
  isImportActive,
  linkedGameActionError,
  linkMatchGame,
  linkMatchSeries,
  listLinkedMatchGames,
  needsSidePick,
  parseSeriesMatchIds,
  pickLinkedGameSides,
  sideSourceText,
  unlinkMatchGame,
  type LinkedMatchGame
} from "@/lib/linked-match-game-data";
import { retryMatchImportJob, type MatchImportStatus } from "@/lib/match-import-data";
import type { MatchTeam, TournamentMatch } from "@/lib/tournament-match-data";

type LinkMode = "game" | "series";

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

function teamName(match: TournamentMatch, teamId: string | null) {
  if (!teamId) return null;
  if (teamId === match.teamA.id) return match.teamA.name;
  if (teamId === match.teamB.id) return match.teamB.name;
  return "Another team";
}

/**
 * OpenDota games of one series: link them one at a time or all at once, follow each import, settle the sides
 * when DotaOps can't, retry and unlink. Imports run in the backend worker, so the list polls while one is active.
 */
export function OrganizerMatchGames({ match, onRecordedChange }: Readonly<{
  match: TournamentMatch;
  onRecordedChange?: (recorded: boolean) => void;
}>) {
  const [games, setGames] = useState<LinkedMatchGame[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useOrganizerFeedback();
  const [busy, setBusy] = useState<string | null>(null);
  const loadVersion = useRef(0);

  const load = useCallback(async () => {
    const version = ++loadVersion.current;
    try {
      const current = await listLinkedMatchGames(match.id);
      if (version !== loadVersion.current) return;
      setGames(current);
      onRecordedChange?.(current.length > 0);
      setLoadError(null);
    } catch (error_) {
      if (version !== loadVersion.current) return;
      setLoadError(linkedGameActionError(error_, "The games of this series couldn't be loaded."));
      throw error_;
    }
  }, [match.id, onRecordedChange]);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  const linked = useMemo(() => (games ?? []).filter((game) => game.dotaMatchId), [games]);
  const free = useMemo(() => freeGameNumbers(games ?? [], match.bestOf), [games, match.bestOf]);
  const hasActive = linked.some(isImportActive);

  useTournamentLiveRefresh({
    enabled: hasActive,
    hiddenIntervalMs: 60_000,
    intervalMs: 4_000,
    label: "linked match games",
    onRefresh: load
  });

  /** Runs one mutation; returns true when it succeeded. The list is reloaded either way. */
  async function run(key: string, action: () => Promise<unknown>, fallback: string) {
    setBusy(key);
    setActionError(null);

    try {
      await action();
      return true;
    } catch (error_) {
      setActionError(linkedGameActionError(error_, fallback));
      return false;
    } finally {
      await load().catch(() => undefined);
      setBusy(null);
    }
  }

  return (
    <section aria-labelledby={`org-games-${match.id}`} className="org-games">
      <div className="org-games-head">
        <span className="ui-label" id={`org-games-${match.id}`}>
          Games
        </span>
        <span className="ui-muted">
          {games === null ? "" : `${linked.length} of ${match.bestOf} linked to OpenDota`}
        </span>
      </div>

      {loadError ? (
        <p className="ui-alert ui-alert-error" role="alert">
          {loadError}{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => void load().catch(() => undefined)} type="button">
            Try again
          </button>
        </p>
      ) : null}
      {actionError ? <p className="ui-alert ui-alert-error" role="alert">{actionError}</p> : null}

      {games === null && !loadError ? <span aria-hidden="true" className="ui-bone org-games-bone" /> : null}

      {games !== null && linked.length === 0 ? (
        <p className="ui-muted org-games-empty">
          No games linked yet. Link each played game by its Dota match ID to import hero and player stats.
        </p>
      ) : null}

      {linked.length > 0 ? (
        <ol className="org-games-list">
          {linked.map((game) => (
            <GameRow
              busy={busy}
              game={game}
              key={game.gameId || game.gameNumber}
              match={match}
              onPick={(teamId) =>
                run(`sides-${game.gameNumber}`, () => pickLinkedGameSides(match.id, game.gameNumber, teamId), "The sides couldn't be saved.")
              }
              onRetry={(importId) => run(`retry-${game.gameNumber}`, () => retryMatchImportJob(importId), "The retry couldn't be started.")}
              onUnlink={() => run(`unlink-${game.gameNumber}`, () => unlinkMatchGame(match.id, game.gameNumber), "The game couldn't be unlinked.")}
            />
          ))}
        </ol>
      ) : null}

      {games !== null && free.length > 0 ? (
        <LinkForm
          busy={busy !== null}
          freeGames={free}
          match={match}
          onLinkGame={(input) => run("link", () => linkMatchGame(match.id, input), "The game couldn't be linked.")}
          onLinkSeries={(ids) => run("link", () => linkMatchSeries(match.id, ids), "The games couldn't be linked.")}
        />
      ) : null}
    </section>
  );
}

function GameRow({
  busy,
  game,
  match,
  onPick,
  onRetry,
  onUnlink
}: Readonly<{
  busy: string | null;
  game: LinkedMatchGame;
  match: TournamentMatch;
  onPick: (teamId: string) => Promise<boolean>;
  onRetry: (importId: string) => Promise<boolean>;
  onUnlink: () => Promise<boolean>;
}>) {
  const [confirmUnlink, setConfirmUnlink] = useState(false);
  const state = game.matchImport;
  const status = state?.status ?? null;
  const isProcessing = status === "processing";
  const isBusy = busy !== null;
  const radiant = teamName(match, game.radiantTeamId);
  const dire = teamName(match, game.direTeamId);
  const winner = status === "ready" ? teamName(match, game.winnerTeamId) : null;
  const duration = status === "ready" ? formatDuration(game.durationSeconds) : null;
  const source = sideSourceText(game.sideSource);
  const waiting = importWaitingText(state);
  const pickTeams = [match.teamA, match.teamB].filter((team): team is MatchTeam & { id: string } => Boolean(team.id));

  return (
    <li className="org-game">
      <div className="org-game-head">
        <span className="org-game-number">Game {game.gameNumber}</span>
        <span className="ui-mono ui-muted">{game.dotaMatchId}</span>
        {status ? (
          <span className={statusPill[status]}>{statusText[status]}</span>
        ) : (
          <span className="ui-pill">Not imported</span>
        )}
        <span className="org-game-actions">
          {status === "error" && state?.id && (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isBusy}
              onClick={() => void onRetry(state.id)}
              type="button"
            >
              {busy === `retry-${game.gameNumber}` ? "Retrying…" : "Retry"}
            </button>
          )}
          {!confirmUnlink && (
            <button
              className="ui-button ui-button-quiet ui-button-sm org-danger-text"
              disabled={isBusy || isProcessing}
              onClick={() => setConfirmUnlink(true)}
              title={isProcessing ? "Wait until this import finishes." : undefined}
              type="button"
            >
              Unlink
            </button>
          )}
        </span>
      </div>

      {(radiant || dire || winner || duration) && (
        <p className="org-game-detail ui-muted">
          {radiant && dire && (
            <>
              <span className="org-side org-side-radiant">Radiant</span> {radiant} ·{" "}
              <span className="org-side org-side-dire">Dire</span> {dire}
              {source ? ` (${source})` : ""}
            </>
          )}
          {winner && <> · {winner} won</>}
          {duration && <> · {duration}</>}
        </p>
      )}

      {status === "queued" && waiting && <p className="org-game-detail ui-muted">{waiting}</p>}
      {status === "queued" && !waiting && (
        <p className="org-game-detail ui-muted">Waiting for the import worker{state?.updatedAt ? ` since ${formatWhen(state.updatedAt)}` : ""}.</p>
      )}

      {status === "error" && (
        <output className="org-game-error">
          {importErrorText(state?.errorCode ?? null)}
        </output>
      )}

      {needsSidePick(game) && pickTeams.length === 2 && (
        <fieldset className="org-game-sides" aria-label={`Which team played Radiant in game ${game.gameNumber}?`}>
          <span>Which team played Radiant?</span>
          {pickTeams.map((team) => (
            <button
              className="ui-button ui-button-ghost ui-button-sm"
              disabled={isBusy}
              key={team.id}
              onClick={() => void onPick(team.id)}
              type="button"
            >
              {team.name}
            </button>
          ))}
        </fieldset>
      )}

      {confirmUnlink && (
        <fieldset className="org-game-confirm" aria-label={`Unlink game ${game.gameNumber}`}>
          <span>Unlink game {game.gameNumber}? Its imported player stats are removed too.</span>
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => setConfirmUnlink(false)} type="button">
            Keep
          </button>
          <button
            className="ui-button ui-button-danger ui-button-sm"
            disabled={isBusy || isProcessing}
            onClick={() => {
              void onUnlink().then((ok) => {
                if (!ok) setConfirmUnlink(false);
              });
            }}
            type="button"
          >
            {busy === `unlink-${game.gameNumber}` ? "Unlinking…" : "Unlink game"}
          </button>
        </fieldset>
      )}
    </li>
  );
}

function seriesLabels(count: number, freeGames: number[]) {
  const seriesAction = count > 1 ? `Link ${count} games` : "Link games";
  const slots = count === 1 ? `game ${freeGames[0]}` : `games ${freeGames.slice(0, count).join(", ")}`;
  return { seriesAction, slots };
}

function LinkForm({
  busy,
  freeGames,
  match,
  onLinkGame,
  onLinkSeries
}: Readonly<{
  busy: boolean;
  freeGames: number[];
  match: TournamentMatch;
  onLinkGame: (input: { dotaMatchId: string; gameNumber: number; radiantTeamId?: string }) => Promise<boolean>;
  onLinkSeries: (ids: string[]) => Promise<boolean>;
}>) {
  const [mode, setMode] = useState<LinkMode>("game");
  const [dotaMatchId, setDotaMatchId] = useState("");
  const [gameNumber, setGameNumber] = useState("");
  const [radiantTeamId, setRadiantTeamId] = useState("");
  const [seriesText, setSeriesText] = useState("");
  const idProblem = dotaMatchIdProblem(dotaMatchId);
  const series = parseSeriesMatchIds(seriesText, freeGames.length);
  const canLinkSeries = freeGames.length >= 2;
  const { seriesAction, slots } = seriesLabels(series.ids.length, freeGames);
  const formId = `org-link-${match.id}`;
  // A picked number that got linked meanwhile falls back to the first free game.
  const chosenNumber = gameNumber && freeGames.includes(Number(gameNumber)) ? Number(gameNumber) : freeGames[0];

  async function submitGame(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();

    if (!dotaMatchId.trim() || idProblem) return;

    const ok = await onLinkGame({
      dotaMatchId: dotaMatchId.trim(),
      gameNumber: chosenNumber,
      radiantTeamId: radiantTeamId || undefined
    });

    if (ok) {
      setDotaMatchId("");
      setGameNumber("");
      setRadiantTeamId("");
    }
  }

  async function submitSeries(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();

    if (series.ids.length === 0 || series.error) return;

    if (await onLinkSeries(series.ids)) {
      setSeriesText("");
    }
  }

  return (
    <div className="org-games-link">
      <div aria-label="How to link games" className="org-games-modes" role="tablist">
        <button
          aria-controls={`${formId}-panel`}
          aria-selected={mode === "game"}
          className="org-games-mode"
          onClick={() => setMode("game")}
          role="tab"
          type="button"
        >
          One game
        </button>
        <button
          aria-controls={`${formId}-panel`}
          aria-selected={mode === "series"}
          className="org-games-mode"
          disabled={!canLinkSeries}
          onClick={() => setMode("series")}
          role="tab"
          title={!canLinkSeries ? "Link the remaining game on its own." : undefined}
          type="button"
        >
          Several games
        </button>
      </div>

      {mode === "game" || !canLinkSeries ? (
        <form className="org-games-form" id={`${formId}-panel`} onSubmit={submitGame} role="tabpanel">
          <input
            aria-describedby={idProblem ? `${formId}-hint` : undefined}
            aria-invalid={Boolean(idProblem)}
            aria-label="Dota match ID"
            className="ui-input org-games-id"
            disabled={busy}
            inputMode="numeric"
            maxLength={40}
            onChange={(event) => setDotaMatchId(event.target.value)}
            placeholder="Dota match ID, e.g. 7891234567"
            value={dotaMatchId}
          />
          <select
            aria-label="Game number"
            className="ui-input org-games-select"
            disabled={busy}
            onChange={(event) => setGameNumber(event.target.value)}
            value={String(chosenNumber)}
          >
            {freeGames.map((number) => (
              <option key={number} value={number}>
                Game {number}
              </option>
            ))}
          </select>
          <select
            aria-label="Radiant team"
            className="ui-input org-games-select"
            disabled={busy}
            onChange={(event) => setRadiantTeamId(event.target.value)}
            value={radiantTeamId}
          >
            <option value="">Sides: detect automatically</option>
            {[match.teamA, match.teamB].map((team) =>
              team.id ? (
                <option key={team.id} value={team.id}>
                  Radiant: {team.name}
                </option>
              ) : null
            )}
          </select>
          <button className="ui-button ui-button-primary ui-button-sm" disabled={busy || !dotaMatchId.trim() || Boolean(idProblem)} type="submit">
            {busy ? "Linking…" : "Link game"}
          </button>
          {idProblem && (
            <p className="org-field-error org-games-hint" id={`${formId}-hint`}>
              {idProblem}
            </p>
          )}
        </form>
      ) : (
        <form className="org-games-form org-games-form-series" id={`${formId}-panel`} onSubmit={submitSeries} role="tabpanel">
          <textarea
            aria-describedby={`${formId}-series-hint`}
            aria-invalid={Boolean(series.error)}
            aria-label="Dota match IDs in playing order"
            className="ui-input org-games-series"
            disabled={busy}
            onChange={(event) => setSeriesText(event.target.value)}
            placeholder={"One match ID per line, in playing order\n7891234567\n7891239876"}
            rows={Math.min(Math.max(freeGames.length, 2), 4)}
            value={seriesText}
          />
          <div className="org-games-series-foot">
            <span className={series.error ? "org-field-error" : "ui-field-hint"} id={`${formId}-series-hint`}>
              {series.error ??
                (series.ids.length > 0
                  ? `Becomes ${slots}. Sides are detected automatically.`
                  : `They become games ${freeGames.join(", ")} in that order. Sides are detected automatically.`)}
            </span>
            <button
              className="ui-button ui-button-primary ui-button-sm"
              disabled={busy || series.ids.length === 0 || Boolean(series.error)}
              type="submit"
            >
              {busy ? "Linking…" : seriesAction}
            </button>
          </div>
        </form>
      )}
    </div>
  );
}
