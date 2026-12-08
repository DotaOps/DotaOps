"use client";

import Link from "next/link";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { GameSection, SrOnly } from "@/components/stats/game/game-parts";
import type { GameHeroRef, GameTeamRef } from "@/lib/public-game-data";
import {
  EM_DASH,
  formatCount,
  formatDecimal,
  formatGameClock,
  formatShare,
  formatSlash,
  gamePlayerHref,
  gameTeamHref,
  heroLabel,
  playerLabel
} from "@/lib/public-game-format";
import { publicGamePath } from "@/lib/public-games-model";
import type { PublicSeries, SeriesGame, SeriesHeroGames, SeriesPlayer, SeriesTeam } from "@/lib/public-series-data";
import { coverageGaps, coverageLabel, gameStateLabel, killScore, parsedNote, winLossLabel } from "@/lib/public-series-format";
import { classNames } from "@/lib/utils";

import "@/components/stats/series/series.css";

/**
 * The series as a whole (34. Implementiraj Match Analytics V1): coverage, the games, and team and player totals over
 * the imported games. Reusable on any page that has a `PublicSeries`; the page around it brings the header. Missing
 * values are a dash, never 0.
 */
export function SeriesPanel({ data }: Readonly<{ data: PublicSeries }>) {
  return (
    <div className="sr-panel">
      <SeriesCoverageNote data={data} />
      <SeriesGames data={data} />
      <SeriesTeams data={data} />
      <SeriesPlayers data={data} />
    </div>
  );
}

function SeriesCoverageNote({ data }: Readonly<{ data: PublicSeries }>) {
  const gaps = coverageGaps(data.coverage);
  const parsed = parsedNote(data.coverage);
  const complete = data.coverage.gamesImported > 0 && gaps === null && data.coverage.gamesImported >= data.coverage.gamesPlayed;

  return (
    <p className={classNames("ui-alert sr-coverage", complete && "is-complete")} data-testid="series-coverage" role="note">
      <strong>{coverageLabel(data.coverage)}.</strong>
      {gaps ? <span>{` ${gaps}.`}</span> : null}
      {data.coverage.gamesImported > 0 && !complete ? <span> Totals count only the imported games.</span> : null}
      {parsed ? <span>{` ${parsed}`}</span> : null}
    </p>
  );
}

function TeamName({ team, fallback }: Readonly<{ fallback: string; team: GameTeamRef | null }>) {
  const name = team?.name ?? fallback;
  const href = gameTeamHref(team);

  return href ? (
    <Link className="gm-entity-link" href={href} prefetch={false}>
      {name}
    </Link>
  ) : (
    <span>{name}</span>
  );
}

function HeroIcons({ heroes, label }: Readonly<{ heroes: GameHeroRef[]; label: string }>) {
  if (heroes.length === 0) {
    return <span className="ui-muted">{EM_DASH}</span>;
  }

  return (
    <span aria-label={`${label}: ${heroes.map(heroLabel).join(", ")}`} className="sr-heroes" role="img">
      {heroes.map((hero, index) => (
        <span key={`${hero.id ?? "hero"}-${index}`} title={heroLabel(hero)}>
          <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={22} />
        </span>
      ))}
    </span>
  );
}

function HeroGamesIcons({ heroes, limit = 5 }: Readonly<{ heroes: SeriesHeroGames[]; limit?: number }>) {
  if (heroes.length === 0) {
    return <span className="ui-muted">{EM_DASH}</span>;
  }

  return (
    <span className="sr-heroes">
      {heroes.slice(0, limit).map((entry, index) => {
        const name = heroLabel(entry.hero);
        const title = `${name}: ${entry.games} ${entry.games === 1 ? "game" : "games"}, ${entry.wins} won`;
        return (
          <span className="sr-hero-games" key={`${entry.hero?.id ?? "hero"}-${index}`} title={title}>
            <HeroIcon iconUrl={entry.hero?.iconUrl ?? null} name={entry.hero?.name ?? null} size={22} />
            {entry.games > 1 ? <span aria-hidden="true" className="sr-hero-count">{entry.games}</span> : null}
            <SrOnly>{title}</SrOnly>
          </span>
        );
      })}
    </span>
  );
}

function stateTone(game: SeriesGame) {
  switch (game.state) {
    case "IMPORTED":
      return game.parsed ? "ui-pill-ok" : null;
    case "PENDING":
      return "ui-pill-warn";
    case "FAILED":
      return "ui-pill-accent";
    case "NOT_IMPORTED":
      return null;
  }
}

function winnerOf(game: SeriesGame) {
  if (game.winnerSide === "RADIANT") {
    return game.radiantTeam?.name ?? "Radiant";
  }

  if (game.winnerSide === "DIRE") {
    return game.direTeam?.name ?? "Dire";
  }

  return null;
}

function SeriesGames({ data }: Readonly<{ data: PublicSeries }>) {
  return (
    <GameSection
      description="Every game of the series that was not cancelled. Only imported games have stats and a game page."
      id="games"
      title="Games"
    >
      {data.games.length === 0 ? (
        <p className="ui-muted sr-empty">No games of this series are recorded yet.</p>
      ) : (
        <div className="gm-table-wrap">
          <table aria-labelledby="games-title" className="ui-table gm-table sr-games-table">
            <thead>
              <tr>
                <th scope="col">Game</th>
                <th scope="col">Winner</th>
                <th className="ui-num gm-hide-xs" scope="col">Duration</th>
                <th className="ui-num gm-hide-sm" scope="col">Kills</th>
                <th className="gm-hide-md" scope="col">Radiant</th>
                <th className="gm-hide-md" scope="col">Dire</th>
                <th scope="col">Data</th>
              </tr>
            </thead>
            <tbody>
              {data.games.map((game, index) => {
                const name = `Game ${game.gameNumber ?? index + 1}`;
                const winner = winnerOf(game);
                const tone = stateTone(game);
                return (
                  <tr data-testid="series-game" key={`${name}-${index}`}>
                    <th scope="row">
                      {game.dotaMatchId ? (
                        <Link className="gm-entity-link" href={publicGamePath(game.dotaMatchId)}>
                          {name}
                        </Link>
                      ) : (
                        name
                      )}
                    </th>
                    <td>{winner ?? <span className="ui-muted">No result</span>}</td>
                    <td className="ui-num gm-hide-xs">{formatGameClock(game.durationSeconds)}</td>
                    <td className="ui-num gm-hide-sm">{killScore(game.radiantScore, game.direScore)}</td>
                    <td className="gm-hide-md">
                      <span className="sr-side-team">{game.radiantTeam?.name ?? "Radiant"}</span>
                      <HeroIcons heroes={game.radiantHeroes} label={`${game.radiantTeam?.name ?? "Radiant"} heroes`} />
                    </td>
                    <td className="gm-hide-md">
                      <span className="sr-side-team">{game.direTeam?.name ?? "Dire"}</span>
                      <HeroIcons heroes={game.direHeroes} label={`${game.direTeam?.name ?? "Dire"} heroes`} />
                    </td>
                    <td>
                      <span className={classNames("ui-pill", tone)}>
                        {game.state === "IMPORTED" && !game.parsed ? "Imported, not parsed" : gameStateLabel(game.state)}
                      </span>
                      {game.state === "IMPORTED" && !game.complete ? (
                        <span className="ui-muted sr-incomplete" title="Some of the ten players are missing.">
                          {" "}Partial
                        </span>
                      ) : null}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </GameSection>
  );
}

const TEAM_FALLBACKS = ["Team A", "Team B"] as const;

function SeriesTeams({ data }: Readonly<{ data: PublicSeries }>) {
  const anyParsed = data.teams.some((team) => team.parsedGames > 0);

  return (
    <GameSection
      description="Sums over the imported games. Wards, stuns, towers and Roshan come from parsed games only."
      id="teams"
      notParsed={data.coverage.gamesImported > 0 && !anyParsed}
      title="Teams"
    >
      <div className="gm-table-wrap">
        <table aria-labelledby="teams-title" className="ui-table gm-table">
          <thead>
            <tr>
              <th className="gm-identity" scope="col">Team</th>
              <th className="ui-num" scope="col" title="Games won and lost among the imported games">W–L</th>
              <th className="ui-num" scope="col" title="Kills, deaths and assists">K/D/A</th>
              <th className="ui-num gm-hide-xs" scope="col" title="Average gold per minute of the team's players">GPM</th>
              <th className="ui-num gm-hide-sm" scope="col" title="Average experience per minute">XPM</th>
              <th className="ui-num gm-hide-sm" scope="col">Hero damage</th>
              <th className="ui-num gm-hide-md" scope="col">Tower damage</th>
              <th className="ui-num gm-hide-md" scope="col" title="Observer and sentry wards placed">Wards</th>
              <th className="ui-num gm-hide-md" scope="col" title="Seconds of stuns">Stuns</th>
              <th className="ui-num gm-hide-sm" scope="col" title="Towers destroyed">Towers</th>
              <th className="ui-num gm-hide-sm" scope="col">Roshan</th>
              <th className="gm-hide-md" scope="col">Heroes</th>
            </tr>
          </thead>
          <tbody>
            {data.teams.map((team, index) => (
              <SeriesTeamRow fallback={TEAM_FALLBACKS[index] ?? "Team"} key={team.team?.id ?? index} team={team} />
            ))}
          </tbody>
        </table>
      </div>
    </GameSection>
  );
}

function SeriesTeamRow({ fallback, team }: Readonly<{ fallback: string; team: SeriesTeam }>) {
  const wards =
    team.observersPlaced === null && team.sentriesPlaced === null
      ? EM_DASH
      : formatSlash(team.observersPlaced, team.sentriesPlaced);

  return (
    <tr data-testid="series-team">
      <th className="gm-identity" scope="row">
        <TeamName fallback={fallback} team={team.team} />
      </th>
      <td className="ui-num">{team.games > 0 ? winLossLabel(team.wins, team.games) : EM_DASH}</td>
      <td className="ui-num">{team.kills === null ? EM_DASH : formatSlash(team.kills, team.deaths, team.assists)}</td>
      <td className="ui-num gm-hide-xs">{formatCount(team.avgGpm)}</td>
      <td className="ui-num gm-hide-sm">{formatCount(team.avgXpm)}</td>
      <td className="ui-num gm-hide-sm">{formatCount(team.heroDamage)}</td>
      <td className="ui-num gm-hide-md">{formatCount(team.towerDamage)}</td>
      <td className="ui-num gm-hide-md">{wards}</td>
      <td className="ui-num gm-hide-md">{formatDecimal(team.stunSeconds, 1)}</td>
      <td className="ui-num gm-hide-sm">{formatCount(team.towerKills)}</td>
      <td className="ui-num gm-hide-sm">{formatCount(team.roshanKills)}</td>
      <td className="gm-hide-md">
        <HeroGamesIcons heroes={team.heroes} />
      </td>
    </tr>
  );
}

function SeriesPlayers({ data }: Readonly<{ data: PublicSeries }>) {
  const teamNames = new Map(
    data.teams.flatMap((team) => (team.team?.id ? [[team.team.id, team.team.name ?? team.team.tag ?? ""] as const] : []))
  );

  return (
    <GameSection
      description="Each player's totals and averages over the imported games of the series."
      id="players"
      title="Players"
    >
      {data.players.length === 0 ? (
        <p className="ui-muted sr-empty">No player stats yet: no game of this series is imported.</p>
      ) : (
        <div className="gm-table-wrap">
          <table aria-labelledby="players-title" className="ui-table gm-table">
            <thead>
              <tr>
                <th className="gm-identity" scope="col">Player</th>
                <th className="gm-hide-sm" scope="col">Team</th>
                <th className="gm-hide-xs" scope="col">Heroes</th>
                <th className="ui-num" scope="col" title="Games won and lost">W–L</th>
                <th className="ui-num" scope="col" title="Kills, deaths and assists">K/D/A</th>
                <th className="ui-num gm-hide-xs" scope="col" title="(Kills + assists) / deaths">KDA</th>
                <th className="ui-num gm-hide-sm" scope="col" title="Average gold per minute">GPM</th>
                <th className="ui-num gm-hide-md" scope="col" title="Average experience per minute">XPM</th>
                <th className="ui-num gm-hide-md" scope="col" title="Average last hits">LH</th>
                <th className="ui-num gm-hide-md" scope="col">Hero damage</th>
                <th className="ui-num gm-hide-md" scope="col" title="Observer and sentry wards placed">Wards</th>
                <th className="ui-num gm-hide-md" scope="col" title="Share of the team's fights, parsed games">Fights</th>
              </tr>
            </thead>
            <tbody>
              {data.players.map((player, index) => (
                <SeriesPlayerRow
                  key={player.player?.profileId ?? `unlinked-${index}`}
                  player={player}
                  teamName={player.teamId ? teamNames.get(player.teamId) ?? null : null}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
    </GameSection>
  );
}

function SeriesPlayerRow({ player, teamName }: Readonly<{ player: SeriesPlayer; teamName: string | null }>) {
  const name = playerLabel(player.player);
  const href = gamePlayerHref(player.player);
  const wards =
    player.observersPlaced === null && player.sentriesPlaced === null
      ? EM_DASH
      : formatSlash(player.observersPlaced, player.sentriesPlaced);

  return (
    <tr data-testid="series-player">
      <th className="gm-identity" scope="row">
        {href ? (
          <Link className="gm-player-name gm-entity-link" href={href} prefetch={false}>
            {name}
          </Link>
        ) : (
          <span className={classNames("gm-player-name", !player.player && "is-unlinked")}>{name}</span>
        )}
      </th>
      <td className="gm-hide-sm">{teamName || EM_DASH}</td>
      <td className="gm-hide-xs">
        <HeroGamesIcons heroes={player.heroes} limit={3} />
      </td>
      <td className="ui-num">{winLossLabel(player.wins, player.games)}</td>
      <td className="ui-num">{player.kills === null ? EM_DASH : formatSlash(player.kills, player.deaths, player.assists)}</td>
      <td className="ui-num gm-hide-xs">{formatDecimal(player.kda, 2)}</td>
      <td className="ui-num gm-hide-sm">{formatCount(player.avgGpm)}</td>
      <td className="ui-num gm-hide-md">{formatCount(player.avgXpm)}</td>
      <td className="ui-num gm-hide-md">{formatDecimal(player.avgLastHits, 1)}</td>
      <td className="ui-num gm-hide-md">{formatCount(player.heroDamage)}</td>
      <td className="ui-num gm-hide-md">{wards}</td>
      <td className="ui-num gm-hide-md">{formatShare(player.avgTeamfightParticipation)}</td>
    </tr>
  );
}
