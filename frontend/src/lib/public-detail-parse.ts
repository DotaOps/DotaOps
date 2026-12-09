import type {
  DetailHero,
  DetailHeroRef,
  DetailPlayerRef,
  DetailPositionRecord,
  DetailRecord,
  DetailScopeCounts,
  DetailTeamRef,
  DetailTournamentEntry,
  HeroDetail,
  HeroDetailPlayer,
  HeroDetailRow,
  HeroDetailTeam,
  PlayerDetail,
  PlayerDetailHero,
  PlayerDetailRow,
  PlayerDetailTeam,
  TeamDetail,
  TeamDetailBan,
  TeamDetailHero,
  TeamDetailPlayer,
  TeamDetailRow
} from "./public-detail-data";

/**
 * Turns the detail endpoints' `data` into typed pages (docs/reference/public-analytics-api.md §15–19). Pure and without value
 * imports, so it is unit-tested directly. A value of the wrong type becomes `null` (never 0), a list of the wrong type
 * an empty list, and list entries keep the API's order. Throws only when the answer is not a page of that kind at all.
 */

type Json = Record<string, unknown>;

function isRecord(value: unknown): value is Json {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function num(value: unknown) {
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : null;
  }

  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }

  return null;
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() !== "" ? value : null;
}

/** Ids are compared with the URL's lower-cased uuids. */
function id(value: unknown) {
  return text(value)?.trim().toLowerCase() ?? null;
}

function bool(value: unknown) {
  return typeof value === "boolean" ? value : null;
}

function records(value: unknown) {
  return Array.isArray(value) ? value.filter(isRecord) : [];
}

function invalidResponse(kind: string): never {
  throw new Error(`The ${kind} response was not in the expected format.`);
}

export function mapDetailHeroRef(value: unknown): DetailHeroRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const mapped = {
    dotaHeroId: num(value.dotaHeroId),
    iconUrl: text(value.iconUrl),
    id: id(value.id),
    imageUrl: text(value.imageUrl),
    name: text(value.name),
    slug: text(value.slug)
  };

  return mapped.id || mapped.name || mapped.dotaHeroId !== null ? mapped : null;
}

export function mapDetailPlayerRef(value: unknown): DetailPlayerRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const profileId = id(value.profileId);
  const name = text(value.name)?.trim() ?? null;
  return profileId || name ? { name, profileId } : null;
}

export function mapDetailTeamRef(value: unknown): DetailTeamRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const mapped = {
    id: id(value.id),
    logoUrl: text(value.logoUrl),
    name: text(value.name),
    slug: text(value.slug),
    tag: text(value.tag)
  };

  // An empty object (`"team": {}`) is no team.
  return mapped.id || mapped.name ? mapped : null;
}

function scope(value: unknown): DetailScopeCounts {
  const counts = isRecord(value) ? value : {};
  return { games: num(counts.games), gamesWithDraft: num(counts.gamesWithDraft) };
}

function record(value: Json): DetailRecord {
  return { games: num(value.games), losses: num(value.losses), winRate: num(value.winRate), wins: num(value.wins) };
}

function averages(value: Json) {
  return {
    avgAssists: num(value.avgAssists),
    avgDeaths: num(value.avgDeaths),
    avgDenies: num(value.avgDenies),
    avgGpm: num(value.avgGpm),
    avgHealing: num(value.avgHealing),
    avgHeroDamage: num(value.avgHeroDamage),
    avgKills: num(value.avgKills),
    avgLastHits: num(value.avgLastHits),
    avgLevel: num(value.avgLevel),
    avgNetWorth: num(value.avgNetWorth),
    avgTowerDamage: num(value.avgTowerDamage),
    avgXpm: num(value.avgXpm),
    kda: num(value.kda)
  };
}

function heroRow(value: unknown): HeroDetailRow | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    ...averages(value),
    ...record(value),
    banRate: num(value.banRate),
    bans: num(value.bans),
    contestRate: num(value.contestRate),
    direGames: num(value.direGames),
    direWinRate: num(value.direWinRate),
    pickRate: num(value.pickRate),
    radiantGames: num(value.radiantGames),
    radiantWinRate: num(value.radiantWinRate)
  };
}

function playerRow(value: unknown): PlayerDetailRow | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    ...averages(value),
    ...record(value),
    mostPlayedPosition: num(value.mostPlayedPosition),
    // The table row names its team in flat fields.
    team: mapDetailTeamRef({
      id: value.teamId,
      logoUrl: value.teamLogoUrl,
      name: value.teamName,
      slug: value.teamSlug
    })
  };
}

function teamRow(value: unknown): TeamDetailRow | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    ...record(value),
    avgAssists: num(value.avgAssists),
    avgDeaths: num(value.avgDeaths),
    avgDenies: num(value.avgDenies),
    avgDurationLossesSeconds: num(value.avgDurationLossesSeconds),
    avgDurationSeconds: num(value.avgDurationSeconds),
    avgDurationWinsSeconds: num(value.avgDurationWinsSeconds),
    avgGpm: num(value.avgGpm),
    avgKills: num(value.avgKills),
    avgLastHits: num(value.avgLastHits),
    avgXpm: num(value.avgXpm),
    series: num(value.series),
    seriesLosses: num(value.seriesLosses),
    seriesWins: num(value.seriesWins)
  };
}

/** Positions 1–5 by number; an entry without a whole-number position is dropped. */
function positions(value: unknown): DetailPositionRecord[] {
  return records(value)
    .flatMap((entry) => {
      const position = num(entry.position);

      if (position === null || !Number.isInteger(position)) {
        return [];
      }

      return [{ ...record(entry), avgGpm: num(entry.avgGpm), avgXpm: num(entry.avgXpm), kda: num(entry.kda), position }];
    })
    .sort((left, right) => left.position - right.position);
}

function heroInfo(value: unknown): DetailHero | null {
  const ref = mapDetailHeroRef(value);

  if (!ref || !isRecord(value)) {
    return null;
  }

  return {
    ...ref,
    attackType: text(value.attackType),
    primaryAttr: text(value.primaryAttr)?.trim().toLowerCase() ?? null,
    roles: Array.isArray(value.roles)
      ? value.roles.flatMap((role) => {
          const name = text(role)?.trim();
          return name ? [name] : [];
        })
      : []
  };
}

export function mapHeroDetail(value: unknown): HeroDetail {
  if (!isRecord(value)) {
    invalidResponse("hero");
  }

  const hero = heroInfo(value.hero);

  if (!hero) {
    invalidResponse("hero");
  }

  return {
    hero,
    players: records(value.players).map(
      (entry): HeroDetailPlayer => ({
        ...record(entry),
        avgGpm: num(entry.avgGpm),
        avgXpm: num(entry.avgXpm),
        kda: num(entry.kda),
        player: mapDetailPlayerRef(entry.player),
        team: mapDetailTeamRef(entry.team)
      })
    ),
    positions: positions(value.positions),
    row: heroRow(value.row),
    scope: scope(value.scope),
    teams: records(value.teams).map(
      (entry): HeroDetailTeam => ({
        bans: num(entry.bans),
        losses: num(entry.losses),
        picks: num(entry.picks),
        team: mapDetailTeamRef(entry.team),
        winRate: num(entry.winRate),
        wins: num(entry.wins)
      })
    ),
    unassignedGames: num(value.unassignedGames)
  };
}

/** The page's public tournaments; an entry without an id or a title is left out. */
function tournaments(value: unknown): DetailTournamentEntry[] {
  return records(value).flatMap((entry): DetailTournamentEntry[] => {
    const tournamentId = id(entry.id);
    const title = text(entry.title);

    if (!tournamentId || !title) {
      return [];
    }

    return [
      {
        id: tournamentId,
        role: text(entry.role),
        seedNumber: num(entry.seedNumber),
        slug: text(entry.slug),
        startsAt: text(entry.startsAt),
        status: text(entry.status),
        team: mapDetailTeamRef(entry.team),
        title
      }
    ];
  });
}

export function mapPlayerDetail(value: unknown): PlayerDetail {
  if (!isRecord(value)) {
    invalidResponse("player");
  }

  const player = mapDetailPlayerRef(value.player);

  if (!player) {
    invalidResponse("player");
  }

  return {
    bio: text(value.bio)?.trim() ?? null,
    heroes: records(value.heroes).map(
      (entry): PlayerDetailHero => ({
        ...record(entry),
        avgGpm: num(entry.avgGpm),
        avgXpm: num(entry.avgXpm),
        hero: mapDetailHeroRef(entry.hero),
        kda: num(entry.kda)
      })
    ),
    noTeamGames: num(value.noTeamGames),
    player,
    positions: positions(value.positions),
    row: playerRow(value.row),
    scope: scope(value.scope),
    teams: records(value.teams).map(
      (entry): PlayerDetailTeam => ({
        ...record(entry),
        firstPlayedAt: text(entry.firstPlayedAt),
        lastPlayedAt: text(entry.lastPlayedAt),
        team: mapDetailTeamRef(entry.team)
      })
    ),
    tournaments: tournaments(value.tournaments),
    unassignedGames: num(value.unassignedGames)
  };
}

function teamHero(entry: Json): TeamDetailHero {
  return { ...record(entry), hero: mapDetailHeroRef(entry.hero) };
}

export function mapTeamDetail(value: unknown): TeamDetail {
  if (!isRecord(value)) {
    invalidResponse("team");
  }

  const team = mapDetailTeamRef(value.team);

  if (!team) {
    invalidResponse("team");
  }

  return {
    heroes: records(value.heroes).map(teamHero),
    opponentBans: records(value.opponentBans).map(
      (entry): TeamDetailBan => ({ bans: num(entry.bans), hero: mapDetailHeroRef(entry.hero) })
    ),
    opponentPicks: records(value.opponentPicks).map(teamHero),
    players: records(value.players).map(
      (entry): TeamDetailPlayer => ({
        ...record(entry),
        firstPlayedAt: text(entry.firstPlayedAt),
        inLatestLineup: bool(entry.inLatestLineup),
        kda: num(entry.kda),
        lastPlayedAt: text(entry.lastPlayedAt),
        mostPlayedPosition: num(entry.mostPlayedPosition),
        player: mapDetailPlayerRef(entry.player)
      })
    ),
    row: teamRow(value.row),
    scope: scope(value.scope),
    team,
    tournaments: tournaments(value.tournaments)
  };
}
