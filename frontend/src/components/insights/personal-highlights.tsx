import Link from "next/link";
import { useSearchParams } from "next/navigation";
import type { ReactNode } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { formatDecimal, formatRate, formatWhole } from "@/components/analytics/personal/personal-analytics-format";
import { ResultStrip } from "@/components/analytics/personal/personal-form-panel";
import { analyticsUrlQuery, parseAnalyticsUrl } from "@/lib/analytics-url-state";
import type { PersonalFormStats, PersonalInsightStats, PersonalScore } from "@/lib/insight-data";
import { gamesText } from "@/lib/insight-model";

function recordText({ games, wins }: PersonalScore) {
  return `${wins}W ${games - wins}L · ${formatRate(100 * wins / games)}`;
}

export function PersonalEvidenceLink({ heroId, children }: Readonly<{ heroId: string | null; children: ReactNode }>) {
  const { filters } = parseAnalyticsUrl(useSearchParams(), true);
  const query = analyticsUrlQuery({ defaultTab: "me", filters, selectedHeroId: heroId, tab: heroId ? "heroes" : "me" });
  return <Link className="ui-link ins-link" href={query ? `/analitika?${query}` : "/analitika"}>{children}</Link>;
}

function FormTable({ recent, previous }: Readonly<{ recent: PersonalFormStats; previous: PersonalFormStats | null }>) {
  const metrics = [
    { label: "Record", value: (form: PersonalFormStats) => recordText(form.record) },
    { label: "Avg KDA", value: (form: PersonalFormStats) => formatDecimal(form.avgKda) },
    { label: "Deaths/game", value: (form: PersonalFormStats) => formatDecimal(form.avgDeaths, 1) },
    { label: "Avg GPM", value: (form: PersonalFormStats) => formatWhole(form.avgGpm) },
    { label: "Avg XPM", value: (form: PersonalFormStats) => formatWhole(form.avgXpm) }
  ];
  return (
    <table className="ins-form" aria-label="Recent form">
      <thead>
        <tr>
          <th scope="col">Games</th>
          <th scope="col">Last {recent.record.games}</th>
          {previous ? <th scope="col">Previous {previous.record.games}</th> : null}
        </tr>
      </thead>
      <tbody>
        {metrics.map(({ label, value }) => (
          <tr key={label}>
            <th scope="row">{label}</th>
            <td>{value(recent)}</td>
            {previous ? <td>{value(previous)}</td> : null}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function FormRecord({ stats }: Readonly<{ stats: PersonalInsightStats }>) {
  const { recent, previous, currentStreak, longestWinStreak, recentWins } = stats;
  if (!recent) {
    return null;
  }
  const streak = recentWins[0] ? "win" : "loss";
  return (
    <section className="ui-card ins-highlight">
      <h3 className="ui-label">Recent form · newest first</h3>
      <ResultStrip results={recentWins.map((won) => won ? "W" : "L")} size={recentWins.length} />
      <FormTable recent={recent} previous={previous} />
      <p className="ui-muted">
        {currentStreak > 1 ? `${currentStreak}-game ${streak} streak` : `Last result · ${streak}`}
        {" · "}Longest winning run · {gamesText(longestWinStreak)}
      </p>
    </section>
  );
}

function ScoreRow({ label, score }: Readonly<{ label: string; score: PersonalScore }>) {
  return (
    <div className="ins-score">
      <span>{label} <span className="ui-muted">· {gamesText(score.games)}</span></span>
      <span className="ui-mono">{recordText(score)}</span>
      <span className="ins-bar" aria-hidden="true"><span style={{ width: `${100 * score.wins / score.games}%` }} /></span>
    </div>
  );
}

function RecordBreakdown({ stats }: Readonly<{ stats: PersonalInsightStats }>) {
  const { shortGames, longGames, mostPlayed, heroesPlayed } = stats;
  if (!shortGames && !longGames && !mostPlayed.length) {
    return null;
  }
  return (
    <section className="ui-card ins-highlight">
      {mostPlayed.length > 0 ? (
        <>
          <h3 className="ui-label">Most played heroes · {heroesPlayed} in total</h3>
          {mostPlayed.map((hero) => (
            <div className="ins-hero" key={hero.id}>
              <PersonalEvidenceLink heroId={hero.id}>
                <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={26} />
                {hero.name ?? "Unknown hero"}
              </PersonalEvidenceLink>
              <span className="ui-mono">{recordText(hero.record)}</span>
            </div>
          ))}
        </>
      ) : null}
      {shortGames || longGames ? (
        <>
          <h3 className="ui-label">Win rate by game length</h3>
          {shortGames ? <ScoreRow label="Under 40 min" score={shortGames} /> : null}
          {longGames ? <ScoreRow label="40 min or more" score={longGames} /> : null}
        </>
      ) : null}
    </section>
  );
}

export function PersonalHighlights({ stats }: Readonly<{ stats: PersonalInsightStats }>) {
  return (
    <div className="ins-highlights" data-testid="personal-highlights">
      <FormRecord stats={stats} />
      <RecordBreakdown stats={stats} />
    </div>
  );
}
