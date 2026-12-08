"use client";

import { DetailBackLink, DetailFrame } from "@/components/stats/detail/detail-frame";
import { DetailGames } from "@/components/stats/detail/detail-games";
import { DetailTournaments } from "@/components/stats/detail/detail-tournaments";
import type { DetailInitial } from "@/components/stats/detail/detail-load";
import {
  DetailSection,
  DetailTable,
  EmptyNote,
  HeroName,
  StatGroups,
  TeamName,
  singleGroup,
  type DetailColumn
} from "@/components/stats/detail/detail-parts";
import { useDetailFilters, useDetailResource, useDetailUrl } from "@/components/stats/detail/use-detail-page";
import { EmptyState, initials } from "@/components/ui/ui";
import {
  getPlayerDetail,
  type PlayerDetail,
  type PlayerDetailHero,
  type PlayerDetailTeam
} from "@/lib/public-detail-data";
import {
  detailDate,
  detailPositionRows,
  formatCount,
  formatDecimal,
  formatRate,
  playerStatGroups,
  recordText,
  type DetailPositionRow
} from "@/lib/public-detail-model";
import { hasDetailScope, playerDetailApiPath, type DetailScope } from "@/lib/public-detail-scope";
import { SMALL_SAMPLE_GAMES, isSmallSample } from "@/lib/public-stats-table";

// HeroIcon's styles live with the analytics page, TeamLogo's with /stats.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";
import "@/components/stats/detail/detail.css";

/** Hero pools longer than this scroll inside their own area. */
const SCROLL_AFTER_ROWS = 12;

function PlayerHeader({ detail, scope }: Readonly<{ detail: PlayerDetail; scope: DetailScope }>) {
  const name = detail.player.name ?? "Unnamed player";
  const team = detail.row?.team ?? null;

  return (
    <header className="dt-header">
      <DetailBackLink kind="player" scope={scope} />
      <div className="dt-identity">
        <span aria-hidden="true" className="dt-avatar">
          {initials(name)}
        </span>
        <div className="dt-identity-text">
          <h1 className="ui-page-title dt-title">{name}</h1>
          {team ? (
            <p className="dt-identity-facts">
              <span className="dt-identity-team">
                Played most for <TeamName scope={scope} size={18} team={team} />
              </span>
            </p>
          ) : null}
        </div>
      </div>
      {detail.bio ? <p className="dt-bio">{detail.bio}</p> : null}
    </header>
  );
}

function teamColumns(scope: DetailScope): DetailColumn<PlayerDetailTeam>[] {
  return [
    { key: "team", kind: "name", label: "Team", render: (row) => <TeamName scope={scope} team={row.team} /> },
    { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
    { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
    { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" },
    { hide: "md", key: "first", kind: "number", label: "First", render: (row) => detailDate(row.firstPlayedAt), title: "First game for the team (UTC)" },
    { hide: "xs", key: "last", kind: "number", label: "Last", render: (row) => detailDate(row.lastPlayedAt), title: "Latest game for the team (UTC)" }
  ];
}

const POSITION_COLUMNS: readonly DetailColumn<DetailPositionRow>[] = [
  { key: "position", kind: "name", label: "Position", render: (row) => row.label },
  { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
  { hide: "xs", key: "share", kind: "number", label: "Share", render: (row) => formatRate(row.share), title: "Share of the player's games" },
  { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
  { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" }
];

function heroColumns(scope: DetailScope): DetailColumn<PlayerDetailHero>[] {
  return [
    { key: "hero", kind: "name", label: "Hero", render: (row) => <HeroName hero={row.hero} scope={scope} /> },
    { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
    { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
    { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" },
    { hide: "xs", key: "kda", kind: "number", label: "KDA", render: (row) => formatDecimal(row.kda) },
    { hide: "md", key: "avgGpm", kind: "number", label: "GPM", render: (row) => formatDecimal(row.avgGpm), title: "Average gold per minute" },
    { hide: "md", key: "avgXpm", kind: "number", label: "XPM", render: (row) => formatDecimal(row.avgXpm), title: "Average experience per minute" }
  ];
}

function PlayerBody({ detail, scope }: Readonly<{ detail: PlayerDetail; scope: DetailScope }>) {
  const name = detail.player.name ?? "This player";
  const { row } = detail;
  const tournaments = <DetailTournaments entries={detail.tournaments} kind="player" name={name} scope={scope} />;

  if (!row) {
    // A player on a registered roster has a page before their first imported game (38. Javne strani).
    return (
      <>
        {hasDetailScope(scope) ? (
          <EmptyState detail="Pick another tournament or patch, or choose All games." title={`${name} has no games in this scope.`} />
        ) : (
          <EmptyState
            detail="Stats show up here once the player's tournament games are imported."
            title={`${name} has no imported games yet.`}
          />
        )}
        {tournaments}
      </>
    );
  }

  const positions = detailPositionRows(detail.positions, row.games, detail.unassignedGames);
  const unassigned = detail.unassignedGames ?? 0;
  const noTeam = detail.noTeamGames ?? 0;

  return (
    <>
      <DetailSection id="overview" title="Overview">
        <StatGroups dimmed={isSmallSample(row.games)} groups={playerStatGroups(row)} />
        {isSmallSample(row.games) ? (
          <p className="ui-muted dt-table-note">
            Fewer than {SMALL_SAMPLE_GAMES} games in this scope: a small sample, shown dimmed.
          </p>
        ) : null}
      </DetailSection>

      <div className="dt-grid">
        <DetailSection
          description="Every team the player played for, latest first, as played in these games."
          id="teams"
          title="Teams"
        >
          {detail.teams.length > 0 ? (
            <DetailTable
              caption={`Teams of ${name}`}
              columns={teamColumns(scope)}
              groups={singleGroup(detail.teams)}
              rowKey={(entry, index) => entry.team?.id ?? `team-${index}`}
              small={(entry) => isSmallSample(entry.games)}
            />
          ) : (
            <EmptyNote>No game in this scope has a team.</EmptyNote>
          )}
          {noTeam > 0 ? (
            <p className="ui-muted dt-table-note">
              {formatCount(noTeam)} {noTeam === 1 ? "game was" : "games were"} played without a team.
            </p>
          ) : null}
        </DetailSection>

        <DetailSection description="Positions at high or medium confidence." id="positions" title="Positions">
          {positions.length > 0 ? (
            <DetailTable
              caption={`Positions of ${name}`}
              columns={POSITION_COLUMNS}
              groups={singleGroup(positions)}
              rowKey={(entry) => String(entry.position)}
              small={(entry) => isSmallSample(entry.games)}
            />
          ) : (
            <EmptyNote>No game in this scope has a confident position.</EmptyNote>
          )}
          {unassigned > 0 ? (
            <p className="ui-muted dt-table-note">
              {formatCount(unassigned)} {unassigned === 1 ? "game has" : "games have"} no confident position and{" "}
              {unassigned === 1 ? "is" : "are"} not in this table.
            </p>
          ) : null}
        </DetailSection>
      </div>

      <DetailSection
        count={detail.heroes.length > 0 ? `${formatCount(detail.heroes.length)} ${detail.heroes.length === 1 ? "hero" : "heroes"}` : null}
        description="Every hero the player played, most games first. Rows under 5 games are dimmed."
        id="heroes"
        title="Hero pool"
      >
        {detail.heroes.length > 0 ? (
          <DetailTable
            caption={`Hero pool of ${name}`}
            columns={heroColumns(scope)}
            groups={singleGroup(detail.heroes)}
            rowKey={(entry, index) => entry.hero?.id ?? `hero-${index}`}
            scroll={detail.heroes.length > SCROLL_AFTER_ROWS}
            small={(entry) => isSmallSample(entry.games)}
          />
        ) : (
          <EmptyNote>No hero in this scope.</EmptyNote>
        )}
      </DetailSection>

      {tournaments}
    </>
  );
}

/**
 * /stats/players/[profileId]: one player's public tournament games, no login needed (public analytics plan §5.4). Only
 * the public name of the profile is shown.
 */
export function PlayerDetailPage({
  initial,
  profileId
}: Readonly<{ initial: DetailInitial<PlayerDetail>; profileId: string }>) {
  const url = useDetailUrl();
  const resource = useDetailResource<PlayerDetail>({
    initial: initial.detail,
    key: playerDetailApiPath(profileId, url.scope),
    kind: "player",
    load: (signal) => getPlayerDetail(profileId, url.scope, signal)
  });
  const filters = useDetailFilters(initial.filters);

  return (
    <DetailFrame
      body={(detail) => <PlayerBody detail={detail} scope={url.scope} />}
      counts={(detail) => detail.scope}
      filters={filters}
      games={() => (
        <DetailGames
          filter={{ profileId }}
          initial={initial.games}
          kind="player"
          navigate={url.navigate}
          scope={url.scope}
          state={url.state}
        />
      )}
      header={(detail) => <PlayerHeader detail={detail} scope={url.scope} />}
      kind="player"
      resource={resource}
      url={url}
    />
  );
}
