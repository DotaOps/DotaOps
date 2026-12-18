import Link from "next/link";
import type { MouseEvent, ReactNode } from "react";

import {
  contextLabel,
  formatCount,
  formatDecimal,
  formatDuration,
  formatPlayedAt,
  formatRate,
  formatRecord,
  formatWhole,
  sideLabel
} from "@/components/analytics/personal/personal-analytics-format";
import { rowNavigation } from "@/components/ui/row-navigation";
import { PanelError, PanelLoading, PersonalEmptyState } from "@/components/analytics/personal/personal-panel-states";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { Section } from "@/components/ui/ui";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import { ownGamePath } from "@/lib/own-game-data";
import type { PersonalAnalyticsSnapshot, PersonalHeroRow, PersonalRecentMatch } from "@/lib/personal-analytics-data";

/** Opens one hero in the Heroes tab: `href` for new tabs and copying, `onSelect` for a plain click. */
export interface HeroLink {
  href: (heroId: string) => string;
  onSelect: (heroId: string) => void;
}

function plainClick(event: MouseEvent) {
  return event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey;
}

function Stat({ children, detail, label }: Readonly<{ children: ReactNode; detail: string; label: string }>) {
  return (
    <div className="ui-stat">
      <span className="ui-label">{label}</span>
      <strong className="ui-stat-value">{children}</strong>
      <span className="ui-muted">{detail}</span>
    </div>
  );
}

function SummaryStats({ snapshot }: Readonly<{ snapshot: PersonalAnalyticsSnapshot }>) {
  const { summary } = snapshot;
  const topHero = snapshot.heroes[0] ?? null;

  return (
    <div className="ui-card an-stats">
      <Stat
        detail={topHero ? `${formatCount(topHero.games)} games · ${formatRate(topHero.winRate)} win rate` : "No hero data yet"}
        label="Top hero"
      >
        {topHero ? (
          <span className="an-stat-hero">
            <HeroIcon iconUrl={topHero.iconUrl} name={topHero.name} size={36} />
            <span>{topHero.name ?? "Unknown hero"}</span>
          </span>
        ) : (
          "—"
        )}
      </Stat>
      <Stat
        detail={`${formatDecimal(summary.avgKills, 1)} / ${formatDecimal(summary.avgDeaths, 1)} / ${formatDecimal(summary.avgAssists, 1)}`}
        label="KDA"
      >
        {formatDecimal(summary.kda)}
      </Stat>
      <Stat detail={`${formatRecord(summary.wins, summary.losses)} W–L`} label="Win rate">
        {formatRate(summary.winRate)}
      </Stat>
      <Stat detail={`XPM ${formatWhole(summary.avgXpm)}`} label="GPM">
        {formatWhole(summary.avgGpm)}
      </Stat>
    </div>
  );
}

/** The player's summary at the top of Me (#163): top hero, KDA, win rate and GPM. Errors show in the lists below. */
export function SnapshotSummary({ resource }: Readonly<{ resource: AnalyticsResource<PersonalAnalyticsSnapshot> }>) {
  const snapshot = resource.data;

  if (resource.status === "error" || snapshot?.state === "EMPTY") {
    return null;
  }

  return (
    <section aria-busy={resource.status === "loading"} className="ui-section" data-testid="personal-summary">
      <div className="ui-section-head">
        <h2 className="ui-section-title">Summary</h2>
      </div>
      {snapshot ? <SummaryStats snapshot={snapshot} /> : <PanelLoading className="an-bone-stats" label="Loading your summary" />}
    </section>
  );
}

function HeroesTable({ heroLink, heroes }: Readonly<{ heroLink?: HeroLink; heroes: PersonalHeroRow[] }>) {
  if (heroes.length === 0) {
    return <p className="ui-muted">No hero data for these games.</p>;
  }

  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack">
        <thead>
          <tr>
            <th>Hero</th>
            <th className="ui-num">Games</th>
            <th className="ui-num">W–L</th>
            <th className="ui-num">Win rate</th>
            <th className="ui-num">KDA</th>
          </tr>
        </thead>
        <tbody>
          {heroes.map((hero) => (
            <tr {...rowNavigation} key={hero.heroId}>
              <td>
                {heroLink && hero.heroId ? (
                  <a
                    className="an-hero-cell an-hero-link"
                    data-tip={`Open your stats on ${hero.name ?? "this hero"}`}
                    data-row-link
                    href={heroLink.href(hero.heroId)}
                    onClick={(event) => {
                      if (plainClick(event)) {
                        event.preventDefault();
                        heroLink.onSelect(hero.heroId);
                      }
                    }}
                  >
                    <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={28} />
                    {hero.name ?? "Unknown hero"}
                  </a>
                ) : (
                  <span className="an-hero-cell">
                    <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={28} />
                    {hero.name ?? "Unknown hero"}
                  </span>
                )}
              </td>
              <td className="ui-num" data-label="Games">
                {formatCount(hero.games)}
              </td>
              <td className="ui-num" data-label="W–L">
                {formatRecord(hero.wins, hero.losses)}
              </td>
              <td className="ui-num" data-label="Win rate">
                {formatRate(hero.winRate)}
              </td>
              <td className="ui-num" data-label="KDA">
                {formatDecimal(hero.kda)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function resultPill(won: boolean | null) {
  if (won === null) {
    return <span className="ui-pill an-result">?</span>;
  }

  return won ? (
    <span className="ui-pill ui-pill-ok an-result">Win</span>
  ) : (
    <span className="ui-pill ui-pill-accent an-result">Loss</span>
  );
}

function RecentMatchRow({ match }: Readonly<{ match: PersonalRecentMatch }>) {
  const where = [match.tournamentName, match.teamName].filter(Boolean).join(" · ");
  // History summaries have a Dota ID but no detailed game page until the match is imported.
  const href = match.matchGameId && match.dotaMatchId ? ownGamePath(match.dotaMatchId) : null;
  const content = (
    <>
      <HeroIcon iconUrl={match.heroIconUrl} name={match.heroName} size={40} />
      <span className="an-match-hero">{match.heroName ?? "Unknown hero"}</span>
      <span className="an-match-badges">
        {match.context ? <span className="ui-pill">{contextLabel[match.context]}</span> : null}
        {match.parsed === false ? (
          <span className="ui-pill ui-pill-warn" title="Replay details are not included in these stats.">
            Basic stats
          </span>
        ) : null}
        {resultPill(match.won)}
      </span>
      <span className="an-match-line ui-mono">
        {formatCount(match.kills)}/{formatCount(match.deaths)}/{formatCount(match.assists)} · GPM {formatWhole(match.gpm)} · XPM{" "}
        {formatWhole(match.xpm)} · {formatDuration(match.durationSeconds)}
      </span>
      <span className="an-match-line ui-muted">
        {formatPlayedAt(match.playedAt)}
        {match.side ? ` · ${sideLabel[match.side]}` : ""}
        {where ? ` · ${where}` : ""}
        {match.dotaMatchId ? ` · Match ${match.dotaMatchId}` : ""}
      </span>
    </>
  );

  return (
    <li className="an-match-item" data-testid="personal-recent-match">
      {href ? (
        <Link className="an-match an-match-link" data-tip="Open the game page" href={href} prefetch={false}>
          {content}
        </Link>
      ) : (
        <div className="an-match">{content}</div>
      )}
    </li>
  );
}

/**
 * Top heroes and recent matches of the snapshot (#163), side by side. Loading, error and EMPTY are handled here,
 * independent of recent form.
 */
export function SnapshotLists({
  filtered,
  heroLink,
  resource
}: Readonly<{ filtered: boolean; heroLink?: HeroLink; resource: AnalyticsResource<PersonalAnalyticsSnapshot> }>) {
  const snapshot = resource.data;

  function body() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? "This couldn't be loaded."} onRetry={resource.reload} />;
    }

    if (!snapshot) {
      return (
        <div className="ui-grid-2 an-columns">
          <PanelLoading label="Loading top heroes" />
          <PanelLoading label="Loading recent matches" />
        </div>
      );
    }

    if (snapshot.state === "EMPTY") {
      return <PersonalEmptyState filtered={filtered} pendingImports={snapshot.coverage.imports.pending} />;
    }

    return (
      <div className="ui-grid-2 an-columns">
        <Section title="Top heroes">
          <HeroesTable heroLink={heroLink} heroes={snapshot.heroes} />
        </Section>
        <Section title="Recent matches">
          {snapshot.recentMatches.length === 0 ? (
            <p className="ui-muted">No recent matches with a played time.</p>
          ) : (
            <ul className="ui-card ui-card-flush an-matches">
              {snapshot.recentMatches.map((match) => (
                <RecentMatchRow key={match.matchGameId ?? match.dotaMatchId} match={match} />
              ))}
            </ul>
          )}
        </Section>
      </div>
    );
  }

  return (
    <div aria-busy={resource.status === "loading"} data-testid="personal-snapshot">
      {body()}
    </div>
  );
}
