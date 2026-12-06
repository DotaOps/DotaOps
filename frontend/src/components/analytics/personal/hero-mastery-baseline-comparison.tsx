import { directionClass, heroMetricLabel } from "@/components/analytics/personal/hero-mastery-trends";
import type { HeroMasteryBaselineComparison } from "@/lib/analytics-data";
import { classNames } from "@/lib/utils";

const DIRECTION_PILL: Record<HeroMasteryBaselineComparison["direction"], { className: string; label: string }> = {
  BETTER: { className: "ui-pill ui-pill-ok", label: "Better" },
  SIMILAR: { className: "ui-pill", label: "Similar" },
  WORSE: { className: "ui-pill ui-pill-accent", label: "Worse" }
};

function isRate(metric: string) {
  return /win ?rate/i.test(metric);
}

function digits(metric: string) {
  if (isRate(metric)) {
    return 1;
  }

  return /damage|worth|hits|denies|gpm|xpm|gold|healing/i.test(metric) ? 0 : 2;
}

function value(metric: string, amount: number) {
  const places = digits(metric);
  const text = amount.toLocaleString("en-US", { maximumFractionDigits: places, minimumFractionDigits: places });
  return isRate(metric) ? `${text}%` : text;
}

function difference(metric: string, amount: number) {
  const places = digits(metric);
  const rounded = Number(amount.toFixed(places));
  const sign = rounded > 0 ? "+" : rounded < 0 ? "−" : "±";
  const text = Math.abs(rounded).toLocaleString("en-US", { maximumFractionDigits: places, minimumFractionDigits: places });
  return `${sign}${text}${isRate(metric) ? " pp" : ""}`;
}

/** This hero against the player's own average over all heroes. Better or worse comes from the backend's rules. */
export function HeroMasteryBaselineComparison({ comparisons }: Readonly<{ comparisons: HeroMasteryBaselineComparison[] }>) {
  if (comparisons.length === 0) {
    return null;
  }

  return (
    <section className="an-subsection" data-testid="hero-mastery-baseline">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Against your average</h3>
          <p className="ui-section-desc">This hero compared with all your games. For deaths, lower is better.</p>
        </div>
      </div>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table an-table an-stack">
          <thead>
            <tr>
              <th scope="col">Per game</th>
              <th className="ui-num" scope="col">This hero</th>
              <th className="ui-num" scope="col">Your average</th>
              <th className="ui-num" scope="col">Difference</th>
              <th scope="col">Verdict</th>
            </tr>
          </thead>
          <tbody>
            {comparisons.map((comparison) => {
              const pill = DIRECTION_PILL[comparison.direction];

              return (
                <tr key={comparison.metric} title={comparison.interpretation}>
                  <th scope="row">{heroMetricLabel(comparison.metric)}</th>
                  <td className="ui-num" data-label="This hero">
                    {value(comparison.metric, comparison.heroValue)}
                  </td>
                  <td className="ui-num" data-label="Your average">
                    {value(comparison.metric, comparison.overallValue)}
                  </td>
                  <td className={classNames("ui-num", directionClass(comparison.direction))} data-label="Difference">
                    {difference(comparison.metric, comparison.delta)}
                  </td>
                  <td className="an-verdict-cell">
                    <span className={pill.className}>{pill.label}</span>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </section>
  );
}
