"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { TournamentInsightsPanel } from "@/components/insights/insight-feed";
import { TeamLogo } from "@/components/stats/team-logo";
import { EmptyState } from "@/components/ui/ui";
import type { GameHeroRef, GameTeamRef } from "@/lib/public-game-data";
import { gameHeroHref, gameTeamHref } from "@/lib/public-game-format";
import { publicGamePath } from "@/lib/public-games-model";
import { publicSeriesPath } from "@/lib/public-series-format";
import {
  getTournamentAnalytics,
  type TournamentAnalytics,
  type TournamentGameRef
} from "@/lib/public-tournament-analytics-data";
import {
  EMPTY_TOURNAMENT_ANALYTICS_FILTERS,
  coverageMissing,
  coverageSummary,
  formatDurationClock,
  formatRatePct,
  hasTournamentAnalyticsFilters,
  isBackwardsRange,
  scopeOptions,
  scopeValue,
  stageSplitLabel,
  withScopeValue,
  type TournamentAnalyticsFilters
} from "@/lib/public-tournament-analytics-model";
import { classNames } from "@/lib/utils";

/** Heroes shown before "Show all heroes". */
const HERO_ROWS = 15;

/** The last answer, and the request (`key`) it or its error belongs to; a different current key means loading. */
interface LoadState {
  data: TournamentAnalytics | null;
  failed: boolean;
  key: string | null;
}

function TeamCell({ team }: Readonly<{ team: GameTeamRef | null }>) {
  const name = team?.name ?? "Unknown team";
  const href = gameTeamHref(team);
  const content = (
    <>
      <TeamLogo logoUrl={team?.logoUrl ?? null} name={name} size={20} />
      <span className="td-an-name">{name}</span>
    </>
  );

  return href ? (
    <Link className="td-an-entity td-team-link" href={href} prefetch={false}>{content}</Link>
  ) : (
    <span className="td-an-entity">{content}</span>
  );
}

function HeroCell({ hero }: Readonly<{ hero: GameHeroRef | null }>) {
  const name = hero?.name ?? "Unknown hero";
  const href = gameHeroHref(hero);
  const content = (
    <>
      <HeroIcon iconUrl={hero?.iconUrl ?? null} name={hero?.name ?? null} size={22} />
      <span className="td-an-name">{name}</span>
    </>
  );

  return href ? (
    <Link className="td-an-entity td-team-link" href={href} prefetch={false}>{content}</Link>
  ) : (
    <span className="td-an-entity">{content}</span>
  );
}

function Tile({ detail, label, value }: Readonly<{ detail?: React.ReactNode; label: string; value: React.ReactNode }>) {
  return (
    <div className="ui-stat td-an-tile">
      <span className="ui-label">{label}</span>
      <strong className="td-stat-value">{value}</strong>
      {detail ? <span className="ui-muted td-an-tile-detail">{detail}</span> : null}
    </div>
  );
}

/** The game's page, or its series' page when the game has no Dota match id. */
function gameHref(game: TournamentGameRef) {
  if (game.dotaMatchId) {
    return publicGamePath(game.dotaMatchId);
  }
  return game.matchId ? publicSeriesPath(game.matchId) : null;
}

function GameLink({ game }: Readonly<{ game: TournamentGameRef | null }>) {
  if (!game) {
    return <>—</>;
  }
  const label = `${game.radiantTeam?.name ?? "Radiant"} vs ${game.direTeam?.name ?? "Dire"}`;
  const href = gameHref(game);

  return href ? (
    <Link className="td-team-link" href={href} prefetch={false}>{label}</Link>
  ) : (
    <>{label}</>
  );
}

function Filters({
  data,
  filters,
  onChange
}: Readonly<{
  data: TournamentAnalytics | null;
  filters: TournamentAnalyticsFilters;
  onChange: (next: TournamentAnalyticsFilters) => void;
}>) {
  const options = data?.options;
  const scopes = options ? scopeOptions(options.stages, options.groups) : [];

  return (
    <fieldset aria-label="Analytics filters" className="td-an-filters">
      {scopes.length > 0 ? (
        <label className="ui-field">
          <span>Stage</span>
          <select className="ui-input" onChange={(event) => onChange(withScopeValue(filters, event.target.value))} value={scopeValue(filters)}>
            <option value="">All stages</option>
            {scopes.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </select>
        </label>
      ) : null}
      <label className="ui-field">
        <span>Team</span>
        <select className="ui-input" onChange={(event) => onChange({ ...filters, teamId: event.target.value || null })} value={filters.teamId ?? ""}>
          <option value="">All teams</option>
          {(options?.teams ?? []).map((team) => (
            <option key={team.id ?? team.name} value={team.id ?? ""}>{team.name ?? "Unknown team"}</option>
          ))}
        </select>
      </label>
      <label className="ui-field">
        <span>Hero</span>
        <select className="ui-input" onChange={(event) => onChange({ ...filters, heroId: event.target.value || null })} value={filters.heroId ?? ""}>
          <option value="">All heroes</option>
          {(options?.heroes ?? []).map((hero) => (
            <option key={hero.id ?? hero.name} value={hero.id ?? ""}>{hero.name ?? "Unknown hero"}</option>
          ))}
        </select>
      </label>
      <label className="ui-field">
        <span>From (UTC)</span>
        <input className="ui-input" onChange={(event) => onChange({ ...filters, fromDay: event.target.value || null })} type="date" value={filters.fromDay ?? ""} />
      </label>
      <label className="ui-field">
        <span>To (UTC)</span>
        <input className="ui-input" onChange={(event) => onChange({ ...filters, toDay: event.target.value || null })} type="date" value={filters.toDay ?? ""} />
      </label>
      {hasTournamentAnalyticsFilters(filters) ? (
        <button className="ui-button ui-button-quiet ui-button-sm td-an-clear" onClick={() => onChange(EMPTY_TOURNAMENT_ANALYTICS_FILTERS)} type="button">
          Clear filters
        </button>
      ) : null}
    </fieldset>
  );
}

function CoverageNote({ data, heroFiltered }: Readonly<{ data: TournamentAnalytics; heroFiltered: boolean }>) {
  const { coverage } = data;
  const missing = coverageMissing(coverage);

  return (
    <output className={classNames("td-an-coverage", coverage.partial && "is-partial")}>
      <strong>{coverageSummary(coverage)}</strong>
      {coverage.gamesPlayed > 0 ? ` (${formatRatePct(coverage.importedPercent)})` : null}
      {missing ? `: ${missing}.` : "."}{" "}
      {coverage.partial ? "Durations, sides, kills and heroes count only the imported games; series and game results count every played game. " : null}
      {coverage.gamesImported > 0
        ? `${coverage.gamesWithDraft} of ${coverage.gamesImported} imported games have a draft, so bans count only those.`
        : null}
      {heroFiltered ? " With a hero picked, only imported games where it was picked count." : null}
    </output>
  );
}

function Overview({ data }: Readonly<{ data: TournamentAnalytics }>) {
  const { overview, series, sides } = data;

  return (
    <div className="ui-card td-an-tiles" id="td-an-overview">
      <Tile
        detail={[
          `${series.finished} finished`,
          series.live > 0 ? `${series.live} live` : null,
          series.scheduled > 0 ? `${series.scheduled} upcoming` : null,
          series.cancelled > 0 ? `${series.cancelled} cancelled` : null
        ].filter(Boolean).join(" · ")}
        label="Series"
        value={series.total}
      />
      <Tile detail="Imported games in scope" label="Games analyzed" value={overview.games} />
      <Tile
        detail={overview.shortest || overview.longest ? (
          <>
            Shortest {formatDurationClock(overview.shortest?.durationSeconds ?? null)} (<GameLink game={overview.shortest} />), longest{" "}
            {formatDurationClock(overview.longest?.durationSeconds ?? null)} (<GameLink game={overview.longest} />)
          </>
        ) : null}
        label="Avg game length"
        value={formatDurationClock(overview.avgDurationSeconds)}
      />
      <Tile
        detail={sides.games > 0 ? `Radiant ${sides.radiantWins} – ${sides.direWins} Dire` : null}
        label="Radiant win rate"
        value={formatRatePct(sides.radiantWinRate)}
      />
      <Tile
        detail={overview.totalKills === null ? null : `${overview.totalKills} kills in all`}
        label="Kills per game"
        value={overview.avgKillsPerGame === null ? "—" : overview.avgKillsPerGame.toFixed(1)}
      />
    </div>
  );
}

function Teams({ data }: Readonly<{ data: TournamentAnalytics }>) {
  if (data.teams.length === 0) {
    return null;
  }

  return (
    <section aria-labelledby="td-an-teams" className="ui-stack">
      <h3 className="ui-section-title" id="td-an-teams">Teams</h3>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table">
          <thead>
            <tr>
              <th>Team</th>
              <th className="ui-num" title="Series wins and losses">Series</th>
              <th className="ui-num" title="Game wins and losses">Games</th>
              <th className="ui-num">Win %</th>
              <th className="ui-num td-an-hide-sm" title="Imported games of the team">Imported</th>
              <th className="ui-num td-an-hide-sm" title="Average length of the team's imported games">Avg length</th>
            </tr>
          </thead>
          <tbody>
            {data.teams.map((row, index) => (
              <tr key={row.team?.id ?? index}>
                <td><TeamCell team={row.team} /></td>
                <td className="ui-num">{row.seriesWins}–{row.seriesLosses}</td>
                <td className="ui-num">{row.wins}–{row.losses}</td>
                <td className="ui-num">{formatRatePct(row.winRate)}</td>
                <td className="ui-num td-an-hide-sm">{row.importedGames}</td>
                <td className="ui-num td-an-hide-sm">{formatDurationClock(row.avgDurationSeconds)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function Heroes({ data }: Readonly<{ data: TournamentAnalytics }>) {
  const [showAll, setShowAll] = useState(false);

  if (data.heroes.length === 0) {
    return null;
  }

  const rows = showAll ? data.heroes : data.heroes.slice(0, HERO_ROWS);

  return (
    <section aria-labelledby="td-an-heroes" className="ui-stack">
      <h3 className="ui-section-title" id="td-an-heroes">Hero meta</h3>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table">
          <thead>
            <tr>
              <th>Hero</th>
              <th className="ui-num">Picks</th>
              <th className="ui-num">Win %</th>
              <th className="ui-num td-an-hide-sm" title="Share of the imported games">Pick %</th>
              <th className="ui-num">Bans</th>
              <th className="ui-num td-an-hide-sm" title="Share of the games with a draft">Ban %</th>
              <th className="ui-num td-an-hide-xs" title="Picked or banned, share of the games with a draft">Contest %</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row, index) => (
              <tr key={row.hero?.id ?? index}>
                <td><HeroCell hero={row.hero} /></td>
                <td className="ui-num">{row.picks}</td>
                <td className="ui-num">{formatRatePct(row.winRate)}</td>
                <td className="ui-num td-an-hide-sm">{formatRatePct(row.pickRate)}</td>
                <td className="ui-num">{row.bans}</td>
                <td className="ui-num td-an-hide-sm">{formatRatePct(row.banRate)}</td>
                <td className="ui-num td-an-hide-xs">{formatRatePct(row.contestRate)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data.heroes.length > HERO_ROWS ? (
        <button className="ui-button ui-button-quiet ui-button-sm td-an-more" onClick={() => setShowAll((current) => !current)} type="button">
          {showAll ? "Show fewer heroes" : `Show all ${data.heroes.length} heroes`}
        </button>
      ) : null}
    </section>
  );
}

function Stages({ data }: Readonly<{ data: TournamentAnalytics }>) {
  if (data.stages.length < 2) {
    return null;
  }

  return (
    <section aria-labelledby="td-an-stages" className="ui-stack">
      <h3 className="ui-section-title" id="td-an-stages">By stage</h3>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table">
          <thead>
            <tr>
              <th>Stage</th>
              <th className="ui-num" title="Finished of all series">Series</th>
              <th className="ui-num" title="Imported of played games">Games</th>
              <th className="ui-num td-an-hide-sm" title="Wins by side in the imported games">Radiant–Dire</th>
              <th className="ui-num">Avg length</th>
            </tr>
          </thead>
          <tbody>
            {data.stages.map((row) => (
              <tr key={`${row.stage ?? ""}:${row.groupId ?? ""}`}>
                <td>{stageSplitLabel(row)}</td>
                <td className="ui-num">{row.seriesFinished} / {row.series}</td>
                <td className="ui-num">{row.gamesImported} / {row.gamesPlayed}</td>
                <td className="ui-num td-an-hide-sm">{row.gamesImported > 0 ? `${row.radiantWins}–${row.direWins}` : "—"}</td>
                <td className="ui-num">{formatDurationClock(row.avgDurationSeconds)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

/**
 * The Analytics tab of a public tournament (32. Implementiraj Tournament Analytics V1): series and game results, the
 * sample's durations, sides, kills and hero meta, and the split by stage, with filters and the import coverage. Loads
 * in the browser when the tab opens and again when a filter changes; the last answer stays on screen while it loads.
 */
export function TournamentAnalyticsView({ tournamentId }: Readonly<{ tournamentId: string }>) {
  const [filters, setFilters] = useState<TournamentAnalyticsFilters>(EMPTY_TOURNAMENT_ANALYTICS_FILTERS);
  const [state, setState] = useState<LoadState>({ data: null, failed: false, key: null });
  const [attempt, setAttempt] = useState(0);
  const backwards = isBackwardsRange(filters);
  const requestKey = `${attempt}:${JSON.stringify(filters)}`;

  useEffect(() => {
    if (backwards) {
      return;
    }

    const controller = new AbortController();
    getTournamentAnalytics(tournamentId, filters, controller.signal)
      .then((data) => setState({ data, failed: false, key: requestKey }))
      .catch(() => {
        if (!controller.signal.aborted) {
          setState((current) => ({ data: current.data, failed: true, key: requestKey }));
        }
      });

    return () => controller.abort();
  }, [backwards, filters, requestKey, tournamentId]);

  const loading = !backwards && state.key !== requestKey;
  const failed = !loading && state.failed;
  const { data } = state;

  return (
    <div aria-busy={loading} className="td-an">
      <Filters data={data} filters={filters} onChange={setFilters} />

      {backwards ? <p className="ui-alert ui-alert-error">The start date is after the end date.</p> : null}

      {failed ? (
        <div className="ui-alert ui-alert-error td-an-error">
          <span>The analytics couldn&apos;t be loaded. Try again in a moment.</span>
          <button className="ui-button ui-button-ghost ui-button-sm" onClick={() => setAttempt((current) => current + 1)} type="button">
            Retry
          </button>
        </div>
      ) : null}

      {!data && loading ? (
        <div aria-label="Loading analytics" className="td-an-loading">
          <span className="ui-bone td-an-bone" />
          <span className="ui-bone td-an-bone" />
          <span className="ui-bone td-an-bone-tall" />
        </div>
      ) : null}

      {data ? (
        <AnalyticsBody showInsights={!backwards && !loading && !failed} data={data} filters={filters} loading={loading} tournamentId={tournamentId} />
      ) : null}
    </div>
  );
}

/** The loaded analytics; dimmed while the next answer loads. */
function AnalyticsBody({
  showInsights,
  data,
  filters,
  loading,
  tournamentId
}: Readonly<{
  showInsights: boolean;
  data: TournamentAnalytics;
  filters: TournamentAnalyticsFilters;
  loading: boolean;
  tournamentId: string;
}>) {
  const empty = data.series.total === 0 && data.coverage.gamesPlayed === 0;

  return (
    <div className={classNames("td-an-body", loading && "is-busy")}>
      <CoverageNote data={data} heroFiltered={filters.heroId !== null} />
      {empty ? (
        <EmptyState
          detail={hasTournamentAnalyticsFilters(filters) ? "Change or clear the filters." : "Analytics show up once the tournament's series are played."}
          title="No series in this scope."
        />
      ) : (
        <>
          <Overview data={data} />
          <Teams data={data} />
          <Heroes data={data} />
          <Stages data={data} />
          {showInsights ? <TournamentInsightsPanel data={data} filters={filters} tournamentId={tournamentId} /> : null}
        </>
      )}
    </div>
  );
}
