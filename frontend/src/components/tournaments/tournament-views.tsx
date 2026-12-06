import Link from "next/link";

import { TeamLogo } from "@/components/stats/team-logo";
import { SeriesGameLinks, type SeriesGamesById } from "@/components/tournaments/series-game-links";
import { teamPagePath } from "@/lib/public-stats-paths";
import type { BracketSlot, TournamentBracket } from "@/lib/tournament-bracket-data";
import type { GroupStanding, PublicTournamentGroup } from "@/lib/tournament-group-data";
import type { MatchTeam, TournamentMatch } from "@/lib/tournament-match-data";
import { classNames, formatDateTime } from "@/lib/utils";

function titleCase(value: string) {
  const text = value.replace(/[_-]+/g, " ").trim();

  return text ? text.charAt(0).toUpperCase() + text.slice(1) : "";
}

function matchPill(status: string) {
  if (status === "live") {
    return "ui-pill ui-pill-accent";
  }

  if (status === "finished") {
    return "ui-pill";
  }

  if (status === "cancelled") {
    return "ui-pill ui-pill-warn";
  }

  return "ui-pill";
}

/* Matches */

/** A team's name in the matches list, with its logo on the side of the score; TBD and BYE get no logo. */
function MatchTeamName({ isWinner, side, team }: { isWinner: boolean; side: "a" | "b"; team: MatchTeam }) {
  if (!team.id) {
    return <span className={classNames("td-team", side === "a" && "td-team-a", isWinner && "is-winner")}>{team.name}</span>;
  }

  const logo = <TeamLogo logoUrl={team.logoUrl} name={team.name} size={20} />;

  return (
    <span className={classNames("td-team td-team-logo", side === "a" && "td-team-a", isWinner && "is-winner")}>
      {side === "b" ? logo : null}
      <span className="td-team-name">{team.name}</span>
      {side === "a" ? logo : null}
    </span>
  );
}

export function MatchesView({
  gamesBySeries,
  matches
}: {
  /** Links to the public games of each series; `null` while they load or when they couldn't be loaded. */
  gamesBySeries?: SeriesGamesById | null;
  matches: TournamentMatch[];
}) {
  const ordered = [...matches].sort((left, right) => Number(right.status === "live") - Number(left.status === "live"));

  return (
    <ul className="ui-card ui-card-flush td-matches">
      {ordered.map((match) => {
        const isDecided = match.status === "finished" && Boolean(match.winnerTeamId);
        const winnerA = isDecided && match.winnerTeamId === match.teamA.id;
        const winnerB = isDecided && match.winnerTeamId === match.teamB.id;
        const hasScore = match.status === "finished" || match.status === "live";

        return (
          <li className="td-match" key={match.id}>
            <span className="td-match-when ui-muted">
              {match.scheduledAt ? formatDateTime(match.scheduledAt) : "Not scheduled"}
              <span>
                {match.groupName ?? match.roundName ?? `Round ${match.roundNumber || 1}`} · BO{match.bestOf}
              </span>
              <SeriesGameLinks games={gamesBySeries?.get(match.id.toLowerCase())} />
            </span>
            <span className="td-match-teams">
              <MatchTeamName isWinner={winnerA} side="a" team={match.teamA} />
              <span className="td-score">{hasScore ? `${match.scoreA} : ${match.scoreB}` : "vs"}</span>
              <MatchTeamName isWinner={winnerB} side="b" team={match.teamB} />
            </span>
            <span className={matchPill(match.status)}>{titleCase(match.status)}</span>
          </li>
        );
      })}
    </ul>
  );
}

/* Standings */

export function StandingsView({ groups, standings }: { groups: PublicTournamentGroup[]; standings: GroupStanding[] }) {
  const ordered = [...groups].sort((left, right) => left.displayOrder - right.displayOrder);

  return (
    <div className="ui-stack">
      <div className="td-groups">
        {ordered.map((group) => {
          const rows = standings
            .filter((standing) => standing.groupId === group.groupId)
            .sort((left, right) => left.rank - right.rank);

          return (
            <section className="ui-card ui-card-flush" key={group.groupId}>
              <h3 className="td-group-title">{group.groupName}</h3>
              {rows.length > 0 ? (
                <div className="ui-table-wrap">
                  <table className="ui-table">
                    <thead>
                      <tr>
                        <th className="ui-num">#</th>
                        <th>Team</th>
                        <th className="ui-num" title="Wins-losses-draws">W-L-D</th>
                        <th className="ui-num">Games</th>
                        <th className="ui-num">Pts</th>
                      </tr>
                    </thead>
                    <tbody>
                      {rows.map((row) => (
                        <tr key={row.teamId}>
                          <td className="ui-num ui-muted">{row.rank}</td>
                          <td><strong>{row.teamName}</strong></td>
                          <td className="ui-num">{row.matchWins}-{row.matchLosses}-{row.matchDraws}</td>
                          <td className="ui-num">
                            {row.gameWins}-{row.gameLosses}
                            <span className="ui-muted"> ({row.gameDiff > 0 ? `+${row.gameDiff}` : row.gameDiff})</span>
                          </td>
                          <td className="ui-num"><strong>{row.points}</strong></td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : (
                <ul className="ui-list">
                  {group.teams.length === 0 ? (
                    <li className="ui-muted">No teams assigned yet.</li>
                  ) : (
                    group.teams.map((team) => (
                      <li key={team.id}>
                        <span>{team.name}</span>
                        {team.seedNumber ? <span className="ui-muted">Seed {team.seedNumber}</span> : null}
                      </li>
                    ))
                  )}
                </ul>
              )}
            </section>
          );
        })}
      </div>
      <p className="ui-muted">
        Win 3 points, draw 1, loss 0. Ties are broken by points, match wins, game difference, then game wins.
      </p>
    </div>
  );
}

/* Bracket */

/** A bracket slot's team: logo and name, linked to the team's stats page when it has one. TBD, BYE and sources stay text. */
function BracketTeam({ slot }: { slot: BracketSlot }) {
  if (!slot.teamName) {
    return <span className="td-bteam-name">{slot.label}</span>;
  }

  const content = (
    <>
      <TeamLogo logoUrl={slot.logoUrl} name={slot.teamName} size={18} />
      <span className="td-bteam-name">{slot.teamName}</span>
    </>
  );
  const href = teamPagePath(slot.teamSlug);

  return href ? (
    <Link className="td-bteam" href={href} title={`${slot.teamName} stats`}>
      {content}
    </Link>
  ) : (
    <span className="td-bteam">{content}</span>
  );
}

export function BracketView({ bracket }: { bracket: TournamentBracket }) {
  return (
    <div aria-label="Bracket" className="td-bracket" role="list">
      {bracket.rounds.map((round) => (
        <section className="td-round" key={round.roundNumber} role="listitem">
          <h3 className="ui-label">{round.roundName ?? `Round ${round.roundNumber}`}</h3>
          <div className="td-round-matches">
            {round.matches.map((match) => (
              <article className="td-bmatch" key={match.matchId}>
                {match.slots.slice(0, 2).map((slot, index) => {
                  const isWinner = match.status === "finished" && Boolean(match.winnerTeamId) && slot.teamId === match.winnerTeamId;
                  const score = index === 0 ? match.scoreA : match.scoreB;

                  return (
                    <div className={classNames("td-bslot", isWinner && "is-winner", !slot.teamName && "is-tbd")} key={slot.slotNumber}>
                      <span className="td-bslot-team">
                        {slot.seedNumber ? <span className="ui-muted td-seed">{slot.seedNumber}</span> : null}
                        <BracketTeam slot={slot} />
                      </span>
                      <span className="td-bscore">{match.status === "finished" || match.status === "live" ? score : ""}</span>
                    </div>
                  );
                })}
                <span className="td-bmeta ui-muted">
                  BO{match.bestOf}
                  {match.status === "live" ? <span className="ui-pill ui-pill-accent">Live</span> : null}
                </span>
              </article>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
