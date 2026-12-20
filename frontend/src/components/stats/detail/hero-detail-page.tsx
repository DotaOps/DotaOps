"use client";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { DetailBackLink, DetailFrame } from "@/components/stats/detail/detail-frame";
import { DetailGames } from "@/components/stats/detail/detail-games";
import type { DetailInitial } from "@/components/stats/detail/detail-load";
import {
  DetailSection,
  DetailTable,
  EmptyNote,
  PlayerName,
  StatGroups,
  TeamName,
  singleGroup,
  type DetailColumn
} from "@/components/stats/detail/detail-parts";
import { useDetailFilters, useDetailResource, useDetailUrl } from "@/components/stats/detail/use-detail-page";
import { EmptyState } from "@/components/ui/ui";
import { getHeroDetail, type DetailHero, type HeroDetail, type HeroDetailPlayer, type HeroDetailTeam } from "@/lib/public-detail-data";
import {
  detailPositionRows,
  formatCount,
  formatDecimal,
  formatRate,
  heroStatGroups,
  primaryAttrLabel,
  recordText,
  type DetailPositionRow
} from "@/lib/public-detail-model";
import { heroDetailApiPath, type DetailScope } from "@/lib/public-detail-scope";
import { SMALL_SAMPLE_GAMES, isSmallSample } from "@/lib/public-stats-table";

// HeroIcon's styles live with the analytics page, TeamLogo's with /stats.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";
import "@/components/stats/detail/detail.css";

function HeroHeader({ hero, scope }: Readonly<{ hero: DetailHero; scope: DetailScope }>) {
  const facts = [primaryAttrLabel(hero.primaryAttr), hero.attackType].filter((fact): fact is string => Boolean(fact));

  return (
    <header className="dt-header">
      <DetailBackLink kind="hero" scope={scope} />
      <div className="dt-identity">
        <span className="dt-portrait">
          {/* The bundled portrait first, then the API's picture (a portrait too), then the initials. */}
          <HeroIcon iconUrl={hero.imageUrl ?? hero.iconUrl} name={hero.name} size={72} />
        </span>
        <div className="dt-identity-text">
          <h1 className="ui-page-title dt-title">{hero.name ?? "Unknown hero"}</h1>
          {facts.length > 0 ? (
            <p className="dt-identity-facts">
              {facts.map((fact) => (
                <span key={fact}>{fact}</span>
              ))}
            </p>
          ) : null}
          {hero.roles.length > 0 ? (
            <ul aria-label="Roles" className="dt-roles">
              {hero.roles.map((role) => (
                <li className="ui-pill" key={role}>
                  {role}
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      </div>
    </header>
  );
}

const POSITION_COLUMNS: readonly DetailColumn<DetailPositionRow>[] = [
  { key: "position", kind: "name", label: "Position", render: (row) => row.label },
  { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
  { hide: "md", key: "share", kind: "number", label: "Share", render: (row) => formatRate(row.share), title: "Share of the hero's games" },
  { hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
  { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" },
  { hide: "xs", key: "kda", kind: "number", label: "KDA", render: (row) => formatDecimal(row.kda) },
  { hide: "sm", key: "avgGpm", kind: "number", label: "GPM", render: (row) => formatDecimal(row.avgGpm), title: "Average gold per minute" },
  { hide: "sm", key: "avgXpm", kind: "number", label: "XPM", render: (row) => formatDecimal(row.avgXpm), title: "Average experience per minute" }
];

function teamColumns(scope: DetailScope): DetailColumn<HeroDetailTeam>[] {
  const fewPicks = (row: HeroDetailTeam) => isSmallSample(row.picks);

  return [
    { key: "team", kind: "name", label: "Team", render: (row) => <TeamName scope={scope} team={row.team} /> },
    { key: "picks", kind: "number", label: "Picks", render: (row) => formatCount(row.picks), title: "The team's games on the hero" },
    { dim: fewPicks, hide: "sm", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses with the hero" },
    { dim: fewPicks, key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate with the hero" },
    { key: "bans", kind: "number", label: "Bans", render: (row) => formatCount(row.bans), title: "Bans of the hero by the team's side" }
  ];
}

function playerColumns(scope: DetailScope): DetailColumn<HeroDetailPlayer>[] {
  return [
    { key: "player", kind: "name", label: "Player", render: (row) => <PlayerName player={row.player} scope={scope} /> },
    {
      className: "dt-name-col-2",
      hide: "sm",
      key: "team",
      kind: "name",
      label: "Team",
      render: (row) => <TeamName scope={scope} team={row.team} />,
      title: "The team of most of the player's games on the hero"
    },
    { key: "games", kind: "number", label: "Games", render: (row) => formatCount(row.games) },
    { hide: "xs", key: "record", kind: "number", label: "W–L", render: (row) => recordText(row.wins, row.losses), title: "Wins and losses" },
    { key: "winRate", kind: "number", label: "Win %", render: (row) => formatRate(row.winRate), title: "Win rate" },
    { hide: "xs", key: "kda", kind: "number", label: "KDA", render: (row) => formatDecimal(row.kda) },
    { hide: "md", key: "avgGpm", kind: "number", label: "GPM", render: (row) => formatDecimal(row.avgGpm), title: "Average gold per minute" },
    { hide: "md", key: "avgXpm", kind: "number", label: "XPM", render: (row) => formatDecimal(row.avgXpm), title: "Average experience per minute" }
  ];
}

function smallSampleNote(games: number | null, name: string) {
  if (games === 0) {
    return `${name} was banned but not played in this scope.`;
  }

  return isSmallSample(games) ? `Fewer than ${SMALL_SAMPLE_GAMES} games in this scope: a small sample, shown dimmed.` : null;
}

function HeroBody({ detail, scope }: Readonly<{ detail: HeroDetail; scope: DetailScope }>) {
  const name = detail.hero.name ?? "This hero";
  const { row } = detail;

  if (!row) {
    return (
      <EmptyState
        detail="Pick another tournament or patch, or choose All games."
        title={`${name} has no games or bans in this scope.`}
      />
    );
  }

  const positions = detailPositionRows(detail.positions, row.games, detail.unassignedGames);
  const note = smallSampleNote(row.games, name);
  const unassigned = detail.unassignedGames ?? 0;

  return (
    <>
      <DetailSection id="overview" title="Overview">
        <StatGroups dimmed={isSmallSample(row.games)} groups={heroStatGroups(row, detail.scope)} />
        {note ? <p className="ui-muted dt-table-note">{note}</p> : null}
      </DetailSection>

      <div className="dt-grid">
        <DetailSection
          description="Positions at high or medium confidence. Rows under 5 games are dimmed."
          id="positions"
          title="By position"
        >
          {positions.length > 0 ? (
            <DetailTable
              caption={`${name} by position`}
              columns={POSITION_COLUMNS}
              groups={singleGroup(positions)}
              rowKey={(entry) => String(entry.position)}
              small={(entry) => isSmallSample(entry.games)}
            />
          ) : (
            <EmptyNote>No game on {name} has a confident position.</EmptyNote>
          )}
          {unassigned > 0 ? (
            <p className="ui-muted dt-table-note">
              {formatCount(unassigned)} {unassigned === 1 ? "game has" : "games have"} no confident position and{" "}
              {unassigned === 1 ? "is" : "are"} not in this table.
            </p>
          ) : null}
        </DetailSection>

        <DetailSection
          description="The ten teams that picked or banned the hero most. Picks are the team's games on the hero; bans are made by the team's side. Records under 5 picks are dimmed."
          id="teams"
          title="Picks and bans by team"
        >
          {detail.teams.length > 0 ? (
            <DetailTable
              caption={`Teams that picked or banned ${name}`}
              columns={teamColumns(scope)}
              groups={singleGroup(detail.teams)}
              rowKey={(entry, index) => entry.team?.id ?? `team-${index}`}
            />
          ) : (
            <EmptyNote>No team picked or banned {name} in this scope.</EmptyNote>
          )}
        </DetailSection>
      </div>

      <DetailSection
        description="The ten players with the most games on the hero. Only players with a linked profile are listed; the team is the one of most of their games on it."
        id="players"
        title="Players"
      >
        {detail.players.length > 0 ? (
          <DetailTable
            caption={`Players with the most games on ${name}`}
            columns={playerColumns(scope)}
            groups={singleGroup(detail.players)}
            rowKey={(entry, index) => entry.player?.profileId ?? `player-${index}`}
            small={(entry) => isSmallSample(entry.games)}
          />
        ) : (
          <EmptyNote>No linked player played {name} in this scope.</EmptyNote>
        )}
      </DetailSection>
    </>
  );
}

/**
 * /stats/heroes/[slug]: one hero over public tournament games, no login needed (public analytics plan §5.4). The
 * scope (tournament, patch, time range) and the games page live in the URL; changing them reloads the numbers and the
 * games in the browser.
 */
export function HeroDetailPage({ initial, slug }: Readonly<{ initial: DetailInitial<HeroDetail>; slug: string }>) {
  const url = useDetailUrl();
  const resource = useDetailResource<HeroDetail>({
    initial: initial.detail,
    key: heroDetailApiPath(slug, url.scope),
    kind: "hero",
    load: (signal) => getHeroDetail(slug, url.scope, signal)
  });
  const filters = useDetailFilters(initial.filters);

  return (
    <DetailFrame
      renderBody={(detail) => <HeroBody detail={detail} scope={url.scope} />}
      counts={(detail) => detail.scope}
      filters={filters}
      renderGames={(detail) => (
        <DetailGames
          filter={detail.hero.id ? { heroId: detail.hero.id } : null}
          initial={initial.games}
          kind="hero"
          navigate={url.navigate}
          scope={url.scope}
          state={url.state}
        />
      )}
      renderHeader={(detail) => <HeroHeader hero={detail.hero} scope={url.scope} />}
      kind="hero"
      resource={resource}
      url={url}
    />
  );
}
