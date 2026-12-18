"use client";

import { rowNavigation } from "@/components/ui/row-navigation";
import { GameSection, NotParsed, PlayerIdentity } from "@/components/stats/game/game-parts";
import type { GamePlayer, GamePlayerVision, GameSide, PublicGame } from "@/lib/public-game-data";
import { formatCount, formatDecimal, formatShare, formatSlash, sideLabel, teamLabel } from "@/lib/public-game-format";
import { playersOfSide } from "@/lib/public-game-scoreboard";
import { classNames } from "@/lib/utils";

/** Columns; `hide` as on the scoreboard (container `gm-section`). */
const COLUMNS = [
  { hide: null, key: "placed", label: "Wards placed", title: "Observer / sentry wards placed" },
  { hide: "sm", key: "killed", label: "Wards destroyed", title: "Enemy observer / sentry wards destroyed" },
  { hide: null, key: "stacks", label: "Camps stacked", title: "Neutral camps stacked" },
  { hide: "sm", key: "stun", label: "Stun (s)", title: "Seconds of stun dealt" },
  { hide: null, key: "fights", label: "Fights", title: "Teamfight participation: share of the team's teamfights the player took part in" },
  { hide: "md", key: "towers", label: "Towers", title: "Last hits on towers" },
  { hide: "md", key: "roshan", label: "Roshan", title: "Last hits on Roshan" }
] as const;

type ColumnKey = (typeof COLUMNS)[number]["key"];

function cell(vision: GamePlayerVision | null, key: ColumnKey) {
  switch (key) {
    case "placed":
      return formatSlash(vision?.observersPlaced ?? null, vision?.sentriesPlaced ?? null);
    case "killed":
      return formatSlash(vision?.observersKilled ?? null, vision?.sentriesKilled ?? null);
    case "stacks":
      return formatCount(vision?.campsStacked ?? null);
    case "stun":
      return formatDecimal(vision?.stunSeconds ?? null, 1);
    case "fights":
      return formatShare(vision?.teamfightParticipation ?? null);
    case "towers":
      return formatCount(vision?.towerKills ?? null);
    case "roshan":
      return formatCount(vision?.roshanKills ?? null);
  }
}

function hasVision(player: GamePlayer) {
  const vision = player.vision;
  return Boolean(vision) && Object.values(vision ?? {}).some((value) => value !== null);
}

/** Wards, stacks, stuns, teamfight share and objective last hits per player; "Not parsed" when none are known. */
export function GameVision({ game }: Readonly<{ game: PublicGame }>) {
  const known = game.players.some(hasVision);
  const sides: GameSide[] = ["RADIANT", "DIRE"];

  return (
    <GameSection
      description={known ? "Wards are shown as observers / sentries." : undefined}
      id="vision"
      notParsed={!known}
      title="Vision and support"
    >
      {!known ? (
        <NotParsed>The replay of this game was not parsed, so there are no ward, stack or stun numbers.</NotParsed>
      ) : (
        <div className="gm-vision">
          <div className="gm-table-wrap">
            <table className="ui-table gm-table gm-vision-table">
              <caption className="gm-sr-only">Vision and support per player</caption>
              <thead>
                <tr>
                  <th className="gm-identity" scope="col">
                    Player
                  </th>
                  {COLUMNS.map((column) => (
                    <th
                      className={classNames("ui-num", column.hide && `gm-hide-${column.hide}`)}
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
                        <span className={classNames("gm-side-tag", side === "RADIANT" ? "is-radiant" : "is-dire")}>
                          {sideLabel(side)}
                        </span>{" "}
                        {teamLabel(side === "RADIANT" ? game.radiant.team : game.dire.team, side)}
                      </th>
                    </tr>
                    {players.map((player) => (
                      <tr {...rowNavigation} key={player.slot}>
                        <th className="gm-identity" scope="row">
                          <PlayerIdentity heroLink player={player} />
                        </th>
                        {COLUMNS.map((column) => (
                          <td className={classNames("ui-num", column.hide && `gm-hide-${column.hide}`)} key={column.key}>
                            {cell(player.vision, column.key)}
                          </td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                );
              })}
            </table>
          </div>
        </div>
      )}
    </GameSection>
  );
}
