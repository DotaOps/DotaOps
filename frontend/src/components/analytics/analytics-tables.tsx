import { AnalyticsEmptyBlock } from "@/components/analytics/analytics-empty-block";
import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  formatAnalyticsDateTime,
  matchTeamsLabel,
  matchWinnerLabel,
  safeMetricNumber
} from "@/components/analytics/analytics-formatters";
import {
  type AnalyticsMatchHistory,
  type HeroAnalyticsMetric,
  type PlayerHeroPerformance
} from "@/lib/analytics-data";
import { classNames, formatPercent } from "@/lib/utils";

type HeroSelectHandler = (heroId: string, heroName: string | null) => void;

export function MatchHistoryList({
  emptyText,
  matches
}: Readonly<{
  emptyText: string;
  matches: AnalyticsMatchHistory[];
}>) {
  if (matches.length === 0) {
    return <AnalyticsEmptyBlock title={emptyText} detail="Match history rows will appear after imported match records are processed." />;
  }

  return (
    <div className="analytics-real-table-wrap">
      <table className="analytics-real-table an-stack an-stack-roomy">
        <thead>
          <tr>
            <th>Dota Match ID</th>
            <th>Tournament</th>
            <th>Teams</th>
            <th>Game</th>
          </tr>
        </thead>
        <tbody>
          {matches.map((match, index) => (
            <tr key={`${match.matchId ?? "match"}-${match.matchGameId ?? index}`}>
              <td>
                <strong>{match.dotaMatchId ?? "No data"}</strong>
                <span>Official match history</span>
              </td>
              <td data-label="Tournament">
                <strong>{match.tournamentName ?? "Tournament unavailable"}</strong>
                <span>{formatAnalyticsDateTime(match.playedAt)}</span>
              </td>
              <td data-label="Teams">
                <strong>{matchTeamsLabel(match)}</strong>
                <span>{matchWinnerLabel(match)}</span>
              </td>
              <td data-label="Game">
                <strong>{match.matchGameId ?? "No game ID"}</strong>
                <span>{match.matchId ?? "No match ID"}</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function PlayerHeroPerformanceTable({
  heroes,
  onSelectHero,
  selectedHeroId
}: Readonly<{
  heroes: PlayerHeroPerformance[];
  onSelectHero?: HeroSelectHandler;
  selectedHeroId?: string | null;
}>) {
  if (heroes.length === 0) {
    return (
      <AnalyticsEmptyBlock
        title="No hero-specific analytics yet."
        detail="Hero breakdown rows will appear after imported matches link heroes to your player profile."
      />
    );
  }

  return (
    <div className="analytics-real-table-wrap">
      <table className="analytics-real-table cmp-fit an-stack an-stack-roomy">
        <thead>
          <tr>
            <th>Hero</th>
            <th>Games</th>
            <th>Avg KDA</th>
            <th>GPM / XPM</th>
            <th>Damage</th>
          </tr>
        </thead>
        <tbody>
          {heroes.slice(0, 12).map((hero) => {
            const isSelected = Boolean(hero.heroId && hero.heroId === selectedHeroId);

            return (
              <tr
                className={classNames(
                  onSelectHero && hero.heroId && "analytics-hero-selectable-row",
                  isSelected && "is-selected"
                )}
                key={`${hero.heroId ?? hero.heroName ?? "hero"}-${hero.recentMatchId ?? "recent"}`}
                onClick={onSelectHero && hero.heroId ? () => onSelectHero(hero.heroId as string, hero.heroName) : undefined}
              >
                <td>
                  <span className="an-hero-cell">
                    <HeroIcon iconUrl={hero.iconUrl} name={hero.heroName} size={28} />
                    <HeroSelectButton
                      heroId={hero.heroId}
                      heroName={hero.heroName}
                      isSelected={isSelected}
                      onSelectHero={onSelectHero}
                    />
                  </span>
                </td>
                <td data-label="Games">
                  <strong>{hero.matches}</strong>
                  <span>{hero.wins}-{hero.losses} · {formatPercent(hero.winRate)}</span>
                </td>
                <td data-label="Avg KDA">
                  <strong>{safeMetricNumber(hero.avgKda, 2)}</strong>
                  <span>{safeMetricNumber(hero.avgKills)} / {safeMetricNumber(hero.avgDeaths)} / {safeMetricNumber(hero.avgAssists)}</span>
                </td>
                <td data-label="GPM / XPM">
                  <strong>{Math.round(hero.avgGpm)} / {Math.round(hero.avgXpm)}</strong>
                  <span>LH/DN {safeMetricNumber(hero.avgLastHits)} / {safeMetricNumber(hero.avgDenies)}</span>
                </td>
                <td data-label="Damage">
                  <strong>{Math.round(hero.avgHeroDamage).toLocaleString("en-US")} hero</strong>
                  <span>{Math.round(hero.avgTowerDamage).toLocaleString("en-US")} tower · heal {Math.round(hero.avgHeroHealing).toLocaleString("en-US")}</span>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

export function HeroMatrix({
  heroes,
  onSelectHero,
  selectedHeroId
}: Readonly<{
  heroes: HeroAnalyticsMetric[];
  onSelectHero?: HeroSelectHandler;
  selectedHeroId?: string | null;
}>) {
  if (heroes.length === 0) {
    return <AnalyticsEmptyBlock title="No hero metrics available." detail="Hero performance rows will appear after imported matches include hero data." />;
  }

  return (
    <div className="analytics-real-table-wrap">
      <table className="analytics-real-table an-stack">
        <thead>
          <tr>
            <th>Hero</th>
            <th>Games</th>
            <th>W-L</th>
            <th>Win Rate</th>
            <th>KDA</th>
            <th>Avg Damage</th>
          </tr>
        </thead>
        <tbody>
          {heroes.slice(0, 12).map((hero) => {
            const isSelected = hero.heroId === selectedHeroId;

            return (
              <tr
                className={classNames(
                  onSelectHero && "analytics-hero-selectable-row",
                  isSelected && "is-selected"
                )}
                key={`${hero.heroId}-${hero.tournamentId ?? "global"}`}
                onClick={onSelectHero ? () => onSelectHero(hero.heroId, hero.localizedName) : undefined}
              >
                <td>
                  <HeroSelectButton
                    heroId={hero.heroId}
                    heroName={hero.localizedName}
                    isSelected={isSelected}
                    onSelectHero={onSelectHero}
                    secondaryLabel={hero.tournamentName ?? "Tournament aggregate"}
                  />
                </td>
                <td data-label="Games">{hero.gamesPlayed}</td>
                <td data-label="W-L">{hero.wins}-{hero.losses}</td>
                <td data-label="Win rate">{formatPercent(hero.winRate)}</td>
                <td data-label="KDA">{hero.kda.toFixed(2)}</td>
                <td data-label="Avg damage">{Math.round(hero.avgHeroDamage).toLocaleString("en-US")}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

function HeroSelectButton({
  heroId,
  heroName,
  isSelected,
  onSelectHero,
  secondaryLabel
}: Readonly<{
  heroId: string | null;
  heroName: string | null;
  isSelected: boolean;
  onSelectHero?: HeroSelectHandler;
  secondaryLabel?: string;
}>) {
  const title = heroName ?? "Hero unavailable";

  if (!heroId || !onSelectHero) {
    return (
      <>
        <strong>{title}</strong>
        {secondaryLabel ? <span>{secondaryLabel}</span> : null}
      </>
    );
  }

  return (
    <button
      aria-pressed={isSelected}
      className="analytics-hero-select-button"
      onClick={(event) => {
        event.stopPropagation();
        onSelectHero(heroId, heroName);
      }}
      type="button"
    >
      <strong>{title}</strong>
      {isSelected || secondaryLabel ? <span>{isSelected ? "Mastery selected" : secondaryLabel}</span> : null}
    </button>
  );
}
