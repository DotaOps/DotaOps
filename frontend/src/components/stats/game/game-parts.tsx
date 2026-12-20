"use client";

import Image from "next/image";
import Link from "next/link";
import { createContext, useCallback, useContext, useState } from "react";
import type { ReactNode } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { EmptyState } from "@/components/ui/ui";
import type { GameAbilityRef, GameItemRef, GamePlayer, GameSide } from "@/lib/public-game-data";
import {
  abilityLabel,
  gameHeroHref,
  gamePlayerHref,
  heroLabel,
  itemLabel,
  itemTitle,
  playerLabel,
  sideLabel
} from "@/lib/public-game-format";
import type { ItemSlot } from "@/lib/public-game-scoreboard";
import { classNames } from "@/lib/utils";

/**
 * Whether player names link to the public player pages. The own game page turns it off: a player there may have no
 * public page.
 */
export const GamePlayerPagesContext = createContext(true);

/** The link to a player's public page, or `null` when there is none or the page links to none. */
export function useGamePlayerHref(player: GamePlayer["player"]) {
  return useContext(GamePlayerPagesContext) ? gamePlayerHref(player) : null;
}

/**
 * Names a player row. The own game page names only its player, so another row there is "Player": it may belong to
 * a DotaOps account that the page does not name, and "Unlinked player" would say it has none.
 */
export function useGamePlayerLabel() {
  const playerPages = useContext(GamePlayerPagesContext);
  return (player: GamePlayer["player"]) => (player || playerPages ? playerLabel(player) : "Player");
}

/** A page section with an anchor, a title and, when its data is missing, the "Not parsed" label. */
export function GameSection({
  children,
  description,
  id,
  notParsed = false,
  title
}: Readonly<{
  children: ReactNode;
  description?: ReactNode;
  id: string;
  notParsed?: boolean;
  title: string;
}>) {
  return (
    <section aria-labelledby={`${id}-title`} className="gm-section" id={id}>
      <div className="gm-section-head">
        <h2 className="ui-section-title" id={`${id}-title`}>
          {title}
        </h2>
        {notParsed ? <NotParsedPill /> : null}
      </div>
      {description ? <p className="ui-section-desc gm-section-desc">{description}</p> : null}
      {children}
    </section>
  );
}

export function NotParsedPill() {
  return <span className="ui-pill ui-pill-warn gm-not-parsed-pill">Not parsed</span>;
}

/** The body of a section (or part of one) whose data the game does not have. */
export function NotParsed({ children }: Readonly<{ children: ReactNode }>) {
  return (
    <div className="gm-not-parsed" role="note">
      <NotParsedPill />
      <p>{children}</p>
    </div>
  );
}

/** "This game is not public or does not exist", for a 404 from the server or the browser. */
export function GameNotFound() {
  return (
    <EmptyState
      action={
        <div className="ui-row">
          <Link className="ui-button ui-button-ghost ui-button-sm" href="/stats">
            Browse the stats
          </Link>
          <Link className="ui-button ui-button-quiet ui-button-sm" href="/turnirji">
            Tournaments
          </Link>
        </div>
      }
      detail="Only games of public tournaments have a page. Check the link, or find the game from its tournament."
      title="This game is not public or does not exist."
    />
  );
}

/** Screen-reader text. */
export function SrOnly({ children }: Readonly<{ children: ReactNode }>) {
  return <span className="gm-sr-only">{children}</span>;
}

/** A small side marker: a colored dot and the side's name. */
export function SideTag({ side }: Readonly<{ side: GameSide }>) {
  return (
    <span className={classNames("gm-side-tag", side === "RADIANT" ? "is-radiant" : "is-dire")}>{sideLabel(side)}</span>
  );
}

/**
 * The hero icon with the player's name and the hero's name under it; an unlinked player says so. The player's name
 * links to the player page; with `heroLink`, the hero's icon and name link to the hero page. A missing page is plain
 * text.
 */
export function PlayerIdentity({
  heroLink = false,
  player,
  size = 28,
  sub = "hero"
}: Readonly<{ heroLink?: boolean; player: GamePlayer; size?: number; sub?: "hero" | "none" }>) {
  const heroName = heroLabel(player.hero);
  const labelOf = useGamePlayerLabel();
  const playerName = labelOf(player.player);
  const heroHref = heroLink ? gameHeroHref(player.hero) : null;
  const playerHref = useGamePlayerHref(player.player);
  const icon = <HeroIcon iconUrl={player.hero?.iconUrl ?? null} name={player.hero?.name ?? null} size={size} />;
  // With the hero's name shown, that name is the hero link for the keyboard and screen readers; the icon is only a
  // larger target for the pointer.
  const iconLinkProps = sub === "hero" ? ({ "aria-hidden": true, tabIndex: -1 } as const) : { "aria-label": heroName };

  return (
    <span className="gm-identity-cell" title={`${heroName} · ${playerName}`}>
      {heroHref ? (
        <Link className="gm-identity-icon" href={heroHref} prefetch={false} {...iconLinkProps}>
          {icon}
        </Link>
      ) : (
        icon
      )}
      <span className="gm-identity-text">
        {playerHref ? (
          <Link className="gm-player-name gm-entity-link" data-row-link href={playerHref} prefetch={false}>
            {playerName}
          </Link>
        ) : (
          <span className={classNames("gm-player-name", !player.player && "is-unlinked")}>{playerName}</span>
        )}
        {sub === "hero" && heroHref ? (
          <Link className="gm-hero-name gm-entity-link" data-row-link={playerHref ? undefined : ""} href={heroHref} prefetch={false}>
            {heroName}
          </Link>
        ) : null}
        {sub === "hero" && !heroHref ? <span className="gm-hero-name">{heroName}</span> : null}
      </span>
    </span>
  );
}

/** A picture from a URL that falls back to `fallback` when it is missing or fails to load. */
function FallbackImage({
  fallback,
  height,
  src,
  width
}: Readonly<{ fallback: ReactNode; height: number; src: string | null; width: number }>) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const source = src && src !== failedUrl ? src : null;
  // A server-rendered picture can fail before React is listening, and then onError never fires: check once mounted.
  const checkLoaded = useCallback(
    (image: HTMLImageElement | null) => {
      if (source && image?.complete && image.naturalWidth === 0) {
        setFailedUrl(source);
      }
    },
    [source]
  );

  if (!source) {
    return <>{fallback}</>;
  }

  return (
    <Image
      alt=""
      height={height}
      key={source}
      onError={() => setFailedUrl(source)}
      ref={checkLoaded}
      src={source}
      unoptimized
      width={width}
    />
  );
}

/**
 * An item picture with its name as the tooltip and accessible name. An empty slot is a quiet box; an unknown item is a
 * box with a question mark.
 */
export function ItemIcon({
  item,
  kind = "main",
  size = "md"
}: Readonly<{ item: GameItemRef | null; kind?: ItemSlot["kind"]; size?: "sm" | "md" | "lg" }>) {
  const className = classNames("gm-item", `gm-item-${size}`, `gm-slot-${kind}`, !item && "is-empty");

  if (!item) {
    return <span aria-hidden="true" className={className} title="Empty slot" />;
  }

  const label = itemLabel(item);
  const known = Boolean(item.name || item.imageUrl);

  return (
    <span aria-label={label} className={classNames(className, !known && "is-unknown")} role="img" title={itemTitle(item)}>
      <FallbackImage
        fallback={<span aria-hidden="true">{item.key?.startsWith("recipe_") ? "R" : "?"}</span>}
        height={64}
        src={item.imageUrl}
        width={88}
      />
    </span>
  );
}

/** A player's final items: six main slots, the backpack and the neutral slot (`gm-items` lays them out). */
export function ItemSlots({ size = "md", slots }: Readonly<{ size?: "md" | "lg"; slots: ItemSlot[] | null }>) {
  if (!slots) {
    return <span className="ui-muted">—</span>;
  }

  return (
    <span className={classNames("gm-items", size === "lg" && "gm-items-lg")}>
      {slots.map((slot) => (
        <ItemIcon
          item={slot.item}
          key={slot.slotKey}
          kind={slot.kind}
          size={slot.kind === "main" ? size : "sm"}
        />
      ))}
    </span>
  );
}

/** An ability picture; a talent without a picture shows a "T". */
export function AbilityIcon({ ability, isTalent }: Readonly<{ ability: GameAbilityRef | null; isTalent: boolean }>) {
  const label = abilityLabel(ability);

  return (
    <span
      aria-label={isTalent ? `Talent: ${label}` : label}
      className={classNames("gm-ability", isTalent && "is-talent", !ability?.name && "is-unknown")}
      role="img"
      title={isTalent ? `Talent: ${label}` : label}
    >
      <FallbackImage
        fallback={<span aria-hidden="true">{isTalent ? "T" : "?"}</span>}
        height={64}
        src={ability?.imageUrl ?? null}
        width={64}
      />
    </span>
  );
}
