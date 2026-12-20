"use client";

import "./dashboard.css";

export type DashboardLoadingRole = "captain" | "organizer" | "player";

/** Mirrors the dashboard layout (header, next step, card row) so nothing jumps on load. */
export function DashboardLoadingSkeleton({
  role = "player"
}: Readonly<{
  role?: DashboardLoadingRole;
}>) {
  return (
    <section aria-busy="true" aria-label="Loading dashboard" className="dash">
      <output className="ui-sr-only">Loading dashboard</output>
      <div aria-hidden="true" className="dash-inner">
        <div className="dash-header">
          <span className="ui-bone dash-bone-h1" />
        </div>

        <div className="dash-lead">
          <span className="ui-bone dash-bone-label" />
          <span className="ui-bone dash-bone-title" />
          <span className="ui-bone dash-bone-line" />
          <span className="ui-bone dash-bone-button" />
        </div>

        <div className={role === "organizer" ? "dash-grid dash-grid-even" : "dash-grid"}>
          <div className="ui-card dash-bone-card">
            <span className="ui-bone dash-bone-label" />
            <span className="ui-bone dash-bone-value" />
          </div>
          <div className="ui-card dash-bone-card">
            <span className="ui-bone dash-bone-label" />
            <span className="ui-bone dash-bone-value" />
          </div>
        </div>
      </div>
    </section>
  );
}
