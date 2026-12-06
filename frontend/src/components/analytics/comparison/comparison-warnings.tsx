import { type PlayerComparisonCandidate, type PlayerComparisonWarning } from "@/lib/analytics-data";

/** The backend's sample warnings, as plain notes. */
export function PlayerComparisonWarnings({ warnings }: Readonly<{ warnings: PlayerComparisonWarning[] }>) {
  if (warnings.length === 0) {
    return null;
  }

  return (
    <div className="cmp-warnings">
      {warnings.map((warning, index) => (
        <p className="ui-alert" key={`${warning.code}-${warning.profileId ?? "shared"}-${warning.heroId ?? index}`} role="note">
          <strong>{warning.message}</strong>{" "}
          <span className="ui-muted">
            {warning.sampleSize.toLocaleString("en-US")} of the {warning.recommendedMinimum.toLocaleString("en-US")} games
            recommended.
          </span>
        </p>
      ))}
    </div>
  );
}

export function PlayerCandidateDataWarnings({
  candidates
}: Readonly<{
  candidates: PlayerComparisonCandidate[];
}>) {
  return (
    <div className="cmp-warnings">
      {candidates.map((candidate) => (
        <p className="ui-alert" key={`candidate-warning-${candidate.profileId}`} role="note">
          <strong>{candidate.displayName} has no games in this scope.</strong>{" "}
          <span className="ui-muted">The comparison still runs, but their side may be empty.</span>
        </p>
      ))}
    </div>
  );
}
