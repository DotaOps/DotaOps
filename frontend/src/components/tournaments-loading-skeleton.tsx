import "@/components/tournaments/tournaments.css";

/** Mirrors the tournament list (title, filter bar, rows) so the page doesn't jump on load. */
export function TournamentsLoadingSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading tournaments" className="ui-page ui-page-wide" role="status">
      <span aria-hidden="true" className="ui-bone tl-bone-title" />
      <div aria-hidden="true" className="ui-stack">
        <span className="ui-bone tl-bone-filters" />
        <div className="ui-card ui-card-flush">
          {["a", "b", "c", "d", "e", "f"].map((key) => (
            <span className="ui-bone tl-bone-row" key={key} style={{ borderBottom: "1px solid var(--ops-line-soft)" }} />
          ))}
        </div>
      </div>
    </div>
  );
}
