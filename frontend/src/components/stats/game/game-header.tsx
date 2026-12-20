import Link from "next/link";
import { publicTournamentHref } from "@/lib/organizer-links";

import { rowNavigation } from "@/components/ui/row-navigation";
import { SrOnly } from "@/components/stats/game/game-parts";
import { TeamLogo } from "@/components/stats/team-logo";
import type { GameSide, PublicGame } from "@/lib/public-game-data";
import {
  formatGameClock,
  formatGameDate,
  gameOfSeriesLabel,
  gameTeamHref,
  roundLabel,
  sideLabel,
  stageLabel,
  teamLabel
} from "@/lib/public-game-format";
import { sideWon } from "@/lib/public-game-scoreboard";
import { publicSeriesPath } from "@/lib/public-series-format";
import { classNames } from "@/lib/utils";

/** A side's logo, name (a link to the team page when the team has one), side and winner mark. */
function TeamBlock({ game, side }: Readonly<{ game: PublicGame; side: GameSide }>) {
  const info = side === "RADIANT" ? game.radiant : game.dire;
  const name = teamLabel(info.team, side);
  const href = gameTeamHref(info.team);
  const won = sideWon(game, side);

  return (
    <div {...rowNavigation} className={classNames("gm-team", side === "RADIANT" ? "is-radiant" : "is-dire", won === true && "is-winner")}>
      <TeamLogo logoUrl={info.team?.logoUrl ?? null} name={name} size={48} />
      <div className="gm-team-text">
        {href ? (
          <Link className="gm-team-name gm-team-link gm-entity-link" data-row-link href={href} prefetch={false} title={name}>
            {name}
          </Link>
        ) : (
          <span className="gm-team-name" title={name}>
            {name}
          </span>
        )}
        <span className="gm-team-sub">
          <span className={classNames("gm-side-tag", side === "RADIANT" ? "is-radiant" : "is-dire")}>{sideLabel(side)}</span>
          {won === true ? <span className="ui-pill ui-pill-ok gm-winner-pill">Winner</span> : null}
        </span>
      </div>
    </div>
  );
}

/** The games of the series; a game without a page (not public) is shown without a link. */
function SeriesStrip({ game }: Readonly<{ game: PublicGame }>) {
  const games = game.series?.games ?? [];
  const label = gameOfSeriesLabel(game);
  const seriesId = game.series?.id ?? null;

  if (games.length <= 1 && !label && !seriesId) {
    return null;
  }

  return (
    <nav aria-label="Games of the series" className="gm-series">
      {label ? <span className="gm-series-label">{label}</span> : null}
      {seriesId ? (
        <Link className="gm-series-game gm-series-overview" href={publicSeriesPath(seriesId)} prefetch={false}>
          Series overview
        </Link>
      ) : null}
      {games.length > 1 ? (
        <ol className="gm-series-games">
          {games.map((entry, index) => {
            const name = entry.gameNumber !== null ? `Game ${entry.gameNumber}` : `Game ${index + 1}`;
            const result = entry.winnerSide ? `${sideLabel(entry.winnerSide)} won` : "No result";
            const dot = (
              <span
                aria-hidden="true"
                className={classNames(
                  "gm-series-dot",
                  entry.winnerSide === "RADIANT" && "is-radiant",
                  entry.winnerSide === "DIRE" && "is-dire"
                )}
              />
            );

            if (entry.current) {
              return (
                <li key={`${name}-${index}`}>
                  <span aria-current="page" className="gm-series-game is-current" title={`${name} (this game): ${result}`}>
                    {dot}
                    {name}
                    <SrOnly>{`, this game, ${result}`}</SrOnly>
                  </span>
                </li>
              );
            }

            if (entry.dotaMatchId) {
              return (
                <li key={`${name}-${index}`}>
                  <Link
                    className="gm-series-game"
                    href={`/stats/matches/${entry.dotaMatchId}`}
                    title={`${name}: ${result}`}
                  >
                    {dot}
                    {name}
                    <SrOnly>{`, ${result}`}</SrOnly>
                  </Link>
                </li>
              );
            }

            return (
              <li key={`${name}-${index}`}>
                <span className="gm-series-game is-private" title={`${name}: ${result}. This game has no public page.`}>
                  {dot}
                  {name}
                  <SrOnly>{`, ${result}, no public page`}</SrOnly>
                </span>
              </li>
            );
          })}
        </ol>
      ) : null}
    </nav>
  );
}

/**
 * Title, teams and kill score, the facts of the game, and the series strip. On the player's own game page (`own`), a
 * game without a tournament is marked as theirs, with a link back to their analytics.
 */
function GameOrigin({ game, own }: Readonly<{ game: PublicGame; own: boolean }>) {
  const tournament = game.tournament;
  if (tournament?.title) {
    const target = tournament.slug || tournament.id;
    if (!target) return <span>{tournament.title}</span>;
    return <Link className="gm-eyebrow-link" href={publicTournamentHref(target)}>{tournament.title}</Link>;
  }
  if (!own) return <span>Public game</span>;
  return (
    <>
      <Link className="gm-eyebrow-link" href="/analitika">Your analytics</Link>
      <span>Your game</span>
    </>
  );
}

export function GameHeader({ game, own = false }: Readonly<{ game: PublicGame; own?: boolean }>) {
  const radiantName = teamLabel(game.radiant.team, "RADIANT");
  const direName = teamLabel(game.dire.team, "DIRE");
  const stage = stageLabel(game.series);
  const round = roundLabel(game.series);
  const context = [stage, round].filter((part): part is string => Boolean(part));
  const names = { RADIANT: radiantName, DIRE: direName };
  const winnerName = game.winnerSide ? names[game.winnerSide] : null;

  return (
    <header className="gm-header">
      <div className="gm-header-top">
        <p className="gm-eyebrow">
          <GameOrigin game={game} own={own} />
          {context.map((part) => (
            <span key={part}>{part}</span>
          ))}
        </p>
        <h1 className="ui-page-title gm-title">
          <span className="gm-title-team">{radiantName}</span>
          <span className="gm-title-vs"> vs </span>
          <span className="gm-title-team">{direName}</span>
        </h1>
      </div>

      <div className="gm-result">
        <TeamBlock game={game} side="RADIANT" />
        <div className="gm-score">
          <SrOnly>{`Kill score ${game.radiant.score ?? "unknown"} to ${game.dire.score ?? "unknown"}.`}</SrOnly>
          <span aria-hidden="true" className="gm-score-value">
            <span className={classNames(game.winnerSide === "RADIANT" && "is-winner")}>{game.radiant.score ?? "—"}</span>
            <span className="gm-score-sep">:</span>
            <span className={classNames(game.winnerSide === "DIRE" && "is-winner")}>{game.dire.score ?? "—"}</span>
          </span>
          <span className="gm-score-note">
            {winnerName ? `${winnerName} won` : "Result unknown"}
            {game.durationSeconds !== null ? ` · ${formatGameClock(game.durationSeconds)}` : null}
          </span>
        </div>
        <TeamBlock game={game} side="DIRE" />
      </div>

      <dl className="gm-facts">
        <div>
          <dt>Date</dt>
          <dd>{game.startedAt ? <time dateTime={game.startedAt}>{formatGameDate(game.startedAt)}</time> : "—"}</dd>
        </div>
        <div>
          <dt>Duration</dt>
          <dd className="ui-num">{formatGameClock(game.durationSeconds)}</dd>
        </div>
        <div>
          <dt>Patch</dt>
          <dd>{game.patch ? (game.patch.name ?? `Patch id ${game.patch.id}`) : "—"}</dd>
        </div>
        <div>
          <dt>Match ID</dt>
          <dd className="ui-num">{game.dotaMatchId}</dd>
        </div>
      </dl>

      <SeriesStrip game={game} />
    </header>
  );
}
