import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useState, type ReactNode } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { formatDecimal, formatRate, formatWhole } from "@/components/analytics/personal/personal-analytics-format";
import { ResultStrip } from "@/components/analytics/personal/personal-form-panel";
import { analyticsUrlQuery, parseAnalyticsUrl } from "@/lib/analytics-url-state";
import type { PersonalFormStats, PersonalHeroComparison, PersonalInsightStats, PersonalScore } from "@/lib/insight-data";
import { gamesText, insightDeltaText } from "@/lib/insight-model";
import { changeDirection } from "@/lib/personal-progress";

function winLoss({ games, wins }: PersonalScore) {
  return `${wins}W ${games - wins}L`;
}

function recordText(score: PersonalScore) {
  return `${winLoss(score)} · ${formatRate(rate(score))}`;
}

export function PersonalEvidenceLink({ heroId, children }: Readonly<{ heroId: string | null; children: ReactNode }>) {
  const { filters } = parseAnalyticsUrl(useSearchParams(), true);
  const query = analyticsUrlQuery({ defaultTab: "me", filters, selectedHeroId: heroId, tab: heroId ? "heroes" : "me" });
  return <Link className="ui-link ins-link" data-row-link href={query ? `/analitika?${query}` : "/analitika"}>{children}</Link>;
}

function Difference({ value, baseline, unit }: Readonly<{
  value: number | null;
  baseline: number | null;
  unit: "percent" | "ratio" | "deaths" | "per_minute";
}>) {
  if (value === null || baseline === null) {
    return null;
  }
  const precision = { percent: 1, ratio: 2, deaths: 1, per_minute: 0 };
  const delta = Number((value - baseline).toFixed(precision[unit]));
  return (
    <span className="ip-difference" data-trend={changeDirection(delta, unit === "deaths")}>
      {unit === "deaths" ? delta.toLocaleString("en-US", { signDisplay: "exceptZero", minimumFractionDigits: 1 }) : insightDeltaText(delta, unit)}
    </span>
  );
}

function rate({ games, wins }: PersonalScore) {
  return 100 * wins / games;
}

const formMetrics = [
  { label: "Win rate", unit: "percent", read: (form: PersonalFormStats) => rate(form.record), format: formatRate },
  { label: "Avg KDA", unit: "ratio", read: (form: PersonalFormStats) => form.avgKda, format: formatDecimal },
  { label: "Deaths/game", unit: "deaths", read: (form: PersonalFormStats) => form.avgDeaths, format: (n: number | null) => formatDecimal(n, 1) },
  { label: "Avg GPM", unit: "per_minute", read: (form: PersonalFormStats) => form.avgGpm, format: formatWhole },
  { label: "Avg XPM", unit: "per_minute", read: (form: PersonalFormStats) => form.avgXpm, format: formatWhole }
] as const;

function FormTable({ recent, previous }: Readonly<{ recent: PersonalFormStats; previous: PersonalFormStats | null }>) {
  return (
    <table className="ins-form" aria-label="Recent form">
      <thead>
        <tr>
          <th scope="col">Games</th>
          <th scope="col">Last {recent.record.games}</th>
          {previous ? <th scope="col">Previous {previous.record.games}</th> : null}
          {previous ? <th scope="col">Change</th> : null}
        </tr>
      </thead>
      <tbody>
        <tr>
          <th scope="row">Record</th>
          <td>{winLoss(recent.record)}</td>
          {previous ? <td>{winLoss(previous.record)}</td> : null}
          {previous ? <td /> : null}
        </tr>
        {formMetrics.map(({ label, unit, read, format }) => {
          const value = read(recent);
          const baseline = previous ? read(previous) : null;
          if (value === null && baseline === null) return null;
          return (
            <tr key={label}>
              <th scope="row">{label}</th>
              <td>{format(value)}</td>
              {previous ? <td>{format(baseline)}</td> : null}
              {previous ? <td><Difference value={value} baseline={baseline} unit={unit} /></td> : null}
            </tr>
          );
        })}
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
            <div {...rowNavigation} className="ins-hero" key={hero.id}>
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
          {shortGames && longGames ? (
            <p className="ui-muted">
              40 min or more vs shorter games{" "}
              <Difference value={rate(longGames)} baseline={rate(shortGames)} unit="percent" />
            </p>
          ) : null}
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

const VISIBLE_HEROES = 5;

function HeroRow({ hero }: Readonly<{ hero: PersonalHeroComparison }>) {
  return (
    <li {...rowNavigation} className="ip-comparison">
      <div>
        <PersonalEvidenceLink heroId={hero.id}>
          <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={26} />
          {hero.name ?? "Unknown hero"}
        </PersonalEvidenceLink>
        <small>{gamesText(hero.games)} vs {hero.otherGames} on other heroes</small>
      </div>
      <div>
        <span className="ip-mobile-label">Win rate</span>
        <strong>{formatRate(hero.winRate)}</strong>
        <small>vs {formatRate(hero.otherWinRate)}</small>
        <Difference value={hero.winRate} baseline={hero.otherWinRate} unit="percent" />
      </div>
      <div>
        <span className="ip-mobile-label">Avg KDA</span>
        <strong>{formatDecimal(hero.avgKda)}</strong>
        <small>vs {formatDecimal(hero.otherAvgKda)}</small>
        <Difference value={hero.avgKda} baseline={hero.otherAvgKda} unit="ratio" />
      </div>
    </li>
  );
}

export function HeroComparisons({ rows }: Readonly<{ rows: PersonalHeroComparison[] }>) {
  const [expanded, setExpanded] = useState(false);
  const visible = expanded ? rows : rows.slice(0, VISIBLE_HEROES);
  return (
    <section className="ui-card ins-highlight ip-comparisons" data-testid="hero-comparisons">
      <h3 className="ui-label">Hero vs your other heroes</h3>
      <p className="ui-muted">
        Each hero is compared with all your other heroes in these filters. Smaller samples can swing with a single game.
        {" "}Win rate differences are in percentage points (pp).
      </p>
      <div className="ip-comparison ip-columns">
        <span>Hero · most played first</span><span>Win rate</span><span>Avg KDA</span>
      </div>
      <ul>
        {visible.map((hero) => <HeroRow key={hero.id} hero={hero} />)}
      </ul>
      {rows.length > VISIBLE_HEROES ? (
        <button type="button" className="ui-button ui-button-quiet ui-button-sm" aria-expanded={expanded}
          onClick={() => setExpanded(!expanded)}>
          {expanded ? "Show fewer heroes" : `Show all ${rows.length} heroes`}
        </button>
      ) : null}
    </section>
  );
}
