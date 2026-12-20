import Link from "next/link";

import { TournamentTeamLink } from "@/components/tournaments/tournament-team-link";
import { rowNavigation } from "@/components/ui/row-navigation";
import { TeamLogo } from "@/components/stats/team-logo";
import { SeriesGameLinks, type SeriesGamesById } from "@/components/tournaments/series-game-links";
import { publicSeriesPath } from "@/lib/public-series-format";
import { playerPagePath, teamPagePath } from "@/lib/public-stats-paths";
import {
  rosterBadge,
  splitRoster,
  teamCardSubtitle,
  type PublicRosterMember,
  type PublicTournamentTeam
} from "@/lib/public-tournament-teams";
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
function MatchTeamName({ isWinner, side, team }: Readonly<{ isWinner: boolean; side: "a" | "b"; team: MatchTeam }>) {
  if (!team.id) {
    return <span className={classNames("td-team", side === "a" && "td-team-a", isWinner && "is-winner")}>{team.name}</span>;
  }

  const logo = <TeamLogo logoUrl={team.logoUrl} name={team.name} size={20} />;

  return (
    <span className={classNames("td-team td-team-logo", side === "a" && "td-team-a", isWinner && "is-winner")}>
      {side === "b" ? logo : null}
      <TournamentTeamLink teamId={team.id} slug={team.slug} className="td-team-name td-team-link">
        {team.name}
      </TournamentTeamLink>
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
  matches,
  limit = matches.length
}: Readonly<{
  /** Links to the public games of each series; `null` while they load or when they couldn't be loaded. */
  gamesBySeries?: SeriesGamesById | null;
  limit?: number;
  matches: TournamentMatch[];
}>) {
  const ordered = [...matches].sort((left, right) => Number(right.status === "live") - Number(left.status === "live"));

  return (
    <ul className="ui-card ui-card-flush td-matches">
      {ordered.slice(0, limit).map((match) => {
        const isDecided = match.status === "finished" && Boolean(match.winnerTeamId);
        const winnerA = isDecided && match.winnerTeamId === match.teamA.id;
        const winnerB = isDecided && match.winnerTeamId === match.teamB.id;
        const bye = isDecided && (!match.teamA.id || !match.teamB.id);
        const hasScore = match.status === "finished" || match.status === "live";
        const when = match.scheduledAt ? formatDateTime(match.scheduledAt) : null;
        const score = hasScore ? `${match.scoreA} : ${match.scoreB}` : "vs";

        return (
          <li {...rowNavigation} className="td-match" key={match.id}>
            <div className="td-match-when ui-muted">
              {bye ? "Automatic advance" : when}
              {hasSeriesPage(match, [match.teamA.id, match.teamB.id]) ? (
                <Link
                  className="td-series-link"
                  data-row-link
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
            </div>
            <span className="td-match-teams">
              <MatchTeamName isWinner={winnerA} side="a" team={match.teamA} />
              <span className="td-score">{bye ? "BYE" : score}</span>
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

export function StandingsView({
  advanceCount = 0,
  playoffTeams,
  groups,
  standings,
  teamSlugs
}: Readonly<{
  advanceCount?: number;
  playoffTeams?: ReadonlySet<string>;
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
                        <tr {...rowNavigation} key={row.teamId}>
                          <td className="ui-num ui-muted">{row.rank}</td>
                          <td>
                            <strong><TournamentTeamLink teamId={row.teamId} slug={teamSlugs?.get(row.teamId.toLowerCase())} rowLink>{row.teamName}</TournamentTeamLink></strong>
                            {playoffTeams?.has(row.teamId.toLowerCase()) && <span className="ui-label"> · Playoffs</span>}
                          {!playoffTeams && row.rank <= advanceCount && (
                            <span className="ui-label"> · {advanceCount === 1 ? "Winner" : "Qualified"}</span>
                          )}
                          </td>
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
                      <li {...rowNavigation} key={team.id}>
                        <span><TournamentTeamLink teamId={team.id} slug={team.slug} rowLink>{team.name}</TournamentTeamLink></span>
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
          Win 3 points, draw 1, loss 0. Ties are broken by match wins, game difference, game wins, then team name.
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

/** A roster player's name: a link to their player page, or text for a player without an account. */
function RosterName({ member }: Readonly<{ member: PublicRosterMember }>) {
  const href = playerPagePath(member.profileId);

  return href ? (
    <Link data-row-link className="td-roster-name" href={href} prefetch={false}>{member.name}</Link>
  ) : (
    <span className="td-roster-name" title="Player without an account">{member.name}</span>
  );
}

function rosterKey(member: PublicRosterMember, index: number) {
  return member.profileId ?? `${member.name}:${index}`;
}

/** The starters as rows, each with its role badge when the roster gives a role. */
function RosterList({ members }: Readonly<{ members: readonly PublicRosterMember[] }>) {
  return (
    <ul className="td-roster">
      {members.map((member, index) => {
        const badge = rosterBadge(member);

        return (
          <li {...rowNavigation} key={rosterKey(member, index)}>
            <RosterName member={member} />
            {badge ? <span className="td-role">{badge}</span> : null}
          </li>
        );
      })}
    </ul>
  );
}

/** Bench players and staff: a compact footer pinned to the card's bottom, so cards in a row keep their starters aligned. */
function BenchList({ members }: Readonly<{ members: readonly PublicRosterMember[] }>) {
  return (
    <div className="td-bench">
      <h4 className="td-bench-label">Bench</h4>
      <ul className="td-bench-list">
        {members.map((member, index) => {
          const badge = rosterBadge(member);

          return (
            <li {...rowNavigation} key={rosterKey(member, index)}>
              <RosterName member={member} />
              {badge ? <span className="td-bench-role">{badge}</span> : null}
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/**
 * The approved teams with the roster each registered for this tournament (its snapshot, not today's team). Team names
 * link to the team page (the whole card does, when there is one) and players to their player page; a disbanded team
 * and a player without an account stay text.
 */
export function TeamsView({ teams }: Readonly<{ teams: readonly PublicTournamentTeam[] }>) {
  return (
    <div className="td-team-cards">
      {teams.map((team) => {
        const href = teamPagePath(team.slug);
        const { bench, starters } = splitRoster(team.roster);
        const subtitle = teamCardSubtitle(team);

        return (
          <section aria-label={team.name} className={classNames("ui-card td-team-card", href && "is-linked")} key={team.id}>
            <header className="td-team-card-head">
              <span className="td-team-card-logo">
                <TeamLogo logoUrl={team.logoUrl} name={team.name} size={36} />
              </span>
              <div className="td-team-card-title">
                {href ? (
                  <Link className="td-team-card-name" href={href} prefetch={false}>{team.name}</Link>
                ) : (
                  <span className="td-team-card-name">{team.name}</span>
                )}
                {subtitle ? <span className="ui-muted">{subtitle}</span> : null}
              </div>
            </header>
            {team.roster.length === 0 ? (
              <p className="ui-muted td-roster-empty">No roster submitted.</p>
            ) : (
              <>
                {starters.length > 0 ? <RosterList members={starters} /> : null}
                {bench.length > 0 ? <BenchList members={bench} /> : null}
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
function BracketTeam({ slot }: Readonly<{ slot: BracketSlot }>) {
  if (!slot.teamName) {
    return <span className="td-bteam-name">{slot.label}</span>;
  }

  const content = (
    <>
      <TeamLogo logoUrl={slot.logoUrl} name={slot.teamName} size={18} />
      <span className="td-bteam-name">{slot.teamName}</span>
    </>
  );
  return <TournamentTeamLink teamId={slot.teamId} slug={slot.teamSlug} className="td-bteam">{content}</TournamentTeamLink>;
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
export function BracketMatchCard({ match, onMatch }: Readonly<{
  match: BracketMatch;
  onMatch?: (id: string) => void;
}>) {
  const bye = match.slots.some((slot) => slot.isBye);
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
            <span className="td-bscore">{!bye && (match.status === "finished" || match.status === "live") ? score : ""}</span>
          </div>
        );
      })}
      <span className="td-bmeta ui-muted">
        {bye ? "Automatic advance" : `BO${match.bestOf}`}
        {match.status === "live" ? <span className="ui-pill ui-pill-accent">Live</span> : null}
        {onMatch && !bye ? (
          <button type="button" data-row-link className="td-bseries" aria-label={`Manage ${bracketMatchLabel(match)}`}
            onClick={() => onMatch(match.matchId)}>
            Manage
          </button>
        ) : null}
        {!onMatch && !bye && match.slots.length >= 2 && hasSeriesPage(match, match.slots.slice(0, 2).map((slot) => slot.teamId)) ? (
          <Link data-row-link className="td-bseries" href={publicSeriesPath(match.matchId)} prefetch={false}>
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

export function GroupPlaces({ matches }: Readonly<{ matches: BracketMatch[] }>) {
  const upper = matches.findLast((match) => match.bracketSection !== "lower");
  const lower = matches.findLast((match) => match.bracketSection === "lower");
  const first = upper?.slots.find((slot) => slot.teamId && slot.teamId === upper.winnerTeamId);
  const second = lower
    ? lower.slots.find((slot) => slot.teamId && slot.teamId === lower.winnerTeamId)
    : upper?.slots.find((slot) => upper.winnerTeamId && slot.teamId && slot.teamId !== upper.winnerTeamId);

  return (
    <div className="ui-row ui-muted">
      <span>1st · <TournamentTeamLink teamId={upper?.winnerTeamId} slug={first?.teamSlug}>
        {first?.teamName ?? upper?.winnerTeamName ?? "TBD"}
      </TournamentTeamLink></span>
      <span>2nd · <TournamentTeamLink teamId={second?.teamId ?? lower?.winnerTeamId} slug={second?.teamSlug}>
        {second?.teamName ?? lower?.winnerTeamName ?? "TBD"}
      </TournamentTeamLink></span>
    </div>
  );
}

/**
 * The bracket as bracket pages draw it: the upper (or only) bracket on top, the lower bracket under it and the grand
 * final to their right, with lines from each match to the one its winner plays next (layout in bracket-layout.ts).
 */
export function BracketView({ bracket, label = "Bracket", onMatch }: Readonly<{
  bracket: Pick<TournamentBracket, "matches">;
  label?: string;
  onMatch?: (id: string) => void;
}>) {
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
            {...rowNavigation}
            className="td-bmatch"
            key={node.match.matchId}
            style={{ left: columnLeft(node.column), top: rowTop(node.row), width: COLUMN_WIDTH }}
          >
            <BracketMatchCard match={node.match} onMatch={onMatch} />
          </article>
        ))}
      </section>
    </div>
  );
}
