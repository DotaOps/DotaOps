import { heroMetricLabel } from "@/components/analytics/personal/hero-mastery-trends";
import {
  formatDecimal,
  formatDuration,
  formatPlayedAt,
  formatWhole
} from "@/components/analytics/personal/personal-analytics-format";
import type { HeroMasteryRecentMatch } from "@/lib/analytics-data";

function ResultPill({ won }: Readonly<{ won: boolean | null }>) {
  if (won === null) {
    return <span className="ui-pill an-result">?</span>;
  }

  return won ? (
    <span className="ui-pill ui-pill-ok an-result">Win</span>
  ) : (
    <span className="ui-pill ui-pill-accent an-result">Loss</span>
  );
}

function sideText(side: string | null) {
  return side ? heroMetricLabel(side) : null;
}

/** The latest games on the hero, newest first, one row each. */
export function HeroMasteryRecentMatches({ matches }: Readonly<{ matches: HeroMasteryRecentMatch[] }>) {
  if (matches.length === 0) {
    return null;
  }

  return (
    <section className="an-subsection" data-testid="hero-mastery-matches">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Recent games</h3>
          <p className="ui-section-desc">Your latest {matches.length === 1 ? "game" : `${matches.length} games`} on this hero, newest first.</p>
        </div>
      </div>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table an-table an-stack an-stack-wide">
          <thead>
            <tr>
              <th scope="col">Game</th>
              <th scope="col">Result</th>
              <th className="ui-num" scope="col">K/D/A</th>
              <th className="ui-num" scope="col">GPM / XPM</th>
              <th className="ui-num" scope="col">LH / DN</th>
              <th className="ui-num" scope="col">Hero damage</th>
              <th className="ui-num" scope="col">Length</th>
              <th scope="col">Context</th>
            </tr>
          </thead>
          <tbody>
            {matches.map((match, index) => {
              const side = sideText(match.teamSide);
              const context = match.contextClassification && match.contextClassification !== "NORMAL"
                ? heroMetricLabel(match.contextClassification)
                : null;

              return (
                <tr key={`${match.matchId ?? "match"}-${match.matchGameId ?? index}`}>
                  <td className="an-cell-full">
                    <strong>{formatPlayedAt(match.playedAt)}</strong>
                    <span className="an-cell-sub">
                      {[side, match.dotaMatchId ? `Match ${match.dotaMatchId}` : null].filter(Boolean).join(" · ") || "—"}
                    </span>
                  </td>
                  <td data-label="Result">
                    <ResultPill won={match.won} />
                  </td>
                  <td className="ui-num" data-label="K/D/A">
                    {match.kills}/{match.deaths}/{match.assists}
                    <span className="an-cell-sub">KDA {formatDecimal(match.kda)}</span>
                  </td>
                  <td className="ui-num" data-label="GPM / XPM">
                    {formatWhole(match.goldPerMin)} / {formatWhole(match.xpPerMin)}
                  </td>
                  <td className="ui-num" data-label="LH / DN">
                    {formatWhole(match.lastHits)} / {formatWhole(match.denies)}
                  </td>
                  <td className="ui-num" data-label="Hero damage">
                    {formatWhole(match.heroDamage)}
                  </td>
                  <td className="ui-num" data-label="Length">
                    {formatDuration(match.durationSeconds)}
                  </td>
                  <td data-label="Context" title={match.contextMessage || undefined}>
                    {context ? <span className="ui-pill">{context}</span> : <span className="ui-muted">Normal</span>}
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
