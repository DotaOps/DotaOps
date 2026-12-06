"use client";

import { ArrowLeftRight } from "lucide-react";
import { useEffect, useMemo, useState } from "react";

import { analyticsErrorMessage } from "@/components/analytics/analytics-errors";
import { EnrichedMatchHistoryPanel } from "@/components/analytics/comparison/enriched-match-history-panel";
import {
  ABMetricTable,
  ComparisonSummaryBlock,
  isComparable
} from "@/components/analytics/comparison/comparison-summary";
import {
  PlayerCandidateDataWarnings,
  PlayerComparisonWarnings
} from "@/components/analytics/comparison/comparison-warnings";
import { PlayerHeroDetailsPanel } from "@/components/analytics/comparison/player-hero-details-panel";
import { SharedHeroComparisonTable } from "@/components/analytics/comparison/shared-hero-comparison-table";
import { PlayerComparisonSearch } from "@/components/player-comparison-search";
import { EmptyState } from "@/components/ui/ui";
import {
  compareAnalyticsPlayers,
  getMyTeamLookups,
  getTeamPlayerLookups,
  type AnalyticsFilters,
  type PlayerAnalyticsMetric,
  type PlayerComparisonCandidate,
  type PlayerComparisonMetric,
  type PlayerComparisonMetricDelta,
  type PlayerComparisonResponse,
  type TeamPlayerLookup
} from "@/lib/analytics-data";
import { type CurrentUserProfile } from "@/lib/auth";

function headlineRows(
  a: PlayerComparisonMetric | null,
  b: PlayerComparisonMetric | null,
  delta: PlayerComparisonMetricDelta | null
) {
  return [
    { a: a?.gamesPlayed, b: b?.gamesPlayed, delta: delta?.gamesPlayed, digits: 0, label: "Games" },
    { a: a?.winRate, b: b?.winRate, delta: delta?.winRate, label: "Win rate", suffix: "%" },
    { a: a?.kda, b: b?.kda, delta: delta?.kda, digits: 2, label: "KDA" },
    { a: a?.avgKills, b: b?.avgKills, delta: delta?.avgKills, label: "Kills" },
    { a: a?.avgDeaths, b: b?.avgDeaths, delta: delta?.avgDeaths, label: "Deaths", lowerIsBetter: true },
    { a: a?.avgAssists, b: b?.avgAssists, delta: delta?.avgAssists, label: "Assists" },
    { a: a?.avgGpm, b: b?.avgGpm, delta: delta?.avgGpm, digits: 0, label: "GPM" },
    { a: a?.avgXpm, b: b?.avgXpm, delta: delta?.avgXpm, digits: 0, label: "XPM" },
    { a: a?.avgLastHits, b: b?.avgLastHits, delta: delta?.avgLastHits, digits: 0, label: "Last hits" },
    { a: a?.avgNetWorth, b: b?.avgNetWorth, delta: delta?.avgNetWorth, digits: 0, label: "Net worth" },
    { a: a?.avgHeroDamage, b: b?.avgHeroDamage, delta: delta?.avgHeroDamage, digits: 0, label: "Hero damage" },
    { a: a?.avgTowerDamage, b: b?.avgTowerDamage, delta: delta?.avgTowerDamage, digits: 0, label: "Tower damage" },
    { a: a?.avgHeroHealing, b: b?.avgHeroHealing, delta: delta?.avgHeroHealing, digits: 0, label: "Hero healing" }
  ];
}

/** Everything under the pickers: scope and samples first, then A and B side by side only when they can be compared. */
function PlayerComparisonResult({ comparison }: Readonly<{ comparison: PlayerComparisonResponse }>) {
  const headline = comparison.headlineComparison;
  const nameA = comparison.summary?.sideA.name ?? headline?.profileA?.displayName ?? "Player A";
  const nameB = comparison.summary?.sideB.name ?? headline?.profileB?.displayName ?? "Player B";

  return (
    <div className="cmp-stack" data-testid="player-comparison-result">
      {comparison.summary ? <ComparisonSummaryBlock summary={comparison.summary} /> : null}
      {isComparable(comparison.summary) ? (
        <>
          <PlayerComparisonWarnings warnings={comparison.warnings} />
          <ABMetricTable
            caption="Per-game averages, each player over their own games in this scope."
            nameA={nameA}
            nameB={nameB}
            rows={headlineRows(headline?.profileA ?? null, headline?.profileB ?? null, headline?.delta ?? null)}
            testId="player-comparison-metrics"
          />
          <section className="cmp-pools">
            <PlayerHeroDetailsPanel heroDetails={comparison.profileAHeroDetails} playerName={nameA} series="A" />
            <PlayerHeroDetailsPanel heroDetails={comparison.profileBHeroDetails} playerName={nameB} series="B" />
          </section>
          <section className="an-subsection">
            <div className="ui-section-head">
              <div>
                <h3 className="ui-section-title">Shared heroes</h3>
                <p className="ui-section-desc">Heroes both players played, each with their own games.</p>
              </div>
            </div>
            <SharedHeroComparisonTable heroes={comparison.sharedHeroComparisons} nameA={nameA} nameB={nameB} />
          </section>
          <EnrichedMatchHistoryPanel
            fallbackMatches={comparison.recentMatches}
            leftName={nameA}
            matches={comparison.enrichedMatchHistory}
            rightName={nameB}
          />
        </>
      ) : null}
    </div>
  );
}

type QuickPick = PlayerComparisonCandidate & { isSelf: boolean };

function gamesByProfile(players: PlayerAnalyticsMetric[]) {
  const games = new Map<string, number>();
  for (const player of players) {
    games.set(player.profileId, (games.get(player.profileId) ?? 0) + (player.gamesPlayed ?? 0));
  }
  return games;
}

function quickPick(
  profileId: string,
  displayName: string,
  nickname: string | null,
  team: { teamId: string | null; teamName: string | null },
  games: number,
  isSelf: boolean,
  avatarUrl: string | null = null
): QuickPick {
  return {
    analyticsGamesCount: games,
    avatarUrl,
    displayName,
    hasAnalyticsData: games > 0,
    isSelf,
    label: games > 0 ? `${games.toLocaleString("en-US")} analytics games` : isSelf ? "You" : "Teammate",
    nickname,
    profileId,
    teamId: team.teamId,
    teamName: team.teamName
  };
}

/** One side of the comparison: a search over every player (or team name), with one-click picks for you and your teammates. */
function PlayerSlot({
  excludedProfileId,
  label,
  onChange,
  quickPicks,
  searchFilters,
  selected
}: Readonly<{
  excludedProfileId: string;
  label: string;
  onChange: (candidate: PlayerComparisonCandidate | null) => void;
  quickPicks: QuickPick[];
  searchFilters: AnalyticsFilters;
  selected: PlayerComparisonCandidate | null;
}>) {
  const picks = quickPicks.filter((pick) => pick.profileId !== excludedProfileId);

  return (
    <div className="cmp-slot">
      <PlayerComparisonSearch
        excludedProfileId={excludedProfileId}
        filters={searchFilters}
        label={label}
        onClear={() => onChange(null)}
        onSelect={onChange}
        placeholder="Search a player or a team"
        selectedCandidate={selected}
      />
      {picks.length > 0 ? (
        <div aria-label={`Quick picks for ${label}`} className="cmp-quick-picks" role="group">
          {picks.map((pick) => (
            <button
              aria-pressed={selected?.profileId === pick.profileId}
              className={selected?.profileId === pick.profileId ? "cmp-chip is-active" : "cmp-chip"}
              key={pick.profileId}
              onClick={() => onChange(pick)}
              type="button"
            >
              {pick.isSelf ? `${pick.displayName} (you)` : pick.displayName}
            </button>
          ))}
        </div>
      ) : null}
    </div>
  );
}

export function PlayerComparisonPanel({
  appliedFilters,
  currentProfile,
  currentProfileId,
  fallbackPlayers
}: Readonly<{
  appliedFilters: AnalyticsFilters;
  currentProfile: CurrentUserProfile | null;
  currentProfileId: string;
  fallbackPlayers: PlayerAnalyticsMetric[];
}>) {
  const [comparison, setComparison] = useState<PlayerComparisonResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isComparing, setIsComparing] = useState(false);
  const [teammates, setTeammates] = useState<TeamPlayerLookup[]>([]);
  const [left, setLeft] = useState<PlayerComparisonCandidate | null>(null);
  const [leftTouched, setLeftTouched] = useState(false);
  const [right, setRight] = useState<PlayerComparisonCandidate | null>(null);

  // Your teammates across your teams, for the one-click picks. A player without a team simply has no chips.
  useEffect(() => {
    let cancelled = false;

    async function loadTeammates() {
      try {
        const teams = await getMyTeamLookups(20);
        const rosters = await Promise.all(teams.map((team) => getTeamPlayerLookups(team.teamId, 100)));
        if (!cancelled) {
          setTeammates(rosters.flat());
        }
      } catch {
        if (!cancelled) {
          setTeammates([]);
        }
      }
    }

    if (currentProfileId) {
      void loadTeammates();
    }

    return () => {
      cancelled = true;
    };
  }, [currentProfileId]);

  const games = useMemo(() => gamesByProfile(fallbackPlayers), [fallbackPlayers]);
  const selfPick = useMemo(() => {
    if (!currentProfileId || !currentProfile) {
      return null;
    }
    const own = fallbackPlayers.find((player) => player.profileId === currentProfileId);
    return quickPick(
      currentProfileId,
      currentProfile.displayName ?? currentProfile.nickname,
      currentProfile.nickname,
      { teamId: own?.teamId ?? null, teamName: own?.teamName ?? null },
      games.get(currentProfileId) ?? 0,
      true,
      currentProfile.avatarUrl
    );
  }, [currentProfile, currentProfileId, fallbackPlayers, games]);
  const quickPicks = useMemo(() => {
    const picks = new Map<string, QuickPick>();
    if (selfPick) {
      picks.set(selfPick.profileId, selfPick);
    }
    for (const mate of teammates) {
      if (!picks.has(mate.profileId)) {
        picks.set(
          mate.profileId,
          quickPick(
            mate.profileId,
            mate.displayName,
            mate.nickname,
            { teamId: mate.teamId, teamName: mate.teamName },
            games.get(mate.profileId) ?? 0,
            false
          )
        );
      }
    }
    return [...picks.values()];
  }, [games, selfPick, teammates]);

  // Player A starts as you until you pick someone else.
  const playerA = leftTouched ? left : left ?? selfPick;
  const playerB = right;
  const searchFilters = useMemo(
    () => ({
      from: appliedFilters.from,
      heroId: appliedFilters.heroId,
      limit: 10,
      to: appliedFilters.to,
      tournamentId: appliedFilters.tournamentId
    }),
    [appliedFilters.from, appliedFilters.heroId, appliedFilters.to, appliedFilters.tournamentId]
  );
  const samePlayerSelected = Boolean(playerA && playerB && playerA.profileId === playerB.profileId);
  const missingData = [playerA, playerB]
    .filter((candidate): candidate is PlayerComparisonCandidate => Boolean(candidate))
    .filter((candidate) => !candidate.hasAnalyticsData && !(candidate as Partial<QuickPick>).isSelf);
  const playerAId = playerA?.profileId ?? "";
  const playerBId = playerB?.profileId ?? "";

  useEffect(() => {
    let cancelled = false;

    async function runComparison() {
      if (!playerAId || !playerBId || playerAId === playerBId) {
        setComparison(null);
        return;
      }

      setIsComparing(true);
      setError(null);

      try {
        // No team filter: teammates are compared on their shared team's games, anyone else on public games.
        const response = await compareAnalyticsPlayers({
          filters: {
            from: appliedFilters.from,
            heroId: appliedFilters.heroId,
            limit: appliedFilters.limit,
            to: appliedFilters.to,
            tournamentId: appliedFilters.tournamentId
          },
          profileAId: playerAId,
          profileBId: playerBId
        });

        if (!cancelled) {
          setComparison(response);
        }
      } catch (caught) {
        if (!cancelled) {
          setComparison(null);
          setError(analyticsErrorMessage(caught));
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
  }, [appliedFilters.from, appliedFilters.heroId, appliedFilters.limit, appliedFilters.to, appliedFilters.tournamentId, playerAId, playerBId]);

  return (
    <section className="ui-section cmp-panel">
      <div className="ui-section-head">
        <div>
          <h2 className="ui-section-title">Player vs player</h2>
          <p className="ui-section-desc">
            Pick any two players. Teammates are compared on games for your shared team; anyone else on public
            tournament games.
          </p>
        </div>
      </div>
      <div className="ui-card cmp-slots">
        <PlayerSlot
          excludedProfileId={playerBId}
          label="Player A"
          onChange={(candidate) => {
            setLeftTouched(true);
            setLeft(candidate);
          }}
          quickPicks={quickPicks}
          searchFilters={searchFilters}
          selected={playerA}
        />
        <button
          aria-label="Swap players"
          className="cmp-swap"
          disabled={!playerA && !playerB}
          onClick={() => {
            setLeftTouched(true);
            setLeft(playerB);
            setRight(playerA);
          }}
          title="Swap players"
          type="button"
        >
          <ArrowLeftRight aria-hidden="true" size={16} />
        </button>
        <PlayerSlot
          excludedProfileId={playerAId}
          label="Player B"
          onChange={setRight}
          quickPicks={quickPicks}
          searchFilters={searchFilters}
          selected={playerB}
        />
      </div>
      {!playerA || !playerB ? (
        <p className="ui-muted cmp-hint" data-testid="player-comparison-hint">
          {!playerA ? "Pick Player A." : "Pick Player B: search a name or a team, or click a teammate."}
        </p>
      ) : null}
      {isComparing ? (
        <p aria-live="polite" className="ui-muted" role="status">
          Comparing players…
        </p>
      ) : null}
      {error ? (
        <p className="ui-alert ui-alert-error" role="alert">
          The comparison couldn&apos;t be loaded. {error}
        </p>
      ) : null}
      {samePlayerSelected ? <EmptyState detail="Pick a different player for A or B." title="Pick two different players." /> : null}
      {missingData.length > 0 ? <PlayerCandidateDataWarnings candidates={missingData} /> : null}
      {!error && comparison ? <PlayerComparisonResult comparison={comparison} /> : null}
    </section>
  );
}
