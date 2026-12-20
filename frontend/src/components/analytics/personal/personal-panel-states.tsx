import type { ReactNode } from "react";

import { stateLabel, statePill } from "@/components/analytics/personal/personal-analytics-format";
import { EmptyState } from "@/components/ui/ui";
import type { PersonalAnalyticsState } from "@/lib/personal-analytics-data";

export function PanelLoading({ className = "an-bone", label }: Readonly<{ className?: string; label: string }>) {
  return (
    <output aria-busy="true" aria-label={label}>
      <span aria-hidden="true" className={`ui-bone ${className}`} />
    </output>
  );
}

export function PanelError({ message, onRetry }: Readonly<{ message: string; onRetry: () => void }>) {
  return (
    <p className="ui-alert ui-alert-error an-error" role="alert">
      {message}{" "}
      <button className="ui-button ui-button-quiet ui-button-sm" onClick={onRetry} type="button">
        Try again
      </button>
    </p>
  );
}

export function StateBadge({ state }: Readonly<{ state: PersonalAnalyticsState }>) {
  return (
    <span className={statePill[state]} data-state={state}>
      {stateLabel[state]}
    </span>
  );
}

export function PersonalEmptyState({ filtered, pendingImports }: Readonly<{ filtered: boolean; pendingImports: number | null }>) {
  const imports = pendingImports === 1 ? "import is" : "imports are";
  return (
    <div data-testid="personal-empty">
      <EmptyState
        detail={filtered ? "Widen the time range or reset the filters to see games outside this selection." : (
          <>
            Use <strong>Import full history</strong> for personal stats across all public games or{" "}
            <strong>Import my recent matches</strong> for detailed stats on your latest 50.
            {pendingImports !== null && pendingImports > 0
              ? ` ${pendingImports} ${imports} still running. Games appear here when the imports finish.`
              : null}
          </>
        )}
        title={filtered ? "No analytics data for the selected filters." : "No analytics data yet."}
      />
    </div>
  );
}

/** Note above the numbers for INSUFFICIENT_DATA and PARTIAL. */
export function StateNote({ children, title }: Readonly<{ children?: ReactNode; title: string }>) {
  return (
    <div className="ui-alert an-note" role="note">
      <strong>{title}</strong>
      {children}
    </div>
  );
}

export function insufficientTitle(games: number | null, minimumSample: number | null) {
  const needed = minimumSample ?? 5;
  const unit = games === 1 ? "game" : "games";
  const played = games === null ? "Too few games" : `Only ${games} ${unit}`;

  return `${played} so far. At least ${needed} are needed before DotaOps draws conclusions.`;
}
