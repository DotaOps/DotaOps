import type { GameAbilityRef, GameItemRef, GamePlayer, GamePlayerBuild } from "./public-game-data";
import { formatGameClock } from "./public-game-format.ts";

/**
 * The builds section of the public game page: a player's purchases and skill order. Pure, so it is unit-tested
 * directly.
 */

export interface PurchaseView {
  clock: string;
  item: GameItemRef | null;
  key: string;
  timeSeconds: number | null;
}

export interface PurchaseGroups {
  /** Bought before the horn (time 0 or earlier). */
  starting: PurchaseView[];
  /** Bought after the horn, in time order. */
  later: PurchaseView[];
}

/** Purchases in time order (stable for the same second; unknown times last), split at the horn. */
export function purchaseGroups(build: GamePlayerBuild): PurchaseGroups {
  const sorted = build.purchases
    .map((purchase, index) => ({ index, purchase }))
    .sort(
      (a, b) =>
        (a.purchase.timeSeconds ?? Infinity) - (b.purchase.timeSeconds ?? Infinity) || a.index - b.index
    )
    .map(({ index, purchase }) => ({
      clock: formatGameClock(purchase.timeSeconds),
      item: purchase.item,
      key: `purchase-${index}`,
      timeSeconds: purchase.timeSeconds
    }));

  return {
    later: sorted.filter((purchase) => purchase.timeSeconds === null || purchase.timeSeconds > 0),
    starting: sorted.filter((purchase) => purchase.timeSeconds !== null && purchase.timeSeconds <= 0)
  };
}

export interface SkillView {
  ability: GameAbilityRef | null;
  isTalent: boolean;
  key: string;
  level: number;
}

/** The skill order by hero level; entries without a level take the next level after the previous one. */
export function skillOrder(build: GamePlayerBuild): SkillView[] {
  let previous = 0;

  return build.skillOrder
    .map((skill, index) => ({ index, skill }))
    .sort((a, b) => (a.skill.level ?? Infinity) - (b.skill.level ?? Infinity) || a.index - b.index)
    .map(({ index, skill }) => {
      const level = skill.level ?? previous + 1;
      previous = level;
      return {
        ability: skill.ability,
        isTalent: skill.ability?.isTalent === true,
        key: `skill-${index}`,
        level
      };
    });
}

/** How often each non-talent ability was taken, in first-taken order (the "max this first" summary). */
export function abilityCounts(skills: readonly SkillView[]) {
  const counts = new Map<string, { ability: GameAbilityRef | null; count: number }>();

  for (const skill of skills) {
    if (skill.isTalent) {
      continue;
    }

    const id = skill.ability?.id ?? skill.ability?.key ?? "unknown";
    const key = String(id);
    const entry = counts.get(key);

    if (entry) {
      entry.count += 1;
    } else {
      counts.set(key, { ability: skill.ability, count: 1 });
    }
  }

  return [...counts.entries()].map(([key, entry]) => ({ key, ...entry }));
}

/** The player whose build is shown first: the lowest slot. */
export function defaultBuildSlot(players: readonly GamePlayer[]) {
  return players.reduce<number | null>((lowest, player) => (lowest === null || player.slot < lowest ? player.slot : lowest), null);
}
