"use client";

import { useEffect, useMemo, useState } from "react";

import { analyticsErrorMessage } from "@/components/analytics/analytics-errors";
import {
  formatAnalyticsDateTime,
  matchTeamsLabel,
  matchWinnerLabel
} from "@/components/analytics/analytics-formatters";
import {
  ABMetricTable,
  ComparisonSummaryBlock,
  SeriesMark,
  formatDelta,
  formatMetric,
  isComparable,
  leadClass,
  type Series
} from "@/components/analytics/comparison/comparison-summary";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { Section } from "@/components/ui/ui";
import {
  compareAnalyticsTeams,
  type AnalyticsFilters,
  type OrganizerTournamentAnalyticsResponse,
  type TeamAnalyticsMetric,
  type TeamComparisonResponse,
  type TeamHeroComparison,
  type TeamHeroMetric
} from "@/lib/analytics-data";

function HeroComparisonTable({
  heroes,
  nameA,
  nameB
}: Readonly<{ heroes: TeamHeroComparison[]; nameA: string; nameB: string }>) {
  if (heroes.length === 0) {
    return <p className="ui-muted">The two teams have no hero in common in this scope.</p>;
  }

  return (
    <div className="ui-card ui-card-flush ui-table-wrap" data-testid="team-hero-comparison">
      <table className="ui-table cmp-table an-stack an-stack-wide an-stack-roomy">
        <thead>
          <tr>
            <th scope="col">Hero</th>
            <th className="ui-num cmp-a" scope="col">
              <span className="cmp-th">
                <SeriesMark series="A" />
                {nameA}
              </span>
            </th>
            <th className="ui-num cmp-b" scope="col">
              <span className="cmp-th">
                <SeriesMark series="B" />
                {nameB}
              </span>
            </th>
            <th className="ui-num" scope="col">
              Win rate A − B
            </th>
            <th className="ui-num" scope="col">
              Pick rate A − B
            </th>
          </tr>
        </thead>
        <tbody>
          {heroes.map((hero) => (
            <tr data-hero-id={hero.heroId} key={hero.heroId}>
              <th scope="row">
                <span className="an-hero-cell">
                  <HeroIcon iconUrl={hero.iconUrl} name={hero.heroName} size={28} />
                  <span>
                    {hero.heroName}
                    {hero.sufficientSample ? null : (
                      <span className="cmp-cell-sub">Small sample (under {hero.minimumGames} games on a side)</span>
                    )}
                  </span>
                </span>
              </th>
              <td className="ui-num" data-label={`A · ${nameA}`}>
                <HeroSideCell hero={hero.teamA} />
              </td>
              <td className="ui-num" data-label={`B · ${nameB}`}>
                <HeroSideCell hero={hero.teamB} />
              </td>
              <td className={`ui-num ${leadClass(hero.delta?.winRate) ?? ""}`} data-label="Win rate A − B">
                {formatDelta(hero.delta?.winRate, 1, "%")}
              </td>
              <td className={`ui-num ${leadClass(hero.delta?.pickRate) ?? ""}`} data-label="Pick rate A − B">
                {formatDelta(hero.delta?.pickRate, 1, "%")}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function HeroSideCell({ hero }: Readonly<{ hero: TeamHeroMetric | null }>) {
  if (!hero) {
    return <>—</>;
  }

  return (
    <>
      {hero.gamesPlayed} of {hero.teamGames} games · {formatMetric(hero.winRate, 0, "%")} WR
      <span className="cmp-cell-sub">
        Picked {formatMetric(hero.pickRate, 0, "%")} · KDA {formatMetric(hero.kda, 2)}
      </span>
    </>
  );
}

function HeroPool({ heroes, name, series }: Readonly<{ heroes: TeamHeroMetric[]; name: string; series: Series }>) {
  const teamGames = heroes[0]?.teamGames ?? 0;

  return (
    <div className={`cmp-${series.toLowerCase()}`} data-testid={`team-hero-pool-${series.toLowerCase()}`}>
      <h3 className="cmp-pool-title">
        <SeriesMark series={series} />
        {name}
        <span className="ui-muted">· {teamGames} games</span>
      </h3>
      {heroes.length === 0 ? (
        <p className="ui-muted">No hero data for this team in this scope.</p>
      ) : (
        <div className="ui-card ui-card-flush ui-table-wrap">
          <table className="ui-table cmp-table an-stack">
            <thead>
              <tr>
                <th scope="col">Hero</th>
                <th className="ui-num" scope="col">
                  Games
                </th>
                <th className="ui-num" scope="col">
                  Picked
                </th>
                <th className="ui-num" scope="col">
                  Win rate
                </th>
                <th className="ui-num" scope="col">
                  KDA
                </th>
              </tr>
            </thead>
            <tbody>
              {heroes.map((hero) => (
                <tr data-team-id={hero.teamId} key={hero.heroId}>
                  <th scope="row">
                    <span className="an-hero-cell">
                      <HeroIcon iconUrl={hero.iconUrl} name={hero.heroName} size={24} />
                      {hero.heroName}
                    </span>
                  </th>
                  <td className="ui-num" data-label="Games">
                    {hero.gamesPlayed}
                  </td>
                  <td className="ui-num" data-label="Picked">
                    {formatMetric(hero.pickRate, 0, "%")}
                  </td>
                  <td className="ui-num" data-label="Win rate">
                    {formatMetric(hero.winRate, 0, "%")}
                  </td>
                  <td className="ui-num" data-label="KDA">
                    {formatMetric(hero.kda, 2)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

function TeamComparisonResult({ comparison }: Readonly<{ comparison: TeamComparisonResponse }>) {
  const nameA = comparison.summary?.sideA.name ?? comparison.teamA?.teamName ?? "Team A";
  const nameB = comparison.summary?.sideB.name ?? comparison.teamB?.teamName ?? "Team B";
  const { delta, teamA, teamB } = comparison;

  return (
    <>
      {comparison.summary ? <ComparisonSummaryBlock summary={comparison.summary} /> : null}
      {isComparable(comparison.summary) ? (
        <>
          <ABMetricTable
            nameA={nameA}
            nameB={nameB}
            rows={[
              { a: teamA?.gamesPlayed, b: teamB?.gamesPlayed, delta: delta?.gamesPlayed, digits: 0, label: "Games" },
              { a: teamA?.wins, b: teamB?.wins, delta: delta?.wins, digits: 0, label: "Wins" },
              { a: teamA?.winRate, b: teamB?.winRate, delta: delta?.winRate, label: "Win rate", suffix: "%" },
              { a: teamA?.avgKda, b: teamB?.avgKda, delta: delta?.avgKda, digits: 2, label: "KDA" },
              { a: teamA?.avgKills, b: teamB?.avgKills, delta: delta?.avgKills, label: "Kills per game" },
              {
                a: teamA?.avgDeaths,
                b: teamB?.avgDeaths,
                delta: delta?.avgDeaths,
                label: "Deaths per game",
                lowerIsBetter: true
              },
              { a: teamA?.avgGpm, b: teamB?.avgGpm, delta: delta?.avgGpm, digits: 0, label: "GPM (per player)" },
              { a: teamA?.avgXpm, b: teamB?.avgXpm, delta: delta?.avgXpm, digits: 0, label: "XPM (per player)" }
            ]}
            testId="team-comparison-metrics"
          />

          <Section
            description="Each team's own games are the base for its numbers, so the pick rates can differ."
            title="Heroes both teams played"
          >
            <HeroComparisonTable heroes={comparison.heroComparisons} nameA={nameA} nameB={nameB} />
          </Section>

          <Section description="Most played heroes per team, never added together." title="Hero pools">
            <div className="cmp-pools">
              <HeroPool heroes={comparison.teamAHeroes} name={nameA} series="A" />
              <HeroPool heroes={comparison.teamBHeroes} name={nameB} series="B" />
            </div>
          </Section>

          <Section title="Head-to-head games">
            {comparison.recentMatches.length === 0 ? (
              <p className="ui-muted">These teams have not played each other in this scope.</p>
            ) : (
              <ul className="ui-card ui-card-flush ui-list" data-testid="team-head-to-head">
                {comparison.recentMatches.map((match, index) => (
                  <li className="cmp-h2h" key={match.matchGameId ?? match.matchId ?? `match-${index}`}>
                    <strong>{matchTeamsLabel(match)}</strong>
                    <span className="ui-muted">
                      {matchWinnerLabel(match)} · {match.tournamentName ?? "Tournament unknown"} ·{" "}
                      {formatAnalyticsDateTime(match.playedAt)}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </Section>
        </>
      ) : null}
    </>
  );
}

/** Team A vs team B inside one tournament (organizer and admin). */
export function TeamComparisonPanel({
  analytics,
  appliedFilters
}: Readonly<{
  analytics: OrganizerTournamentAnalyticsResponse;
  appliedFilters: AnalyticsFilters;
}>) {
  const [comparison, setComparison] = useState<TeamComparisonResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isComparing, setIsComparing] = useState(false);
  const [leftId, setLeftId] = useState("");
  const [rightId, setRightId] = useState("");
  const [reloadKey, setReloadKey] = useState(0);
  const teams = useMemo(() => {
    const unique = new Map<string, TeamAnalyticsMetric>();

    for (const team of [...analytics.teamComparison, ...analytics.topTeams]) {
      unique.set(team.teamId, team);
    }

    return [...unique.values()];
  }, [analytics.teamComparison, analytics.topTeams]);

  const effectiveLeftId = leftId || teams[0]?.teamId || "";
  const effectiveRightId =
    (rightId && rightId !== effectiveLeftId ? rightId : "") ||
    teams.find((team) => team.teamId !== effectiveLeftId)?.teamId ||
    "";

  useEffect(() => {
    let cancelled = false;

    async function runComparison() {
      if (!effectiveLeftId || !effectiveRightId || effectiveLeftId === effectiveRightId) {
        setComparison(null);
        return;
      }

      setIsComparing(true);
      setError(null);

      try {
        const response = await compareAnalyticsTeams({
          filters: {
            from: appliedFilters.from,
            heroId: appliedFilters.heroId,
            limit: 20,
            to: appliedFilters.to,
            tournamentId: analytics.tournamentId
          },
          teamAId: effectiveLeftId,
          teamBId: effectiveRightId
        });

        if (!cancelled) {
          setComparison(response);
        }
      } catch (error) {
        if (!cancelled) {
          setComparison(null);
          setError(analyticsErrorMessage(error));
        }
      } finally {
        if (!cancelled) {
          setIsComparing(false);
        }
      }
    }

    void runComparison();

    return () => {
      cancelled = true;
    };
  }, [analytics.tournamentId, appliedFilters.from, appliedFilters.heroId, appliedFilters.to, effectiveLeftId, effectiveRightId, reloadKey]);

  return (
    <Section
      description="Both teams are measured on the same filters; each keeps its own numbers."
      title="Team vs Team"
    >
      <div className="cmp-stack" data-testid="team-comparison">
        {teams.length < 2 ? (
          <p className="ui-muted">This tournament needs at least two analysed teams to compare.</p>
        ) : (
          <>
            <div className="cmp-controls">
              <label className="ui-field cmp-a">
                <span className="ui-label cmp-th">
                  <SeriesMark series="A" /> Team A
                </span>
                <select
                  className="ui-input"
                  data-testid="team-compare-a"
                  onChange={(event) => setLeftId(event.target.value)}
                  value={effectiveLeftId}
                >
                  {teams.map((team) => (
                    <option key={`left-${team.teamId}`} value={team.teamId}>
                      {team.teamName}
                    </option>
                  ))}
                </select>
              </label>
              <label className="ui-field cmp-b">
                <span className="ui-label cmp-th">
                  <SeriesMark series="B" /> Team B
                </span>
                <select
                  className="ui-input"
                  data-testid="team-compare-b"
                  onChange={(event) => setRightId(event.target.value)}
                  value={effectiveRightId}
                >
                  {teams
                    .filter((team) => team.teamId !== effectiveLeftId)
                    .map((team) => (
                      <option key={`right-${team.teamId}`} value={team.teamId}>
                        {team.teamName}
                      </option>
                    ))}
                </select>
              </label>
            </div>
            {error ? <PanelError message={error} onRetry={() => setReloadKey((key) => key + 1)} /> : null}
            {isComparing && !comparison ? <PanelLoading label="Comparing teams" /> : null}
            {comparison && !error ? <TeamComparisonResult comparison={comparison} /> : null}
          </>
        )}
      </div>
    </Section>
  );
}
