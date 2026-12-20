"use client";

import Link from "next/link";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { GameSection, SrOnly } from "@/components/stats/game/game-parts";
import type { GameDraftEntry, GameSide, PublicGame } from "@/lib/public-game-data";
import { gameHeroHref, heroLabel, sideLabel, teamLabel } from "@/lib/public-game-format";
import { classNames } from "@/lib/utils";

function entryName(entry: GameDraftEntry) {
  if (entry.hero) return heroLabel(entry.hero);
  return entry.dotaHeroId !== null ? `Unknown hero (id ${entry.dotaHeroId})` : "Unknown hero";
}

/** The step number as people count it (the API's order starts at 0). */
function step(entry: GameDraftEntry) {
  return entry.order !== null ? entry.order + 1 : null;
}

function DraftRow({ entries, kind }: Readonly<{ entries: GameDraftEntry[]; kind: "pick" | "ban" }>) {
  const label = kind === "pick" ? "Picks" : "Bans";

  return (
    <div className="gm-draft-row">
      <span className="gm-draft-label">{label}</span>
      {entries.length === 0 ? (
        <span className="ui-muted gm-draft-none">None</span>
      ) : (
        <ol aria-label={label} className="gm-draft-list">
          {entries.map((entry, index) => {
            const number = step(entry);
            const prefix = number === null ? "" : `${number}. `;
            const title = `${prefix}${kind === "pick" ? "Pick" : "Ban"}: ${entryName(entry)}`;
            const href = gameHeroHref(entry.hero);
            const content = (
              <>
                <HeroIcon iconUrl={entry.hero?.iconUrl ?? null} name={entry.hero?.name ?? null} size={kind === "pick" ? 40 : 32} />
                {number !== null ? (
                  <span aria-hidden="true" className="gm-draft-step">
                    {number}
                  </span>
                ) : null}
                <SrOnly>{title}</SrOnly>
              </>
            );

            return (
              <li {...rowNavigation} className={classNames("gm-draft-entry", kind === "ban" && "is-ban")} key={`${entry.order ?? "x"}-${index}`} title={title}>
                {href ? (
                  <Link className="gm-draft-link" data-row-link href={href} prefetch={false}>
                    {content}
                  </Link>
                ) : (
                  content
                )}
              </li>
            );
          })}
        </ol>
      )}
    </div>
  );
}

function DraftSide({ entries, game, side }: Readonly<{ entries: GameDraftEntry[]; game: PublicGame; side: GameSide | null }>) {
  const teams = { RADIANT: game.radiant.team, DIRE: game.dire.team };
  const team = side ? teams[side] : null;

  return (
    <div className={classNames("gm-draft-side", side === "RADIANT" && "is-radiant", side === "DIRE" && "is-dire")}>
      <h3 className="gm-draft-team">
        {side ? teamLabel(team, side) : "Side unknown"}
        {side && team ? <span className="gm-draft-side-name">{sideLabel(side)}</span> : null}
      </h3>
      <DraftRow entries={entries.filter((entry) => entry.isPick)} kind="pick" />
      <DraftRow entries={entries.filter((entry) => !entry.isPick)} kind="ban" />
    </div>
  );
}

/** Picks and bans of each side, in draft order (the small number is the step of the draft); a hero links to its page. */
export function GameDraft({ game }: Readonly<{ game: PublicGame }>) {
  const unknownSide = game.draft.filter((entry) => entry.side === null);

  return (
    <GameSection
      description={game.draft.length > 0 ? "The number on each hero is its step in the draft." : undefined}
      id="draft"
      title="Draft"
    >
      {game.draft.length === 0 ? (
        <p className="ui-muted gm-empty-note">No draft was recorded for this game.</p>
      ) : (
        <div className="gm-draft">
          <DraftSide entries={game.draft.filter((entry) => entry.side === "RADIANT")} game={game} side="RADIANT" />
          <DraftSide entries={game.draft.filter((entry) => entry.side === "DIRE")} game={game} side="DIRE" />
          {unknownSide.length > 0 ? <DraftSide entries={unknownSide} game={game} side={null} /> : null}
        </div>
      )}
    </GameSection>
  );
}
