"use client";

import { useId, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  AbilityIcon,
  GameSection,
  ItemIcon,
  ItemSlots,
  NotParsed,
  PlayerIdentity,
  useGamePlayerLabel
} from "@/components/stats/game/game-parts";
import type { GamePlayer, GamePlayerBuild, PublicGame } from "@/lib/public-game-data";
import { abilityCounts, defaultBuildSlot, purchaseGroups, skillOrder, type PurchaseView } from "@/lib/public-game-builds";
import { abilityLabel, heroLabel, itemLabel, sideLabel } from "@/lib/public-game-format";
import { itemSlots, playersOfSide } from "@/lib/public-game-scoreboard";
import { classNames } from "@/lib/utils";

type BuildTab = "items" | "abilities";

const TAB_LABELS: Record<BuildTab, string> = {
  abilities: "Abilities",
  items: "Items"
};

function PlayerPicker({
  onPick,
  players,
  selected
}: Readonly<{ onPick: (slot: number) => void; players: readonly GamePlayer[]; selected: number | null }>) {
  const playerLabel = useGamePlayerLabel();

  return (
    <fieldset aria-label="Player" className="gm-picker">
      {(["RADIANT", "DIRE"] as const).map((side) => {
        const sidePlayers = playersOfSide(players, side);

        return sidePlayers.length > 0 ? (
          <div className={classNames("gm-picker-side", side === "RADIANT" ? "is-radiant" : "is-dire")} key={side}>
            <span className="gm-picker-label">{sideLabel(side)}</span>
            {sidePlayers.map((player) => {
              const label = `${heroLabel(player.hero)}, ${playerLabel(player.player)}`;

              return (
                <button
                  aria-label={label}
                  aria-pressed={player.slot === selected}
                  className={classNames("gm-picker-button", player.slot === selected && "is-active")}
                  key={player.slot}
                  onClick={() => onPick(player.slot)}
                  title={label}
                  type="button"
                >
                  <HeroIcon iconUrl={player.hero?.iconUrl ?? null} name={player.hero?.name ?? null} size={32} />
                </button>
              );
            })}
          </div>
        ) : null;
      })}
    </fieldset>
  );
}

function PurchaseList({ label, purchases }: Readonly<{ label: string; purchases: PurchaseView[] }>) {
  return (
    <div className="gm-purchases-group">
      <h4 className="gm-mini-title">{label}</h4>
      {purchases.length === 0 ? (
        <p className="ui-muted gm-empty-note">None.</p>
      ) : (
        <ol className="gm-purchases">
          {purchases.map((purchase) => (
            <li className="gm-purchase" key={purchase.key}>
              <ItemIcon item={purchase.item} size="lg" />
              <span className="gm-purchase-time ui-num">
                <span className="gm-sr-only">{`${itemLabel(purchase.item)} at `}</span>
                {purchase.clock}
              </span>
            </li>
          ))}
        </ol>
      )}
    </div>
  );
}

function PurchaseHistory({ build }: Readonly<{ build: GamePlayerBuild | null }>) {
  if (!build) return <NotParsed>The purchase log of this game is not parsed.</NotParsed>;
  const { starting, later } = purchaseGroups(build);
  if (!starting.length && !later.length) {
    return <p className="ui-muted gm-empty-note">No purchases were recorded for this player.</p>;
  }
  return (
    <>
      <PurchaseList label="Starting items" purchases={starting} />
      <PurchaseList label="Purchases" purchases={later} />
    </>
  );
}

function ItemsPanel({ player }: Readonly<{ player: GamePlayer }>) {

  return (
    <div className="gm-build-panel">
      <div className="gm-final-build">
        <h4 className="gm-mini-title">Final build</h4>
        <ItemSlots size="lg" slots={itemSlots(player.items)} />
      </div>
      <PurchaseHistory build={player.build} />
    </div>
  );
}

function AbilitiesPanel({ build }: Readonly<{ build: GamePlayerBuild | null }>) {
  if (!build) {
    return <NotParsed>The skill order of this game is not parsed.</NotParsed>;
  }

  const skills = skillOrder(build);

  if (skills.length === 0) {
    return <p className="ui-muted gm-empty-note">No skill order was recorded for this player.</p>;
  }

  const talents = skills.filter((skill) => skill.isTalent);
  const counts = abilityCounts(skills);

  return (
    <div className="gm-build-panel">
      <ol aria-label="Skill order by level" className="gm-skills">
        {skills.map((skill) => (
          <li className={classNames("gm-skill", skill.isTalent && "is-talent")} key={skill.key}>
            <span className="gm-skill-level ui-num">
              <span className="gm-sr-only">Level </span>
              {skill.level}
            </span>
            <AbilityIcon ability={skill.ability} isTalent={skill.isTalent} />
          </li>
        ))}
      </ol>
      <div className="gm-skill-summary">
        <div>
          <h4 className="gm-mini-title">Points per ability</h4>
          <ul className="gm-skill-counts">
            {counts.map((entry) => (
              <li key={entry.key}>
                <AbilityIcon ability={entry.ability} isTalent={false} />
                <span>{abilityLabel(entry.ability)}</span>
                <strong className="ui-num">{entry.count}</strong>
              </li>
            ))}
          </ul>
        </div>
        <div>
          <h4 className="gm-mini-title">Talents</h4>
          {talents.length === 0 ? (
            <p className="ui-muted gm-empty-note">No talents taken.</p>
          ) : (
            <ul className="gm-talents">
              {talents.map((skill) => (
                <li key={skill.key}>
                  <span className="gm-talent-level ui-num">Level {skill.level}</span>
                  <span>{abilityLabel(skill.ability)}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>
    </div>
  );
}

/** A player's purchases and final build, or skill order; the player is picked by hero. */
export function GameBuilds({ game }: Readonly<{ game: PublicGame }>) {
  const [selected, setSelected] = useState<number | null>(() => defaultBuildSlot(game.players));
  const [tab, setTab] = useState<BuildTab>("items");
  const baseId = useId();
  const player = game.players.find((entry) => entry.slot === selected) ?? null;
  const noBuilds = game.players.every((entry) => entry.build === null);

  return (
    <GameSection
      description={noBuilds ? undefined : "Times are game time; negative times are before the horn."}
      id="builds"
      notParsed={noBuilds}
      title="Builds"
    >
      {game.players.length === 0 || !player ? (
        <p className="ui-muted gm-empty-note">No player stats for this game.</p>
      ) : (
        <div className="gm-builds">
          <PlayerPicker onPick={setSelected} players={game.players} selected={selected} />
          <div {...rowNavigation} className="gm-builds-head">
            <PlayerIdentity heroLink player={player} size={32} />
            <div aria-label="Build" className="ui-segmented gm-small-segmented" role="tablist">
              {(Object.keys(TAB_LABELS) as BuildTab[]).map((key) => (
                <button
                  aria-controls={`${baseId}-panel`}
                  aria-selected={tab === key}
                  className={classNames("ui-segment", tab === key && "is-active")}
                  id={`${baseId}-${key}`}
                  key={key}
                  onClick={() => setTab(key)}
                  role="tab"
                  type="button"
                >
                  {TAB_LABELS[key]}
                </button>
              ))}
            </div>
          </div>
          <div aria-labelledby={`${baseId}-${tab}`} id={`${baseId}-panel`} role="tabpanel">
            {tab === "items" ? <ItemsPanel player={player} /> : <AbilitiesPanel build={player.build} />}
          </div>
        </div>
      )}
    </GameSection>
  );
}
