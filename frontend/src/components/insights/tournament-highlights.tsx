"use client";

import Link from "next/link";
import { useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { gameHeroHref } from "@/lib/public-game-format";
import type { TournamentHeroMeta } from "@/lib/public-tournament-analytics-data";
import { formatDurationClock, formatRatePct } from "@/lib/public-tournament-analytics-model";
import type { TournamentHighlights } from "@/lib/tournament-insights";

type Draft = TournamentHighlights["draft"];
type Sides = NonNullable<TournamentHighlights["sides"]>;
type Pace = NonNullable<TournamentHighlights["pace"]>;

function PaceCard({ pace }: Readonly<{ pace: Pace }>) {
  return (
    <div className="ui-card ti-stat">
      <h3 className="ui-label">Game length gap</h3>
      <strong>{formatDurationClock(pace.gap)}</strong>
      <p>Team averages ranged from {formatDurationClock(pace.first.seconds)} ({pace.first.name}) to{" "}
        {formatDurationClock(pace.last.seconds)} ({pace.last.name}) with at least {pace.minimum} games per team.</p>
    </div>
  );
}

function RecordCard({ leaders }: Readonly<{ leaders: TournamentHighlights["leaders"] }>) {
  const top = leaders[0];
  return (
    <div className="ui-card ti-stat">
      <h3 className="ui-label">Best game differential</h3>
      <strong>+{top.margin}</strong>
      <p>{leaders.length === 1
        ? `${top.name} recorded ${top.wins}W ${top.losses}L. The differential counts game wins minus losses.`
        : `${leaders.map((team) => team.name).join(", ")} tied for the largest gap between game wins and losses.`}</p>
    </div>
  );
}

function DraftRow({ row, bans, drafts }: Readonly<{ row: TournamentHeroMeta; bans: boolean; drafts: number }>) {
  const href = gameHeroHref(row.hero);
  const decided = row.wins + row.losses;
  const rate = bans ? 100 * row.bans / drafts : 100 * row.wins / decided;
  const name = row.hero?.name ?? "";
  return (
    <li {...rowNavigation}>
      <div className="ti-row">
        <HeroIcon iconUrl={row.hero?.iconUrl ?? null} name={name} size={24} />
        {href ? <Link className="ui-link" data-row-link href={href} prefetch={false}>{name}</Link> : <span>{name}</span>}
        <span className="ui-muted ti-sample">
          {bans ? `${row.bans} / ${drafts}` : `${row.wins}W ${row.losses}L`}
        </span>
        <strong>{formatRatePct(rate)}</strong>
      </div>
      <div className="ti-bar" aria-hidden="true">
        <span style={{ width: `${rate}%` }} />
      </div>
    </li>
  );
}

function DraftChart({ draft }: Readonly<{ draft: Draft }>) {
  const [showBans, setShowBans] = useState(false);
  const bans = draft.bans.length > 0 && (showBans || !draft.picks.length);
  const rows = bans ? draft.bans : draft.picks;
  return (
    <section className="ui-card ti-chart" data-testid="tournament-draft">
      <div className="ti-head">
        <h3 className="ui-label">{bans ? "Most banned heroes" : "Most picked heroes"}</h3>
        {draft.bans.length > 0 && draft.picks.length > 0 ? (
          <fieldset className="ui-segmented" aria-label="Draft ranking">
            <button type="button" className={`ui-segment${bans ? "" : " is-active"}`}
              aria-pressed={!bans} onClick={() => setShowBans(false)}>Picks</button>
            <button type="button" className={`ui-segment${bans ? " is-active" : ""}`}
              aria-pressed={bans} onClick={() => setShowBans(true)}>Bans</button>
          </fieldset>
        ) : null}
      </div>
      <p>{bans ? "Share of recorded drafts in which the hero was banned."
        : "Win rate in games with a known result. The marker shows 50%."}</p>
      <ol className={bans ? "ti-bans" : "ti-picks"}>
        {rows.map((row) => (
          <DraftRow key={row.hero?.id ?? row.hero?.name} row={row} bans={bans} drafts={draft.drafts} />
        ))}
      </ol>
    </section>
  );
}

function SideRow({ label, radiantWins, direWins }: Readonly<{ label: string; radiantWins: number; direWins: number }>) {
  const rate = 100 * radiantWins / (radiantWins + direWins);
  return (
    <li>
      <div className="ti-row">
        <span>{label}</span>
        <span className="ti-sample"><b>{radiantWins}</b> – <b>{direWins}</b></span>
        <strong>{formatRatePct(rate)}</strong>
      </div>
      <div className="ti-bar" aria-hidden="true"><span style={{ width: `${rate}%` }} /></div>
    </li>
  );
}

function SideChart({ sides }: Readonly<{ sides: Sides }>) {
  const ahead = sides.radiantWins > sides.direWins ? "Radiant" : "Dire";
  const lead = sides.margin === 1 ? "1 game" : `${sides.margin} games`;
  return (
    <section className="ui-card ti-chart ti-sides" data-testid="tournament-sides">
      <div className="ti-head">
        <h3 className="ui-label">Side balance</h3>
        <span className="ti-key"><b>Radiant</b> / <b>Dire</b></span>
      </div>
      <p>{sides.margin ? `${ahead} led by ${lead}.` : "Both sides won equally often."} Percentages show Radiant wins.</p>
      <ul>
        <SideRow label="Overall" radiantWins={sides.radiantWins} direWins={sides.direWins} />
        {sides.stages.map(({ key, ...stage }) => <SideRow key={key} {...stage} />)}
      </ul>
    </section>
  );
}

export function TournamentResults({ results }: Readonly<{ results: TournamentHighlights }>) {
  const { draft, leaders, pace, sides } = results;
  return (
    <div className="ti-results" data-testid="tournament-highlights">
      <div className="ti-stats">
        {draft.pool > 0 ? (
          <div className="ui-card ti-stat">
            <h3 className="ui-label">Hero pool</h3>
            <strong>{draft.pool} {draft.pool === 1 ? "hero" : "heroes"}</strong>
            <p>{draft.singlePicks} picked just once · {draft.pool - draft.singlePicks} picked more than once</p>
          </div>
        ) : null}
        {leaders.length > 0 ? <RecordCard leaders={leaders} /> : null}
        {pace ? <PaceCard pace={pace} /> : null}
      </div>
      <div className="ti-charts">
        {draft.picks.length || draft.bans.length ? <DraftChart draft={draft} /> : null}
        {sides ? <SideChart sides={sides} /> : null}
      </div>
    </div>
  );
}
