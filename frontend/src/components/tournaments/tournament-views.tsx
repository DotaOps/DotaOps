import Link from "next/link";

import { TeamLogo } from "@/components/stats/team-logo";
import { SeriesGameLinks, type SeriesGamesById } from "@/components/tournaments/series-game-links";
import { publicSeriesPath } from "@/lib/public-series-format";
import { playerPagePath, teamPagePath } from "@/lib/public-stats-paths";
import { rosterRoleLabel, splitRoster, type PublicTournamentTeam } from "@/lib/public-tournament-teams";
import { layoutBracket } from "@/lib/bracket-layout";
import { matchRoundLabel, swissStandings } from "@/lib/tournament-stages";
import type { BracketMatch, BracketSlot, TournamentBracket } from "@/lib/tournament-bracket-data";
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

/**
 * A team's name in the matches list, with its logo on the side of the score; TBD and BYE get no logo. The name links
 * to the team page when the team has one (a disbanded team has no slug and stays text).
 */
function MatchTeamName({ isWinner, side, team }: { isWinner: boolean; side: "a" | "b"; team: MatchTeam }) {
  if (!team.id) {
    return <span className={classNames("td-team", side === "a" && "td-team-a", isWinner && "is-winner")}>{team.name}</span>;
  }

  const logo = <TeamLogo logoUrl={team.logoUrl} name={team.name} size={20} />;
  const href = teamPagePath(team.slug);

  return (
    <span className={classNames("td-team td-team-logo", side === "a" && "td-team-a", isWinner && "is-winner")}>
      {side === "b" ? logo : null}
      {href ? (
        <Link className="td-team-name td-team-link" href={href} prefetch={false}>{team.name}</Link>
      ) : (
        <span className="td-team-name">{team.name}</span>
      )}
      {side === "a" ? logo : null}
    </span>
  );
}

/** A series has a page once both of its teams are known; a cancelled series has none worth opening. */
function hasSeriesPage(match: { status: string }, teamIds: Array<string | null>) {
  return match.status !== "cancelled" && teamIds.every(Boolean);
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
              {hasSeriesPage(match, [match.teamA.id, match.teamB.id]) ? (
                <Link
                  className="td-series-link"
                  href={publicSeriesPath(match.id)}
                  prefetch={false}
                  title={`${match.teamA.name} vs ${match.teamB.name}: series overview`}
                >
                  {matchRoundLabel(match)} · BO{match.bestOf}
                </Link>
              ) : (
                <span>
                  {matchRoundLabel(match)} · BO{match.bestOf}
                </span>
              )}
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

/** A team's name, linked to its page when it has a slug (a disbanded team has none). */
function TeamNameLink({ name, slug }: { name: string; slug: string | null | undefined }) {
  const href = teamPagePath(slug);

  return href ? (
    <Link className="td-team-link" href={href} prefetch={false}>{name}</Link>
  ) : (
    <>{name}</>
  );
}

export function StandingsView({
  groups,
  standings,
  teamSlugs
}: Readonly<{
  groups: PublicTournamentGroup[];
  standings: GroupStanding[];
  /** Team id (lower case) to its page's slug; names stay text without it. */
  teamSlugs?: ReadonlyMap<string, string | null>;
}>) {
  const ordered = [...groups].sort((left, right) => left.displayOrder - right.displayOrder);

  return (
    <div className="ui-stack">
      <div className="td-groups">
        {ordered.map((group) => {
          const ranked = standings
            .filter((standing) => standing.groupId === group.groupId)
            .sort((left, right) => left.rank - right.rank);
          const rows = group.format === "swiss" ? swissStandings(ranked) : ranked;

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
                          <td><strong><TeamNameLink name={row.teamName} slug={teamSlugs?.get(row.teamId.toLowerCase())} /></strong></td>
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
                        <span><TeamNameLink name={team.name} slug={team.slug} /></span>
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
      {ordered.some((group) => group.format !== "swiss") ? (
        <p className="ui-muted">
          Win 3 points, draw 1, loss 0. Ties are broken by points, match wins, game difference, then game wins.
        </p>
      ) : null}
      {ordered.some((group) => group.format === "swiss") ? (
        <p className="ui-muted">
          A Swiss stage ranks by series won, then fewest series lost. Ties are broken by game difference, then game wins.
        </p>
      ) : null}
    </div>
  );
}

/* Teams */

function RosterList({ members }: Readonly<{ members: PublicTournamentTeam["roster"] }>) {
  return (
    <ul className="td-roster">
      {members.map((member, index) => {
        const href = playerPagePath(member.profileId);
        const role = rosterRoleLabel(member.role);

        return (
          <li key={member.profileId ?? `${member.name}:${index}`}>
            {href ? (
              <Link className="td-roster-name" href={href} prefetch={false}>{member.name}</Link>
            ) : (
              <span className="td-roster-name" title="Player without an account">{member.name}</span>
            )}
            {role ? <span className="ui-muted">{role}</span> : null}
          </li>
        );
      })}
    </ul>
  );
}

/**
 * The approved teams with the roster each registered for this tournament (its snapshot, not today's team). Team names
 * link to the team page and players to their player page; a disbanded team and a player without an account stay text.
 */
export function TeamsView({ teams }: Readonly<{ teams: readonly PublicTournamentTeam[] }>) {
  return (
    <div className="td-team-cards">
      {teams.map((team) => {
        const href = teamPagePath(team.slug);
        const { bench, starters } = splitRoster(team.roster);

        return (
          <section aria-label={team.name} className="ui-card td-team-card" key={team.id}>
            <header className="td-team-card-head">
              <TeamLogo logoUrl={team.logoUrl} name={team.name} size={32} />
              <div className="td-team-card-title">
                {href ? (
                  <Link className="td-team-card-name" href={href} prefetch={false}>{team.name}</Link>
                ) : (
                  <span className="td-team-card-name">{team.name}</span>
                )}
                {team.tag || team.seedNumber ? (
                  <span className="ui-muted">
                    {[team.tag, team.seedNumber ? `Seed ${team.seedNumber}` : null].filter(Boolean).join(" · ")}
                  </span>
                ) : null}
              </div>
            </header>
            {team.roster.length === 0 ? (
              <p className="ui-muted td-roster-empty">No roster submitted.</p>
            ) : (
              <>
                <RosterList members={starters} />
                {bench.length > 0 ? (
                  <>
                    <h4 className="ui-label td-roster-bench">Bench</h4>
                    <RosterList members={bench} />
                  </>
                ) : null}
              </>
            )}
          </section>
        );
      })}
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

/* Bracket geometry, in pixels; the card heights are fixed in tournaments.css (.td-bracket-canvas). */
const COLUMN_WIDTH = 220;
const COLUMN_GAP = 40;
const SLOT_HEIGHT = 36;
const CARD_HEIGHT = 2 * SLOT_HEIGHT + 26;
const ROW_GAP = 18;
const ROW_HEIGHT = CARD_HEIGHT + ROW_GAP;
const HEADER_HEIGHT = 30;

function columnLeft(column: number) {
  return column * (COLUMN_WIDTH + COLUMN_GAP);
}

function rowTop(row: number) {
  return HEADER_HEIGHT + row * ROW_HEIGHT;
}

/** A match's two teams, scores and best-of, as one bracket card shows them; Swiss rounds reuse it. */
export function BracketMatchCard({ match }: Readonly<{ match: BracketMatch }>) {
  return (
    <>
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
        {hasSeriesPage(match, match.slots.slice(0, 2).map((slot) => slot.teamId)) && match.slots.length >= 2 ? (
          <Link className="td-bseries" href={publicSeriesPath(match.matchId)} prefetch={false}>
            Series
          </Link>
        ) : null}
      </span>
    </>
  );
}

function bracketMatchLabel(match: BracketMatch) {
  const round = match.roundName ?? `Round ${match.roundNumber}`;
  const teams = match.slots.slice(0, 2).map((slot) => slot.label).join(" vs ");
  return `${round}: ${teams}`;
}

/**
 * The bracket as bracket pages draw it: the upper (or only) bracket on top, the lower bracket under it and the grand
 * final to their right, with lines from each match to the one its winner plays next (layout in bracket-layout.ts).
 */
export function BracketView({ bracket, label = "Bracket" }: Readonly<{ bracket: Pick<TournamentBracket, "matches">; label?: string }>) {
  const layout = layoutBracket(bracket.matches);
  const nodes = new Map(layout.nodes.map((node) => [node.match.matchId, node]));
  const width = Math.max(COLUMN_WIDTH, columnLeft(layout.columns - 1) + COLUMN_WIDTH);
  const height = rowTop(layout.rows) - ROW_GAP;
  const lines = layout.edges.flatMap((edge) => {
    const from = nodes.get(edge.from);
    const to = nodes.get(edge.to);
    if (!from || !to) {
      return [];
    }

    const startX = columnLeft(from.column) + COLUMN_WIDTH;
    const startY = rowTop(from.row) + SLOT_HEIGHT;
    const endX = columnLeft(to.column);
    const endY = rowTop(to.row) + SLOT_HEIGHT / 2 + edge.slotIndex * SLOT_HEIGHT;
    const bendX = endX - COLUMN_GAP / 2;

    return [{ d: `M ${startX} ${startY} H ${bendX} V ${endY} H ${endX}`, key: `${edge.from}:${edge.to}:${edge.slotIndex}` }];
  });

  return (
    <div className="td-bracket">
      <section aria-label={label} className="td-bracket-canvas" style={{ height, width }}>
        <svg aria-hidden="true" className="td-bracket-lines" height={height} width={width}>
          {lines.map((line) => (
            <path d={line.d} key={line.key} />
          ))}
        </svg>
        {layout.headers.map((header) => (
          <h3
            className="ui-label td-bracket-header"
            key={`${header.column}:${header.row}`}
            style={{ left: columnLeft(header.column), top: rowTop(header.row) - HEADER_HEIGHT, width: COLUMN_WIDTH }}
          >
            {header.label}
          </h3>
        ))}
        {layout.nodes.map((node) => (
          <article
            aria-label={bracketMatchLabel(node.match)}
            className="td-bmatch"
            key={node.match.matchId}
            style={{ left: columnLeft(node.column), top: rowTop(node.row), width: COLUMN_WIDTH }}
          >
            <BracketMatchCard match={node.match} />
          </article>
        ))}
      </section>
    </div>
  );
}
