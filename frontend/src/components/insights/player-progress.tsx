"use client";

import { Activity, ArrowRight, Crosshair, Swords, TrendingUp } from "lucide-react";
import { useRef, useState } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { HeroSparkline, ProgressChart } from "@/components/insights/progress-chart";
import type { PersonalInsightStats, PersonalProgress, ProgressHero, ProgressPeriod } from "@/lib/insight-data";
import { gamesText } from "@/lib/insight-model";
import { metricKeys, metrics, metricText, practiceNotes, reading, seriesMean, type ProgressMetric } from "@/lib/personal-progress";

type Mode = keyof PersonalProgress;

function HeroChoice({ hero, points, metric, active, onSelect }: Readonly<{
  hero: ProgressHero | null;
  points: ProgressPeriod[];
  metric: ProgressMetric;
  active: boolean;
  onSelect: () => void;
}>) {
  const games = points.reduce((sum, point) => sum + point.games, 0);
  const mean = seriesMean(points.map((point) => reading(point, metric)));
  return (
    <button type="button" className="ip-hero" aria-pressed={active} onClick={onSelect}>
      <span className="ip-hero-name">
        {hero ? <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={26} /> : <Swords size={23} aria-hidden="true" />}
        {hero ? hero.name ?? "Unknown hero" : "All heroes"}
      </span>
      <span className="ip-hero-value">
        <strong>{metricText(metric, mean)}</strong>
        <span className="ui-muted">{gamesText(games)}</span>
        <HeroSparkline points={points} metric={metric} />
      </span>
    </button>
  );
}

const practiceLabels = { keep: "Keep it up", review: "Next focus", steady: "Steady result" };

function PracticePlan({ groups, onExplore, player }: Readonly<{
  groups: ProgressPeriod[];
  onExplore: (metric: ProgressMetric) => void;
  player: string;
}>) {
  const notes = practiceNotes(groups);
  if (!notes.length) {
    return null;
  }
  return (
    <section className="ip-practice" data-testid="practice-plan">
      <h3 className="ui-label">Next 5 games · {player}</h3>
      <div className="ip-notes">
        {notes.map((note) => (
          <button key={note.metric} type="button" className="ip-note" data-direction={note.direction}
            onClick={() => onExplore(note.metric)}>
            <span className="ip-note-title">
              {note.direction === "keep" ? <TrendingUp aria-hidden="true" size={18} /> : <Crosshair aria-hidden="true" size={18} />}
              {practiceLabels[note.direction]} · {metrics[note.metric].label}
              <ArrowRight aria-hidden="true" size={16} />
            </span>
            <span className="ip-note-values">
              <span>{metricText(note.metric, note.before)} <small>previous {note.previousGames}</small></span>
              <ArrowRight size={16} aria-hidden="true" />
              <strong>{metricText(note.metric, note.now)} <small>latest {note.currentGames}</small></strong>
            </span>
            <span>{note.drill}</span>
          </button>
        ))}
      </div>
      <p className="ui-muted ip-footnote">
        Practice ideas use the last two match groups. Roles, game modes and patches can vary. Select a suggestion to see the numbers.
      </p>
    </section>
  );
}

export function PlayerProgress({ stats }: Readonly<{ stats: PersonalInsightStats }>) {
  const [heroId, setHeroId] = useState<string | null>(null);
  const [grouping, setGrouping] = useState<Mode>("groups");
  const [preferredMetric, setPreferredMetric] = useState<ProgressMetric>("winRate");
  const [picked, setPicked] = useState<number | null>(null);
  const chart = useRef<HTMLFieldSetElement>(null);
  const heroes = stats.mostPlayed.filter((hero) => hero.progress.groups.length > 0);
  const selected = heroes.find((hero) => hero.id === heroId);
  const progress = selected?.progress ?? stats.progress;
  const mode = progress[grouping].length ? grouping : "groups";
  const points = progress[mode];
  const available = metricKeys.filter((key) => points.some((point) => reading(point, key).value !== null));
  const metric = available.includes(preferredMetric) ? preferredMetric : "winRate";

  function showSeries(id: string | null, nextMode: Mode) {
    setHeroId(id);
    setGrouping(nextMode);
    setPicked(null);
  }

  function explore(key: ProgressMetric) {
    setPreferredMetric(key);
    showSeries(heroId, "groups");
    chart.current?.focus();
    chart.current?.scrollIntoView({ block: "start" });
  }

  return (
    <section className="ip-progress" data-testid="player-progress">
      <div className="ip-header">
        <h3 className="ui-label"><Activity size={17} aria-hidden="true" /> Performance over time</h3>
        {progress.months.length > 0 ? (
          <fieldset className="ui-segmented" aria-label="Group games by">
            <button className={`ui-segment${mode === "groups" ? " is-active" : ""}`} type="button"
              aria-pressed={mode === "groups"} onClick={() => showSeries(heroId, "groups")}>Match groups</button>
            <button className={`ui-segment${mode === "months" ? " is-active" : ""}`} type="button"
              aria-pressed={mode === "months"} onClick={() => showSeries(heroId, "months")}>By month</button>
          </fieldset>
        ) : null}
      </div>
      <div className="ip-choices">
        <HeroChoice hero={null} points={stats.progress[mode]} metric={metric} active={!selected}
          onSelect={() => showSeries(null, mode)} />
        {heroes.map((hero) => (
          <HeroChoice key={hero.id} hero={hero} points={hero.progress[mode]} metric={metric}
            active={selected?.id === hero.id} onSelect={() => showSeries(hero.id, mode)} />
        ))}
      </div>
      <div className="ui-card ip-chart">
        <fieldset ref={chart} tabIndex={-1} className="ip-metrics" aria-label="Chart metric">
          {available.map((key) => (
            <button type="button" key={key} aria-pressed={key === metric} onClick={() => setPreferredMetric(key)}>
              {metrics[key].label}
            </button>
          ))}
        </fieldset>
        <ProgressChart metric={metric} mode={mode} points={points} picked={picked} onPick={setPicked} />
      </div>
      <PracticePlan groups={progress.groups} player={selected?.name ?? "All heroes"} onExplore={explore} />
    </section>
  );
}
