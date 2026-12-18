import Link from "next/link";

import { ScrollMotion } from "@/components/home/scroll-motion";
import { PublicFooter } from "@/components/public/public-footer";
import { PublicHeader } from "@/components/public/public-header";
import { QuietImage } from "@/components/public/quiet-image";
import type { PublicHomepageData } from "@/lib/homepage-data";
import { featuredTournamentCard } from "@/lib/homepage-featured";
import { dealRows, heroTiles, wallRows, type HomeHeroTile } from "@/lib/homepage-mosaic";
import { homepagePreviewCards } from "@/lib/homepage-preview";
import { formatStatsValue } from "@/lib/public-stats-table";
import { tournamentReferenceTime } from "@/lib/tournament-phase";

import "@/components/public/public.css";
import "./home.css";

// The wall behind the headline. Its tiles are small (a portrait is 256 pixels wide), so it takes this many rows and
// tiles to cover the first screen at any width; home.css hides the tiles a narrow screen does not need.
const WALL_ROWS = 18;
const WALL_ROW_TILES = 20;
// The wall shows the most played heroes only, so the first screen loads this many portraits at most.
const WALL_HEROES = 60;
// Each row starts this many heroes after the row above: more than a row holds, so neighbouring rows share no hero.
const WALL_ROW_STEP = 23;
// The mosaic: every hero, in rows that slide by themselves. A row narrower than the page cannot loop: 8 tiles are
// wider than the mosaic at any screen width (home.css sizes both).
const MOSAIC_ROWS = 4;
const MOSAIC_MIN_ROW_TILES = 8;
// A row's loop takes this long per tile, times the row's pace, so no two neighbouring rows move alike.
const MOSAIC_SECONDS_PER_TILE = 5.5;
const MOSAIC_ROW_PACE = [1, 1.28, 0.98, 1.14];

function plural(count: number, one: string, many: string) {
  return `${formatStatsValue(count, "count")} ${count === 1 ? one : many}`;
}

/** The line under the headline: what the numbers on this page are counted from. */
function seasonLine(games: number | null, tournaments: number) {
  const gamesText = games !== null && games > 0 ? plural(games, "game", "games") : null;
  const tournamentsText = tournaments > 0 ? plural(tournaments, "tournament", "tournaments") : null;

  return gamesText && tournamentsText ? `${gamesText} from ${tournamentsText}` : (gamesText ?? tournamentsText);
}

/** A section's title. It fades in when it scrolls into view (data-scroll-fade, see scroll-motion.tsx). */
function SectionTitle({ big, id, small }: Readonly<{ big: string; id: string; small: string }>) {
  return (
    <h2 className="lp-title" data-scroll-fade id={id}>
      <span className="lp-title-small">{small}</span> <span className="lp-title-big">{big}</span>
    </h2>
  );
}

/** A hero of the mosaic. `copy` marks the second set of a sliding row, which the keyboard skips. */
function MosaicTile({ copy = false, tile }: Readonly<{ copy?: boolean; tile: HomeHeroTile }>) {
  const body = (
    <>
      <QuietImage className="lp-tile-image" height={144} src={tile.imageUrl} width={256} />
      <span className="lp-tile-caption">
        <strong>{tile.name}</strong>
        {tile.games ? <span>{tile.games}</span> : null}
      </span>
    </>
  );

  return (
    <li className="lp-tile">
      {tile.href ? (
        <Link href={tile.href} tabIndex={copy ? -1 : undefined}>
          {body}
        </Link>
      ) : (
        <span>{body}</span>
      )}
    </li>
  );
}

type TournamentCard = ReturnType<typeof featuredTournamentCard>;
type PreviewCard = ReturnType<typeof homepagePreviewCards>[number];

/** The portraits behind the headline. */
function HeroWall({ wall }: Readonly<{ wall: HomeHeroTile[][] }>) {
  if (wall.length === 0) {
    return null;
  }

  return (
    <div aria-hidden="true" className="lp-wall">
      <div className="lp-wall-tilt">
        <div className="lp-wall-drift" data-scroll-y="5">
          {wall.map((row, rowIndex) => (
            <div className="lp-wall-row" data-scroll-boost key={`${rowIndex}-${row[0].key}`}>
              {[0, 1].map((set) => (
                <span className="lp-wall-set" key={set}>
                  {row.map((tile) => (
                    <span className="lp-wall-tile" key={tile.key}>
                      <QuietImage height={144} src={tile.imageUrl} width={256} />
                    </span>
                  ))}
                </span>
              ))}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function LatestTournaments({ tiles, tournaments }: Readonly<{ tiles: HomeHeroTile[]; tournaments: TournamentCard[] }>) {
  if (tournaments.length === 0) {
    return null;
  }

  return (
    <div className="lp-latest">
      <div className="lp-latest-head">
        <h2>Latest tournaments</h2>
        <Link href="/turnirji">View all</Link>
      </div>
      <ul className="lp-cards">
        {tournaments.map((card, index) => {
          // A tournament without a photo borrows a hero portrait, dimmed, so the row is never a blank box.
          const portrait = tiles.length > 0 ? tiles[(index * 5 + 3) % tiles.length].imageUrl : null;

          return (
            <li key={card.id}>
              <Link className="lp-card" href={card.href}>
                <span className="lp-card-picture">
                  {card.imageUrl ? (
                    <QuietImage
                      fill
                      sizes="(max-width: 760px) 100vw, (max-width: 1100px) 50vw, 33vw"
                      src={card.imageUrl}
                    />
                  ) : (
                    <QuietImage className="lp-card-portrait" height={144} src={portrait} width={256} />
                  )}
                </span>
                <span className="lp-card-text">
                  {card.phase === "live" || card.phase === "registration" ? (
                    <span className="lp-card-state">{card.statusLabel}</span>
                  ) : null}
                  <span className="lp-card-date">{card.stats[0].value}</span>
                  <strong className="lp-card-title">{card.title}</strong>
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** The platform's numbers in one row, ending with the team that has won the most. */
function Figures({
  durationCard,
  homepageData,
  teamCard
}: Readonly<{ durationCard: PreviewCard; homepageData: PublicHomepageData; teamCard: PreviewCard }>) {
  const games = homepageData.analyzedMatchesCount;
  const figures = [
    games !== null && games > 0 ? { href: "/stats?tab=matches", label: "Games analyzed", value: formatStatsValue(games, "count") } : null,
    homepageData.publicTournamentCount > 0
      ? { href: "/turnirji", label: "Public tournaments", value: formatStatsValue(homepageData.publicTournamentCount, "count") }
      : null,
    durationCard.note === null ? { href: "/stats?tab=matches", label: "Average game", value: durationCard.title } : null
  ].filter((figure) => figure !== null);
  const topTeam = teamCard.note === null ? homepageData.topTeams[0] : null;
  const topTeamSeries = teamCard.stats.find((stat) => stat.label === "Series")?.value ?? null;

  if (figures.length === 0 && !topTeam) {
    return null;
  }

  return (
    <dl className="lp-figures">
      {figures.map((figure) => (
        <div key={figure.label}>
          <dt>{figure.label}</dt>
          <dd><Link href={figure.href}>{figure.value}</Link></dd>
        </div>
      ))}
      {topTeam ? (
        <div>
          <dt>Most wins{topTeamSeries ? `, ${topTeamSeries} in series` : ""}</dt>
          <dd className="lp-figure-team">
            <QuietImage height={40} src={topTeam.logoUrl} width={40} />
            {teamCard.href ? <Link href={teamCard.href}>{teamCard.title}</Link> : teamCard.title}
          </dd>
        </div>
      ) : null}
    </dl>
  );
}

/** One row of the mosaic. A moving row holds its heroes twice and loops. */
function MosaicRow({ moves, row, rowIndex }: Readonly<{ moves: boolean; row: HomeHeroTile[]; rowIndex: number }>) {
  const pace = MOSAIC_ROW_PACE[rowIndex % MOSAIC_ROW_PACE.length];
  const seconds = Math.round(row.length * MOSAIC_SECONDS_PER_TILE * pace);
  // Every second row slides to the right (home.css), so its copy enters from the left.
  const slidesRight = rowIndex % 2 === 1;
  // The same heroes again, next to the first set: the row slides by one set and starts over.
  const copy = moves ? (
    <ul aria-hidden="true" className="lp-mosaic-set lp-mosaic-copy">
      {row.map((tile) => (
        <MosaicTile copy key={tile.key} tile={tile} />
      ))}
    </ul>
  ) : null;

  return (
    <div className="lp-mosaic-row" style={moves ? { animationDuration: `${seconds}s` } : undefined}>
      {slidesRight ? copy : null}
      <ul className="lp-mosaic-set">
        {row.map((tile) => (
          <MosaicTile key={tile.key} tile={tile} />
        ))}
      </ul>
      {slidesRight ? null : copy}
    </div>
  );
}

function HeroMosaic({
  games,
  heroCard,
  tiles
}: Readonly<{ games: number | null; heroCard: PreviewCard; tiles: HomeHeroTile[] }>) {
  const mosaic = dealRows(tiles, MOSAIC_ROWS, MOSAIC_MIN_ROW_TILES);

  if (mosaic.length === 0) {
    return null;
  }

  // Too few heroes for a row that loops: the one short row stands still.
  const mosaicMoves = mosaic[0].length >= MOSAIC_MIN_ROW_TILES;
  const topHeroGames = heroCard.stats.find((stat) => stat.label === "Games")?.value ?? null;

  return (
    <section aria-labelledby="lp-heroes-title" className="lp-section lp-heroes">
      <SectionTitle big="picked?" id="lp-heroes-title" small="Who gets" />
      <span aria-hidden="true" className="pb-rule" />
      <p className="lp-lead">
        {topHeroGames && games !== null
          ? `${heroCard.title} was picked in ${topHeroGames} of ${formatStatsValue(games, "count")} games, more than any other hero. `
          : null}
        Pick, ban and win rates for every hero, filtered by tournament, patch or team.
      </p>
      <Link className="pb-button" href="/stats?tab=heroes">
        View all heroes
      </Link>
      <div className={mosaicMoves ? "lp-mosaic is-moving" : "lp-mosaic"}>
        {mosaic.map((row, rowIndex) => (
          <MosaicRow key={row[0].key} moves={mosaicMoves} row={row} rowIndex={rowIndex} />
        ))}
      </div>
    </section>
  );
}

function ClosingBanner({
  isAuthenticated,
  teams
}: Readonly<{ isAuthenticated: boolean; teams: PublicHomepageData["topTeams"] }>) {
  const crests = teams.filter((team) => team.logoUrl);

  return (
    <section aria-labelledby="lp-team-title" className="lp-closing" data-scroll-scene>
      <div className="lp-closing-copy">
        <SectionTitle big="your team" id="lp-team-title" small="Bring" />
        <span aria-hidden="true" className="pb-rule" />
        <p className="lp-lead">
          Create a team, invite your players and register for tournaments. Import your own matches to get the
          numbers for your players and your team.
        </p>
        <Link className="pb-button" href={isAuthenticated ? "/dashboard" : "/register"}>
          {isAuthenticated ? "Open dashboard" : "Create account"}
        </Link>
      </div>
      {crests.length > 0 ? (
        <div aria-hidden="true" className="lp-crests" data-scroll-y="-6">
          {crests.map((team) => (
            <span className="lp-crest" key={team.teamId ?? team.slug ?? team.logoUrl}>
              <QuietImage height={120} src={team.logoUrl} width={120} />
            </span>
          ))}
        </div>
      ) : null}
    </section>
  );
}

export function PublicHomepage({
  avatarUrl = null,
  displayName = "Profile",
  homepageData,
  isAuthenticated = false
}: Readonly<{
  avatarUrl?: string | null;
  displayName?: string;
  homepageData: PublicHomepageData;
  isAuthenticated?: boolean;
}>) {
  const games = homepageData.analyzedMatchesCount;
  const tiles = heroTiles(homepageData.heroesByGames);
  const wall = wallRows(tiles.slice(0, WALL_HEROES), WALL_ROWS, WALL_ROW_TILES, WALL_ROW_STEP);
  const referenceTime = tournamentReferenceTime();
  const tournaments = homepageData.featuredTournaments.map((tournament) =>
    featuredTournamentCard(tournament, referenceTime)
  );
  const [heroCard, teamCard, durationCard] = homepagePreviewCards({
    analyzedGames: games,
    averageGameSeconds: homepageData.averageDurationSeconds,
    topHero: homepageData.heroesByGames[0] ?? null,
    topTeam: homepageData.topTeams[0] ?? null
  });
  const season = seasonLine(games, homepageData.publicTournamentCount);
  const account = isAuthenticated ? { avatarUrl, displayName } : null;

  return (
    <div className="pb-page lp-page">
      <ScrollMotion />
      <PublicHeader account={account} current="home" overlay />

      <main>
        <section className="lp-hero" data-scroll-scene="top">
          <HeroWall wall={wall} />

          <div className="lp-hero-copy">
            <h1>
              <span>DOTA 2 TOURNAMENTS</span> <span>&amp; ANALYTICS</span>
            </h1>
            {season ? <p className="lp-hero-source">{season}</p> : null}
            <span aria-hidden="true" className="pb-rule" />
            <Link className="pb-button" href="/stats">
              Explore the stats
            </Link>
          </div>

          <LatestTournaments tiles={tiles} tournaments={tournaments} />
        </section>

        <section aria-labelledby="lp-games-title" className="lp-section lp-games">
          <SectionTitle big="minute by minute" id="lp-games-title" small="Every game," />
          <span aria-hidden="true" className="pb-rule" />
          <p className="lp-lead">
            Each game has its own page with the draft, gold and experience curves, every kill and teamfight, and
            a win probability line from the first minute to the last. The hero, team and player tables add them up
            across all public tournaments.
          </p>
          <Figures durationCard={durationCard} homepageData={homepageData} teamCard={teamCard} />
          <Link className="pb-button" href="/stats?tab=matches">
            Browse the matches
          </Link>
        </section>

        <HeroMosaic games={games} heroCard={heroCard} tiles={tiles} />

        <ClosingBanner isAuthenticated={isAuthenticated} teams={homepageData.topTeams} />
      </main>

      <PublicFooter isAuthenticated={isAuthenticated} />
    </div>
  );
}
