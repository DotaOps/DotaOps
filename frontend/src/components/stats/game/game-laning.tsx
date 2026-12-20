"use client";

import Link from "next/link";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  GameSection,
  NotParsed,
  PlayerIdentity,
  useGamePlayerHref,
  useGamePlayerLabel
} from "@/components/stats/game/game-parts";
import type { GameLaning, GamePlayer, GameSide, PublicGame } from "@/lib/public-game-data";
import {
  diffTone,
  formatCount,
  formatGameClock,
  formatPct,
  formatSigned,
  formatSlash,
  heroLabel,
  playerLabel,
  sideLabel,
  teamLabel
} from "@/lib/public-game-format";
import { firstBlood, laneCards, laneOfPlayer, laneTitle, unlanedPlayers, type LaneCardView } from "@/lib/public-game-laning";
import { playersOfSide } from "@/lib/public-game-scoreboard";
import { classNames } from "@/lib/utils";

function toneClass(value: number | null) {
  const tone = diffTone(value);
  return tone ? `is-${tone}` : undefined;
}

function HeroStack({ players }: Readonly<{ players: GamePlayer[] }>) {
  const label = useGamePlayerLabel();

  if (players.length === 0) {
    return <span className="ui-muted">Nobody</span>;
  }

  return (
    <span className="gm-hero-stack">
      {players.map((player) => (
        <span className="gm-hero-stack-item" key={player.slot} title={`${heroLabel(player.hero)} · ${label(player.player)}`}>
          <HeroIcon iconUrl={player.hero?.iconUrl ?? null} name={player.hero?.name ?? null} size={24} />
          <span className="gm-sr-only">{`${heroLabel(player.hero)}, ${label(player.player)}`}</span>
        </span>
      ))}
    </span>
  );
}

function LaneCard({ card }: Readonly<{ card: LaneCardView }>) {
  const { lane, verdict } = card;

  return (
    <article className="gm-lane-card">
      <header className="gm-lane-head">
        <h3 className="gm-lane-title">{card.title}</h3>
        <span className={classNames("gm-verdict", `is-${verdict.tone}`)}>{verdict.label}</span>
      </header>
      <table className="gm-lane-table">
        <thead>
          <tr>
            <th scope="col">
              <span className="gm-sr-only">Side</span>
            </th>
            <th scope="col">Heroes</th>
            <th className="ui-num" scope="col">
              Gold at 10
            </th>
            <th className="ui-num" scope="col">
              XP at 10
            </th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <th scope="row">
              <span className="gm-side-tag is-radiant">Radiant</span>
            </th>
            <td>
              <HeroStack players={card.radiant} />
            </td>
            <td className="ui-num">{formatCount(lane.radiantGold10)}</td>
            <td className="ui-num">{formatCount(lane.radiantXp10)}</td>
          </tr>
          <tr>
            <th scope="row">
              <span className="gm-side-tag is-dire">Dire</span>
            </th>
            <td>
              <HeroStack players={card.dire} />
            </td>
            <td className="ui-num">{formatCount(lane.direGold10)}</td>
            <td className="ui-num">{formatCount(lane.direXp10)}</td>
          </tr>
        </tbody>
        <tfoot>
          <tr>
            <th colSpan={2} scope="row">
              Difference (Radiant − Dire)
            </th>
            <td className={classNames("ui-num gm-diff", toneClass(lane.goldDiff10))}>{formatSigned(lane.goldDiff10)}</td>
            <td className={classNames("ui-num gm-diff", toneClass(lane.xpDiff10))}>{formatSigned(lane.xpDiff10)}</td>
          </tr>
        </tfoot>
      </table>
      {verdict.reason ? <p className="ui-muted gm-lane-reason">{verdict.reason}</p> : null}
    </article>
  );
}

/** Columns of the per-player laning table; `hide` as on the scoreboard (container `gm-section`). */
const COLUMNS = [
  { hide: "md", key: "lane", label: "Lane", numeric: false, title: "Lane at the start of the game" },
  { hide: "sm", key: "gold5", label: "Gold at 5", numeric: true, title: "Gold earned by minute 5" },
  { hide: null, key: "gold10", label: "Gold at 10", numeric: true, title: "Gold earned by minute 10" },
  { hide: null, key: "gold10Diff", label: "vs hero avg", numeric: true, title: "Gold at 10 minus this hero's average in public games" },
  { hide: null, key: "lh10", label: "LH at 10", numeric: true, title: "Last hits at minute 10" },
  { hide: "xs", key: "lh10Diff", label: "vs hero avg", numeric: true, title: "Last hits at 10 minus this hero's average in public games" },
  { hide: "md", key: "dn10", label: "DN at 10", numeric: true, title: "Denies at minute 10" },
  { hide: "sm", key: "kd10", label: "K/D at 10", numeric: true, title: "Kills and deaths before minute 10" },
  { hide: "md", key: "eff", label: "Lane eff.", numeric: true, title: "Lane efficiency: percent of OpenDota's lane benchmark" }
] as const;

type ColumnKey = (typeof COLUMNS)[number]["key"];

function unassignedLane(player: GamePlayer, fallback: string) {
  if (player.isRoaming) return "Roaming";
  return player.lane === 4 || player.lane === 5 ? "Jungle" : fallback;
}

function laneText(laning: GameLaning, player: GamePlayer) {
  const lane = laneOfPlayer(laning, player.slot);

  if (lane) {
    return laneTitle(lane).replace(" lane", "");
  }

  return unassignedLane(player, "—");
}

function Cell({ column, laning, player }: Readonly<{ column: (typeof COLUMNS)[number]; laning: GameLaning; player: GamePlayer }>) {
  const values = player.laning;
  const key: ColumnKey = column.key;
  const hide = column.hide ? `gm-hide-${column.hide}` : undefined;
  const numeric = column.numeric ? "ui-num" : undefined;

  switch (key) {
    case "lane":
      return <td className={classNames(numeric, hide)}>{laneText(laning, player)}</td>;
    case "gold5":
      return <td className={classNames(numeric, hide)}>{formatCount(values?.gold5 ?? null)}</td>;
    case "gold10":
      return <td className={classNames(numeric, hide)}>{formatCount(values?.gold10 ?? null)}</td>;
    case "gold10Diff": {
      const value = values?.gold10VsHeroAvg ?? null;
      return (
        <td
          className={classNames(numeric, hide, "gm-diff", toneClass(value))}
          title={values?.heroAvgGold10 != null ? `Hero average: ${formatCount(values.heroAvgGold10)}` : undefined}
        >
          {formatSigned(value)}
        </td>
      );
    }
    case "lh10":
      return <td className={classNames(numeric, hide)}>{formatCount(values?.lastHits10 ?? null)}</td>;
    case "lh10Diff": {
      const value = values?.lastHits10VsHeroAvg ?? null;
      return (
        <td
          className={classNames(numeric, hide, "gm-diff", toneClass(value))}
          title={values?.heroAvgLastHits10 != null ? `Hero average: ${values.heroAvgLastHits10.toFixed(1)}` : undefined}
        >
          {formatSigned(value, 1)}
        </td>
      );
    }
    case "dn10":
      return <td className={classNames(numeric, hide)}>{formatCount(values?.denies10 ?? null)}</td>;
    case "kd10":
      return <td className={classNames(numeric, hide)}>{formatSlash(values?.kills10 ?? null, values?.deaths10 ?? null)}</td>;
    case "eff":
      return <td className={classNames(numeric, hide)}>{formatPct(values?.laneEfficiencyPct ?? null)}</td>;
  }
}

function PlayerLaningTable({ game, laning }: Readonly<{ game: PublicGame; laning: GameLaning }>) {
  const sides: GameSide[] = ["RADIANT", "DIRE"];

  return (
    <div className="gm-table-wrap">
      <table className="ui-table gm-table gm-laning-table">
        <caption className="gm-sr-only">Each player at minute 10</caption>
        <thead>
          <tr>
            <th className="gm-identity" scope="col">
              Player
            </th>
            {COLUMNS.map((column) => (
              <th
                className={classNames(column.numeric && "ui-num", column.hide && `gm-hide-${column.hide}`)}
                key={column.key}
                scope="col"
                title={column.title}
              >
                {column.label}
              </th>
            ))}
          </tr>
        </thead>
        {sides.map((side) => {
          const players = playersOfSide(game.players, side);

          if (players.length === 0) {
            return null;
          }

          return (
            <tbody className={side === "RADIANT" ? "is-radiant" : "is-dire"} key={side}>
              <tr className="gm-group-row">
                <th colSpan={COLUMNS.length + 1} scope="colgroup">
                  <span className={classNames("gm-side-tag", side === "RADIANT" ? "is-radiant" : "is-dire")}>{sideLabel(side)}</span>{" "}
                  {teamLabel(side === "RADIANT" ? game.radiant.team : game.dire.team, side)}
                </th>
              </tr>
              {players.map((player) => (
                <tr {...rowNavigation} key={player.slot}>
                  <th className="gm-identity" scope="row">
                    <PlayerIdentity heroLink player={player} />
                  </th>
                  {COLUMNS.map((column) => (
                    <Cell column={column} key={column.key} laning={laning} player={player} />
                  ))}
                </tr>
              ))}
            </tbody>
          );
        })}
      </table>
    </div>
  );
}

function LaningBody({ game, laning }: Readonly<{ game: PublicGame; laning: GameLaning }>) {
  const blood = firstBlood(game, game.objectives);
  const bloodPlayerHref = useGamePlayerHref(blood.player?.player ?? null);
  const cards = laneCards(laning, game.players);
  const unlaned = unlanedPlayers(laning, game.players);
  const missingAtTen = game.players.some((player) => player.laning?.kills10 === null || player.laning?.gold5 === null);

  return (
    <div className="gm-laning">
      <p className="gm-first-blood">
        <span className="ui-label">First blood</span>{" "}
        <strong className="ui-num">{formatGameClock(blood.seconds)}</strong>
        {blood.player && (
          <span>
            {" "}
            by {heroLabel(blood.player.hero)}
            {blood.player.player ? (
              <>
                {" ("}
                {bloodPlayerHref ? (
                  <Link className="gm-entity-link" href={bloodPlayerHref} prefetch={false}>
                    {playerLabel(blood.player.player)}
                  </Link>
                ) : (
                  playerLabel(blood.player.player)
                )}
                {")"}
              </>
            ) : null}
            {blood.sideText ? `, ${blood.sideText}` : ""}
          </span>
        )}
        {!blood.player && blood.sideText && (
          <span> for {blood.sideText}</span>
        )}
      </p>

      {cards.length === 0 ? (
        <p className="ui-muted gm-empty-note">No player had a lane in this game.</p>
      ) : (
        <div className="gm-lanes">
          {cards.map((card) => (
            <LaneCard card={card} key={card.lane.lane} />
          ))}
        </div>
      )}

      {unlaned.radiant.length + unlaned.dire.length > 0 ? (
        <div className="gm-unlaned">
          <h3 className="gm-subtitle">Jungle and roaming</h3>
          <ul className="gm-unlaned-list">
            {[...unlaned.radiant, ...unlaned.dire].map((player) => (
              <li {...rowNavigation} className={player.side === "RADIANT" ? "is-radiant" : "is-dire"} key={player.slot}>
                <PlayerIdentity heroLink player={player} size={24} />
                <span className="ui-muted gm-unlaned-role">
                  {sideLabel(player.side)} · {unassignedLane(player, "No lane")}
                </span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      <h3 className="gm-subtitle">Players at minute 10</h3>
      <p className="ui-muted gm-section-note">
        Green and red compare the player with the same hero&apos;s average in all public games.
        {missingAtTen && game.state === "PARTIAL" ? " Gold at 5 and kills and deaths at 10 are not parsed for this game." : null}
      </p>
      <PlayerLaningTable game={game} laning={laning} />
    </div>
  );
}

/** First blood, the lane cards and each player's first ten minutes; "Not parsed" for an unparsed game. */
export function GameLaning({ game }: Readonly<{ game: PublicGame }>) {
  return (
    <GameSection id="laning" notParsed={game.laning === null} title="Laning">
      {game.laning ? (
        <LaningBody game={game} laning={game.laning} />
      ) : (
        <NotParsed>The replay of this game was not parsed, so there is no lane data.</NotParsed>
      )}
    </GameSection>
  );
}
