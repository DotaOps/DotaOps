"use client";

import { rowNavigation } from "@/components/ui/row-navigation";
import { GameSection, ItemSlots, PlayerIdentity } from "@/components/stats/game/game-parts";
import { TeamLogo } from "@/components/stats/team-logo";
import type { GamePlayer, GameSide, PublicGame } from "@/lib/public-game-data";
import { formatCount, formatSlash, positionTitle, sideLabel, teamLabel } from "@/lib/public-game-format";
import { itemSlots, playersOfSide, sideTotals, sideWon, type SideTotals } from "@/lib/public-game-scoreboard";
import { classNames } from "@/lib/utils";

/**
 * Columns of the scoreboard. `hide` drops a column when the scoreboard gets narrow, so it never scrolls sideways
 * (game.css, container `gm-section`): `md` under 860px, `sm` under 640px, `xs` under 460px. Under 1040px the items
 * fold into Dota's two-by-three inventory.
 */
const COLUMNS = [
  { hide: "sm", key: "pos", label: "Pos", title: "Position (1 carry to 5 hard support)" },
  { hide: "md", key: "lvl", label: "Lvl", title: "Final level" },
  { hide: null, key: "kda", label: "K/D/A", title: "Kills / deaths / assists" },
  { hide: "sm", key: "lhdn", label: "LH/DN", title: "Last hits / denies" },
  { hide: "xs", key: "gpmxpm", label: "GPM/XPM", title: "Gold and experience per minute" },
  { hide: "xs", key: "nw", label: "Net worth", title: "Final net worth" },
  { hide: "sm", key: "hd", label: "Hero dmg", title: "Hero damage" },
  { hide: "md", key: "td", label: "Tower dmg", title: "Tower damage" },
  { hide: "md", key: "heal", label: "Heal", title: "Hero healing" }
] as const;

type ColumnKey = (typeof COLUMNS)[number]["key"];

function hideClass(hide: "md" | "sm" | "xs" | null) {
  return hide ? `gm-hide-${hide}` : undefined;
}

function playerCell(player: GamePlayer, key: ColumnKey) {
  switch (key) {
    case "pos":
      return player.position === null ? "—" : String(player.position);
    case "lvl":
      return formatCount(player.level);
    case "kda":
      return formatSlash(player.kills, player.deaths, player.assists);
    case "lhdn":
      return formatSlash(player.lastHits, player.denies);
    case "gpmxpm":
      return formatSlash(player.gpm, player.xpm);
    case "nw":
      return formatCount(player.netWorth);
    case "hd":
      return formatCount(player.heroDamage);
    case "td":
      return formatCount(player.towerDamage);
    case "heal":
      return formatCount(player.healing);
  }
}

function totalCell(totals: SideTotals, key: ColumnKey) {
  switch (key) {
    case "pos":
    case "lvl":
      return "";
    case "kda":
      return formatSlash(totals.kills, totals.deaths, totals.assists);
    case "lhdn":
      return formatSlash(totals.lastHits, totals.denies);
    case "gpmxpm":
      return formatSlash(totals.gpm, totals.xpm);
    case "nw":
      return formatCount(totals.netWorth);
    case "hd":
      return formatCount(totals.heroDamage);
    case "td":
      return formatCount(totals.towerDamage);
    case "heal":
      return formatCount(totals.healing);
  }
}

function SideBoard({ game, side }: Readonly<{ game: PublicGame; side: GameSide }>) {
  const info = side === "RADIANT" ? game.radiant : game.dire;
  const name = teamLabel(info.team, side);
  const players = playersOfSide(game.players, side);
  const totals = sideTotals(players);
  const won = sideWon(game, side);
  const headingId = `scoreboard-${side.toLowerCase()}`;

  return (
    <div className={classNames("gm-board", side === "RADIANT" ? "is-radiant" : "is-dire")}>
      <div className="gm-board-head">
        <TeamLogo logoUrl={info.team?.logoUrl ?? null} name={name} size={24} />
        <h3 className="gm-board-title" id={headingId}>
          {name}
        </h3>
        <span className={classNames("gm-side-tag", side === "RADIANT" ? "is-radiant" : "is-dire")}>{sideLabel(side)}</span>
        {won === true ? <span className="ui-pill ui-pill-ok gm-winner-pill">Winner</span> : null}
        <span className="gm-board-score ui-muted">{info.score !== null ? `${info.score} kills` : null}</span>
      </div>

      {players.length === 0 ? (
        <p className="ui-muted gm-empty-note">No player stats for this side.</p>
      ) : (
        <div className="gm-table-wrap">
          <table aria-labelledby={headingId} className="ui-table gm-table gm-score-table">
            <thead>
              <tr>
                <th className="gm-identity" scope="col">
                  Player
                </th>
                {COLUMNS.map((column) => (
                  <th className={classNames("ui-num", hideClass(column.hide))} key={column.key} scope="col" title={column.title}>
                    {column.label}
                  </th>
                ))}
                <th className="gm-items-col" scope="col">
                  Items
                </th>
              </tr>
            </thead>
            <tbody>
              {players.map((player) => (
                <tr {...rowNavigation} key={player.slot}>
                  <th className="gm-identity" scope="row">
                    <PlayerIdentity heroLink player={player} />
                  </th>
                  {COLUMNS.map((column) => (
                    <td
                      className={classNames(
                        "ui-num",
                        hideClass(column.hide),
                        column.key === "pos" && player.positionConfidence === "low" && "is-uncertain"
                      )}
                      key={column.key}
                      title={column.key === "pos" ? positionTitle(player.position, player.positionConfidence) : undefined}
                    >
                      {playerCell(player, column.key)}
                    </td>
                  ))}
                  <td className="gm-items-col">
                    <ItemSlots slots={itemSlots(player.items)} />
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr className="gm-total-row">
                <th className="gm-identity" scope="row">
                  Total
                </th>
                {COLUMNS.map((column) => (
                  <td className={classNames("ui-num", hideClass(column.hide))} key={column.key}>
                    {totalCell(totals, column.key)}
                  </td>
                ))}
                <td className="gm-items-col" />
              </tr>
            </tfoot>
          </table>
        </div>
      )}
    </div>
  );
}

/** Both sides' players, with totals and final items. */
export function GameScoreboard({ game }: Readonly<{ game: PublicGame }>) {
  return (
    <GameSection
      description="Totals are the sums of the side's players; a total is a dash when a player's value is missing."
      id="scoreboard"
      title="Scoreboard"
    >
      <div className="gm-boards">
        <SideBoard game={game} side="RADIANT" />
        <SideBoard game={game} side="DIRE" />
        <p className="ui-muted gm-narrow-note">Some columns are hidden on a narrow screen. Widen the window to see them all.</p>
      </div>
    </GameSection>
  );
}
