import { SeriesNotFound } from "@/components/stats/series/public-series-page";

import "@/components/stats/game/game.css";

/** A series that is missing or not public (the API answers both with 404). */
export default function SeriesNotFoundPage() {
  return (
    <div className="ui-page ui-page-wide gm-page">
      <SeriesNotFound />
    </div>
  );
}
