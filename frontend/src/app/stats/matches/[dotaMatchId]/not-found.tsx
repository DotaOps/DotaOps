import { GameNotFound } from "@/components/stats/game/game-parts";

import "@/components/stats/game/game.css";

/** A game that is missing or not public (the API answers both with 404). */
export default function GameNotFoundPage() {
  return (
    <div className="ui-page ui-page-wide gm-page">
      <GameNotFound />
    </div>
  );
}
