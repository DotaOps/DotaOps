"use client";

import Link from "next/link";
import { useMemo } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { MatchHistoryList } from "@/components/analytics/analytics-tables";
import {
  countMetricValue,
  formatAnalyticsDateTime,
  matchTeamsLabel,
  safeMetricNumber
} from "@/components/analytics/analytics-formatters";
import { usePublicGames } from "@/hooks/use-public-games";
import {
  type AnalyticsMatchHistory,
  type PlayerComparisonMatch,
  type PlayerComparisonMatchPlayer
} from "@/lib/analytics-data";
import { publicGamesQuery } from "@/lib/public-games-data";
import { publicGamePath } from "@/lib/public-games-model";

import "@/components/analytics/comparison/comparison.css";

function comparisonMatchResult(player: PlayerComparisonMatchPlayer | null) {
  if (!player) {
    return "No player row";
  }

  if (player.won === true) {
    return "Win";
  }

  if (player.won === false) {
    return "Loss";
  }

  return "Result unavailable";
}

function comparisonMatchPlayerCell(player: PlayerComparisonMatchPlayer | null, fallbackName: string) {
  if (!player) {
    return (
      <>
        <strong>{fallbackName}</strong>
        <span>No player match row</span>
      </>
    );
  }

  return (
    <>
      <strong>{player.heroName ?? "Hero unavailable"} / {comparisonMatchResult(player)}</strong>
      <span>K/D/A {player.kills}-{player.deaths}-{player.assists} / KDA {safeMetricNumber(player.kda, 2)}</span>
      <span>GPM/XPM {countMetricValue(player.goldPerMin)} / {countMetricValue(player.xpPerMin)}</span>
      <span>{countMetricValue(player.heroDamage)} hero / {countMetricValue(player.towerDamage)} tower / heal {countMetricValue(player.heroHealing)}</span>
      <span>Net worth {countMetricValue(player.netWorth)} / side {player.teamSide ?? "unknown"}</span>
    </>
  );
}

function EnrichedMatchHistoryTable({
  fallbackMatches,
  leftName,
  matches,
  rightName
}: Readonly<{
  fallbackMatches: AnalyticsMatchHistory[];
  leftName: string;
  matches: PlayerComparisonMatch[];
  rightName: string;
}>) {
  // A game has a page only when it is public: those are the first player's public games.
  const profileId = matches.find((match) => match.profileA?.profileId)?.profileA?.profileId ?? null;
  const publicGames = usePublicGames(profileId ? publicGamesQuery({ profileId }) : null);
  const publicIds = useMemo(() => new Set(publicGames?.map((game) => game.dotaMatchId)), [publicGames]);

  if (matches.length === 0) {
    return <MatchHistoryList emptyText="No shared matches returned." matches={fallbackMatches} />;
  }

  return (
    <div className="analytics-real-table-wrap">
      <table className="analytics-real-table cmp-fit an-stack an-stack-roomy">
        <thead>
          <tr>
            <th>Match</th>
            <th>{leftName}</th>
            <th>{rightName}</th>
            <th>Context</th>
          </tr>
        </thead>
        <tbody>
          {matches.slice(0, 12).map((match, index) => (
            <tr {...rowNavigation} key={`${match.matchId ?? match.dotaMatchId ?? "match"}-${match.matchGameId ?? index}`}>
              <td>
                {match.dotaMatchId && publicIds.has(match.dotaMatchId) ? (
                  <Link
                    className="cmp-game-link"
                    data-row-link
                    href={publicGamePath(match.dotaMatchId)}
                    prefetch={false}
                  >
                    <strong>Dota {match.dotaMatchId}</strong>
                  </Link>
                ) : (
                  <strong>{match.dotaMatchId ? `Dota ${match.dotaMatchId}` : match.matchId ?? "Match unavailable"}</strong>
                )}
                <span>{formatAnalyticsDateTime(match.playedAt)}</span>
              </td>
              <td data-label={leftName}>{comparisonMatchPlayerCell(match.profileA, leftName)}</td>
              <td data-label={rightName}>{comparisonMatchPlayerCell(match.profileB, rightName)}</td>
              <td data-label="Context">
                <strong>{match.tournamentName ?? "Tournament unavailable"}</strong>
                <span>{matchTeamsLabel({
                  teamAId: match.teamAId,
                  teamAName: match.teamAName,
                  teamBId: match.teamBId,
                  teamBName: match.teamBName,
                  winnerTeamId: match.winnerTeamId
                })}</span>
                <span>Winner side {match.winnerSide ?? "unknown"}</span>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function EnrichedMatchHistoryPanel({
  fallbackMatches,
  leftName,
  matches,
  rightName
}: Readonly<{
  fallbackMatches: AnalyticsMatchHistory[];
  leftName: string;
  matches: PlayerComparisonMatch[];
  rightName: string;
}>) {
  return (
    <section className="an-subsection">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Shared games</h3>
          <p className="ui-section-desc">Games both players played in, newest first.</p>
        </div>
      </div>
      <EnrichedMatchHistoryTable
        fallbackMatches={fallbackMatches}
        leftName={leftName}
        matches={matches}
        rightName={rightName}
      />
    </section>
  );
}
