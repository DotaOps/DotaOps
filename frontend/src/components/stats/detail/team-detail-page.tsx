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
  PlayerName,
  StatGroups,
  singleGroup,
  type DetailColumn
} from "@/components/stats/detail/detail-parts";
import { useDetailFilters, useDetailResource, useDetailUrl } from "@/components/stats/detail/use-detail-page";
import { TeamLogo } from "@/components/stats/team-logo";
import { EmptyState } from "@/components/ui/ui";
import {
  getTeamDetail,
  type DetailTeamRef,
  type TeamDetail,
  type TeamDetailBan,
  type TeamDetailHero,
  type TeamDetailPlayer
} from "@/lib/public-detail-data";
import {
  detailDate,
  formatCount,
  formatDecimal,
  formatRate,
  positionLabel,
  recordText,
  teamPlayerGroups,
  teamStatGroups
} from "@/lib/public-detail-model";
import { hasDetailScope, teamDetailApiPath, type DetailScope } from "@/lib/public-detail-scope";
import { SMALL_SAMPLE_GAMES, isSmallSample } from "@/lib/public-stats-table";

// HeroIcon's styles live with the analytics page, TeamLogo's with /stats.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";
import "@/components/stats/detail/detail.css";

/** Hero pools longer than this scroll inside their own area. */
const SCROLL_AFTER_ROWS = 12;

function TeamHeader({ scope, team }: Readonly<{ scope: DetailScope; team: DetailTeamRef }>) {
  const name = team.name ?? "Unknown team";

  return (
    <header className="dt-header">
      <DetailBackLink kind="team" scope={scope} />
      <div className="dt-identity">
        <span className="dt-team-logo">
          <TeamLogo logoUrl={team.logoUrl} name={name} size={64} />
        </span>
        <div className="dt-identity-text">
          <h1 className="ui-page-title dt-title">{name}</h1>
          {team.tag && team.tag !== team.name ? (
            <p className="dt-identity-facts">
              <span className="ui-pill">{team.tag}</span>
            </p>
          ) : null}
        </div>
      </div>
    </header>
  );
}

function playerColumns(scope: DetailScope): DetailColumn<TeamDetailPlayer>[] {
  return [
    { key: "player", kind: "name", label: "Player", render: (row) => <PlayerName player={row.player} scope={scope} /> },
    {
      hide: "xs",
      key: "position",
      kind: "number",
      label: "Pos",
      render: (row) =>
        row.mostPlayedPosition === null ? (
          "—"
        ) : (
          <abbr className="dt-abbr" title={positionLabel(row.mostPlayedPosition)}>
            {row.mostPlayedPosition}
          </abbr>
        ),
      title: "Most-played position"
    },
    { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
    { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
    { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" },
    { hide: "sm", key: "kda", kind: "number", label: "KDA", render: (row) => formatDecimal(row.kda) },
    { hide: "md", key: "first", kind: "number", label: "First", render: (row) => detailDate(row.firstPlayedAt), title: "First game for the team (UTC)" },
    { hide: "md", key: "last", kind: "number", label: "Last", render: (row) => detailDate(row.lastPlayedAt), title: "Latest game for the team (UTC)" }
  ];
}

function heroColumns(scope: DetailScope, gamesLabel: string, gamesTitle: string): DetailColumn<TeamDetailHero>[] {
  return [
    { key: "hero", kind: "name", label: "Hero", render: (row) => <HeroName hero={row.hero} scope={scope} /> },
    { key: "games", kind: "number", label: gamesLabel, render: (row) => formatCount(row.games), title: gamesTitle },
    { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "The team's wins and losses" },
    { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "The team's win rate" }
  ];
}

function banColumns(scope: DetailScope): DetailColumn<TeamDetailBan>[] {
  return [
    { key: "hero", kind: "name", label: "Hero", render: (row) => <HeroName hero={row.hero} scope={scope} /> },
    { key: "bans", kind: "number", label: "Bans", render: (row) => formatCount(row.bans), title: "Bans by the other side" }
  ];
}

function TeamBody({ detail, scope }: Readonly<{ detail: TeamDetail; scope: DetailScope }>) {
  const name = detail.team.name ?? "This team";
  const { row } = detail;
  const tournaments = <DetailTournaments entries={detail.tournaments} kind="team" name={name} scope={scope} />;

  if (!row) {
    // A registered team has a page before its first imported game (38. Javne strani).
    return (
      <>
        {hasDetailScope(scope) ? (
          <EmptyState
            detail="Only complete games count (all ten players imported). Pick another tournament or patch, or choose All games."
            title={`${name} has no complete games in this scope.`}
          />
        ) : (
          <EmptyState
            detail="Stats show up here once the team's tournament games are imported. Only complete games count (all ten players imported)."
            title={`${name} has no imported games yet.`}
          />
        )}
        {tournaments}
      </>
    );
  }

  const groups = teamPlayerGroups(detail.players);
  const hasEarlier = groups.some((group) => group.key === "earlier");

  return (
    <>
      <DetailSection
        description="Only complete games count (all ten players imported). Kills, deaths, assists, GPM, XPM, last hits and denies are team totals per game."
        id="overview"
        title="Overview"
      >
        <StatGroups dimmed={isSmallSample(row.games)} groups={teamStatGroups(row)} />
        {isSmallSample(row.games) ? (
          <p className="ui-muted dt-table-note">
            Fewer than {SMALL_SAMPLE_GAMES} games in this scope: a small sample, shown dimmed.
          </p>
        ) : null}
      </DetailSection>

      <DetailSection
        description={
          hasEarlier
            ? "Players as they played for the team in these games. The latest lineup played the team's latest game; earlier players did not. Rows under 5 games are dimmed."
            : "Players as they played for the team in these games. Rows under 5 games are dimmed."
        }
        id="players"
        title="Players"
      >
        {groups.length > 0 ? (
          <DetailTable
            caption={`Players of ${name}`}
            columns={playerColumns(scope)}
            groups={groups.map((group) => ({ key: group.key, rows: group.players, title: group.title }))}
            rowKey={(entry, index) => entry.player?.profileId ?? `player-${index}`}
            small={(entry) => isSmallSample(entry.games)}
          />
        ) : (
          <EmptyNote>No linked player in this scope.</EmptyNote>
        )}
      </DetailSection>

      <div className="dt-grid">
        <DetailSection
          count={detail.heroes.length > 0 ? `${formatCount(detail.heroes.length)} ${detail.heroes.length === 1 ? "hero" : "heroes"}` : null}
          description="Every hero the team played, most games first. Rows under 5 games are dimmed."
          id="heroes"
          title="Hero pool"
        >
          {detail.heroes.length > 0 ? (
            <DetailTable
              caption={`Hero pool of ${name}`}
              columns={heroColumns(scope, "Games", "The team's games with the hero")}
              groups={singleGroup(detail.heroes)}
              rowKey={(entry, index) => entry.hero?.id ?? `hero-${index}`}
              scroll={detail.heroes.length > SCROLL_AFTER_ROWS}
              small={(entry) => isSmallSample(entry.games)}
            />
          ) : (
            <EmptyNote>No hero in this scope.</EmptyNote>
          )}
        </DetailSection>

        <DetailSection
          description="The heroes the other side played and banned most against the team. Wins and losses are the team's."
          id="against"
          title="Against the team"
        >
          <h3 className="dt-mini-title">Most picked against</h3>
          {detail.opponentPicks.length > 0 ? (
            <DetailTable
              caption={`Heroes most picked against ${name}`}
              columns={heroColumns(scope, "Games", "Games the other side played the hero")}
              groups={singleGroup(detail.opponentPicks)}
              rowKey={(entry, index) => entry.hero?.id ?? `pick-${index}`}
              small={(entry) => isSmallSample(entry.games)}
            />
          ) : (
            <EmptyNote>No opponent heroes in this scope.</EmptyNote>
          )}
          <h3 className="dt-mini-title">Most banned against</h3>
          {detail.opponentBans.length > 0 ? (
            <DetailTable
              caption={`Heroes most banned against ${name}`}
              columns={banColumns(scope)}
              groups={singleGroup(detail.opponentBans)}
              rowKey={(entry, index) => entry.hero?.id ?? `ban-${index}`}
            />
          ) : (
            <EmptyNote>No bans against the team in this scope.</EmptyNote>
          )}
        </DetailSection>
      </div>

      {tournaments}
    </>
  );
}

/**
 * /stats/teams/[slug]: one team over its complete public tournament games, no login needed (public analytics plan
 * §5.4). Players are shown as they played; current membership is not public and is not used.
 */
export function TeamDetailPage({ initial, slug }: Readonly<{ initial: DetailInitial<TeamDetail>; slug: string }>) {
  const url = useDetailUrl();
  const resource = useDetailResource<TeamDetail>({
    initial: initial.detail,
    key: teamDetailApiPath(slug, url.scope),
    kind: "team",
    load: (signal) => getTeamDetail(slug, url.scope, signal)
  });
  const filters = useDetailFilters(initial.filters);

  return (
    <DetailFrame
      body={(detail) => <TeamBody detail={detail} scope={url.scope} />}
      counts={(detail) => detail.scope}
      filters={filters}
      games={(detail) => (
        <DetailGames
          filter={detail.team.id ? { teamId: detail.team.id } : null}
          initial={initial.games}
          kind="team"
          navigate={url.navigate}
          scope={url.scope}
          state={url.state}
        />
      )}
      header={(detail) => <TeamHeader scope={url.scope} team={detail.team} />}
      kind="team"
      resource={resource}
      url={url}
    />
  );
}
