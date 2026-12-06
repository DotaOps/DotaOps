import { formatDecimal, formatWhole } from "@/components/analytics/personal/personal-analytics-format";
import type { HeroMasteryContextSummary as ContextSummary } from "@/lib/analytics-data";

const DEFAULT_CONTEXT_NOTE = "No recent hero match context is available.";

/**
 * How many of the games were rough games or stomp losses. Context only weighs the verdict; the numbers above are
 * plain averages.
 */
export function HeroMasteryContextSummary({ contextSummary }: Readonly<{ contextSummary: ContextSummary | null | undefined }>) {
  if (!contextSummary || !hasContextSummary(contextSummary)) {
    return null;
  }

  const stats = [
    { label: "Normal games", value: formatWhole(contextSummary.normalGameCount) },
    { label: "Rough games", value: formatWhole(contextSummary.roughGameCount) },
    { label: "Stomp losses", value: formatWhole(contextSummary.stompLossCount) },
    { label: "Low confidence", value: formatWhole(contextSummary.lowConfidenceCount) },
    { label: "Average weight", value: formatDecimal(contextSummary.averageContextWeight) }
  ];
  const note = contextSummary.note.trim() && contextSummary.note !== DEFAULT_CONTEXT_NOTE ? contextSummary.note : null;

  return (
    <section className="an-subsection" data-testid="hero-mastery-context">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Game context</h3>
          <p className="ui-section-desc">
            Rough games and stomp losses count for less in the verdict. The averages above are not changed.
          </p>
        </div>
      </div>
      <div className="ui-card an-hero-context">
        <div className="an-hero-averages an-hero-averages-plain">
          {stats.map((stat) => (
            <div className="ui-stat" key={stat.label}>
              <span className="ui-label">{stat.label}</span>
              <strong className="ui-stat-value">{stat.value}</strong>
            </div>
          ))}
        </div>
        {note ? <p className="ui-muted">{note}</p> : null}
      </div>
    </section>
  );
}

function hasContextSummary(contextSummary: ContextSummary) {
  const contextGameCount =
    contextSummary.roughGameCount +
    contextSummary.stompLossCount +
    contextSummary.lowConfidenceCount +
    contextSummary.normalGameCount;
  const hasNote = contextSummary.note.trim() !== "" && contextSummary.note !== DEFAULT_CONTEXT_NOTE;
  const hasCustomWeight = Number.isFinite(contextSummary.averageContextWeight) && contextSummary.averageContextWeight !== 1;

  return contextGameCount > 0 || hasNote || hasCustomWeight;
}
