import { RouteLoadingSkeleton } from "@/components/route-loading-skeleton";
import { DashboardLoadingSkeleton } from "@/components/dashboard/dashboard-loading-skeleton";

const navRows = ["dashboard", "tournaments", "stats", "team", "analytics", "draft"];

/** The workspace frame while the session is being checked: the header with bars for its links, and the page's skeleton. */
export function WorkspaceLoadingSkeleton({ dashboard = false }: Readonly<{ dashboard?: boolean }>) {
  return (
    <div aria-busy="true" className="app-shell">
      <header aria-hidden="true" className="pb-header app-header">
        <span className="pb-brand">DotaOps</span>
        <div className="route-shell-nav">
          {navRows.map((row) => (
            <span className="route-skeleton-item route-shell-nav-row" key={row} />
          ))}
        </div>
        <span className="route-skeleton-item route-shell-profile" />
      </header>

      <div className="main-area">
        <main className={dashboard ? "page dashboard-page" : "page"}>
          {dashboard ? <DashboardLoadingSkeleton /> : <RouteLoadingSkeleton />}
        </main>
      </div>
    </div>
  );
}
