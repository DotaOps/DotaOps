import "@/components/stats/stats.css";

/** Mirrors /stats (title, tabs and filters, table) so the page doesn't jump when it arrives. */
export function StatsLoadingSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading stats" className="ui-page ui-page-wide st-page">
      <output className="ui-sr-only">Loading stats</output>
      <span aria-hidden="true" className="ui-bone st-bone-title" />
      <div aria-hidden="true" className="st-toolbar">
        <span className="ui-bone st-bone-tabs" />
        <span className="ui-bone st-bone-filters" />
      </div>
      <span aria-hidden="true" className="ui-bone st-bone-table" />
    </div>
  );
}
