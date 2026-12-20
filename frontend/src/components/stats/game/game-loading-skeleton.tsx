import "@/components/stats/game/game.css";

/** Mirrors the game page (header, draft, scoreboard, timeline) so it doesn't jump when the game arrives. */
export function GameLoadingSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading the game" className="ui-page ui-page-wide gm-page">
      <output className="ui-sr-only">Loading the game</output>
      <div aria-hidden="true" className="gm-skeleton">
        <span className="ui-bone gm-bone-eyebrow" />
        <span className="ui-bone gm-bone-title" />
        <span className="ui-bone gm-bone-result" />
        <span className="ui-bone gm-bone-nav" />
        <span className="ui-bone gm-bone-draft" />
        <span className="ui-bone gm-bone-board" />
        <span className="ui-bone gm-bone-board" />
      </div>
    </div>
  );
}
