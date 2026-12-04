"use client";

import "./dashboard.css";

export type DashboardLoadingRole = "captain" | "organizer" | "player";

/** Mirrors the dashboard layout (header, next step, card row) so nothing jumps on load. */
export function DashboardLoadingSkeleton({
  role = "player"
}: {
  role?: DashboardLoadingRole;
}) {
  return (
    <section aria-busy="true" aria-label="Loading dashboard" className="dash" role="status">
      <div aria-hidden="true" className="dash-inner">
        <div className="dash-header">
          <span className="dash-bone dash-bone-h1" />
        </div>

        <div className="dash-lead">
          <span className="dash-bone dash-bone-label" />
          <span className="dash-bone dash-bone-title" />
          <span className="dash-bone dash-bone-line" />
          <span className="dash-bone dash-bone-button" />
        </div>

        <div className={role === "organizer" ? "dash-grid dash-grid-even" : "dash-grid"}>
          <div className="dash-card dash-bone-card">
            <span className="dash-bone dash-bone-label" />
            <span className="dash-bone dash-bone-value" />
          </div>
          <div className="dash-card dash-bone-card">
            <span className="dash-bone dash-bone-label" />
            <span className="dash-bone dash-bone-value" />
          </div>
        </div>
      </div>
    </section>
  );
}
