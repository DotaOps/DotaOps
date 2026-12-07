import type { ReactNode } from "react";

import { stateLabel, statePill } from "@/components/analytics/personal/personal-analytics-format";
import { EmptyState } from "@/components/ui/ui";
import type { PersonalAnalyticsState } from "@/lib/personal-analytics-data";

export function PanelLoading({ className = "an-bone", label }: Readonly<{ className?: string; label: string }>) {
  return (
    <div aria-busy="true" aria-label={label} role="status">
      <span aria-hidden="true" className={`ui-bone ${className}`} />
    </div>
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

export function PersonalEmptyState({ pendingImports }: Readonly<{ pendingImports: number | null }>) {
  return (
    <div data-testid="personal-empty">
      <EmptyState
        detail={
          <>
            Use <strong>Import my recent matches</strong> at the top to bring in your public games, or reset the filters.
            {pendingImports !== null && pendingImports > 0
              ? ` ${pendingImports} ${pendingImports === 1 ? "import is" : "imports are"} still running; their games appear here when they finish.`
              : null}
          </>
        }
        title="No analytics data for the selected filters."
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
  const played = games === null ? "Too few games" : `Only ${games} ${games === 1 ? "game" : "games"}`;

  return `${played} so far. At least ${needed} are needed before DotaOps draws conclusions.`;
}
