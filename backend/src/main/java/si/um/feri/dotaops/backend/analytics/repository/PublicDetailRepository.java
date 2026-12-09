package si.um.feri.dotaops.backend.analytics.repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicHeroDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicHeroStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentEntry;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.repository.PublicStatsRepository.ScopedRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicStatsRepository.Sql;
import si.um.feri.dotaops.backend.tournament.domain.PublicTeamVisibility;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

/**
 * The public hero, player and team pages of the public analytics plan, phase 4 ({@code docs/reference/public-analytics-api.md}
 * sections 15-19). Every number comes from the same counted rows as the stats tables ({@link PublicStatsRepository}),
 * limited to the rows of the page's entity; the {@code row} of a page is the table's own row.
 */
@Repository
public class PublicDetailRepository {

    private static final String PLAYER_NAME = "coalesce(nullif(btrim(p.display_name), ''), p.nickname)";
    private static final String HERO_NAME = "coalesce(h.localized_name, h.name)";
    /** Name order of section 9: lower-cased, then as is, both by code point. */
    private static final String HERO_ORDER = "lower(" + HERO_NAME + ") collate \"C\", " + HERO_NAME + " collate \"C\"";
    private static final String PLAYER_ORDER =
            "lower(" + PLAYER_NAME + ") collate \"C\", " + PLAYER_NAME + " collate \"C\"";
    private static final String CONFIDENT = "c.position is not null and c." + PublicStatsRepository.CONFIDENT_POSITION;

    /** Games, wins, losses and win rate of the grouped counted rows {@code c}. */
    private static final String RECORD = """
              count(*)::integer as games,
              count(*) filter (where c.won)::integer as wins,
              count(*) filter (where not c.won)::integer as losses,
              round(100.0 * count(*) filter (where c.won) / nullif(count(*), 0), 2) as win_rate
            """;

    /** KDA and average GPM and XPM of the grouped counted rows {@code c}, as in the tables. */
    private static final String KDA_GPM_XPM = """
              , round((coalesce(sum(c.kills), 0) + coalesce(sum(c.assists), 0))::numeric
                / greatest(coalesce(sum(c.deaths), 0), 1), 2) as kda,
              round(avg(c.gold_per_min), 2) as avg_gpm,
              round(avg(c.xp_per_min), 2) as avg_xpm
            """;

    /** The hero columns read by {@link #mapHeroRef}, from {@code heroes h}. */
    private static final String HERO_COLUMNS = """
              h.id as hero_id, h.dota_hero_id, %s as hero_name, h.slug as hero_slug, h.icon_url, h.image_url
            """.formatted(HERO_NAME);

    /** The team columns read by {@link #mapTeamRef}, from {@code teams tm}. */
    private static final String TEAM_COLUMNS = """
              tm.id as team_id, tm.name as team_name, tm.tag as team_tag, """ + PublicTeamVisibility.slug("tm") + """
                   as team_slug,
              tm.logo_url as team_logo_url
            """;

    /** The side of a game a team played on, from its own rows {@code c} (section 9 of the API document). */
    private static final String SIDE = """
            case
              when bool_or(c.player_slot < 128) then 'RADIANT'
              when bool_or(c.player_slot >= 128) then 'DIRE'
            end""";

    private final JdbcTemplate jdbcTemplate;
    private final PublicStatsRepository publicStatsRepository;

    public PublicDetailRepository(JdbcTemplate jdbcTemplate, PublicStatsRepository publicStatsRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.publicStatsRepository = publicStatsRepository;
    }

    /** The hero with this slug, if it has a counted row or a draft row in a public game (any filters aside). */
    public Optional<PublicHeroDetail.Hero> findPublicHero(String slug) {
        List<PublicHeroDetail.Hero> heroes = jdbcTemplate.query("""
                select""" + " " + HERO_COLUMNS + """
                  , h.primary_attr, h.attack_type, h.roles
                from public.heroes h
                where h.slug = ?
                  and (
                    exists (select 1""" + " " + PublicStatsRepository.PUBLIC_ROWS + """
                      and mp.hero_id = h.id)
                    or exists (
                      select 1 from public.match_game_draft d
                      where d.hero_id = h.id
                        and exists (select 1""" + " " + PublicStatsRepository.PUBLIC_ROWS + """
                          and mg.id = d.match_game_id)
                    )
                  )
                order by h.dota_hero_id, h.id
                limit 1
                """, (resultSet, rowNumber) -> {
            HeroRef ref = mapHeroRef(resultSet);
            return new PublicHeroDetail.Hero(
                    ref.id(),
                    ref.dotaHeroId(),
                    ref.name(),
                    ref.slug(),
                    ref.iconUrl(),
                    ref.imageUrl(),
                    resultSet.getString("primary_attr"),
                    resultSet.getString("attack_type"),
                    strings(resultSet.getArray("roles")));
        }, slug);
        return heroes.stream().findFirst();
    }

    /**
     * The profile's public name, if it has a counted row (any filters aside) or is in the approved roster snapshot of
     * a public tournament (38. Javne strani).
     */
    public Optional<PlayerRef> findPublicPlayer(UUID profileId) {
        return jdbcTemplate.query("""
                select p.id,""" + " " + PLAYER_NAME + """
                 as name
                from public.profiles p
                where p.id = ?
                  and (
                    exists (select 1""" + " " + PublicStatsRepository.PUBLIC_ROWS + """
                      and mp.profile_id = p.id)
                    or exists (
                      select 1
                      from public.tournament_registration_members trm
                      join public.tournament_registrations tr on tr.id = trm.registration_id
                      join public.tournaments t on t.id = tr.tournament_id
                      where trm.profile_id = p.id
                        and tr.status = 'approved'
                        and""" + " " + PublicTournamentVisibility.sqlCondition("t") + """
                    )
                  )
                """, (resultSet, rowNumber) -> new PlayerRef(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("name")), profileId).stream().findFirst();
    }

    /**
     * The team with this slug, if it is not disbanded and has a counted row (any filters aside) or an approved
     * registration in a public tournament (38. Javne strani: a registered team has a page before its first game).
     */
    public Optional<TeamRef> findPublicTeam(String slug) {
        return jdbcTemplate.query("""
                select""" + " " + TEAM_COLUMNS + """
                from public.teams tm
                where tm.slug = ?
                  and""" + " " + PublicTeamVisibility.activeCondition("tm") + """
                  and (
                    exists (select 1""" + " " + PublicStatsRepository.PUBLIC_ROWS + """
                      and mp.team_id = tm.id)
                    or exists (
                      select 1
                      from public.tournament_registrations tr
                      join public.tournaments t on t.id = tr.tournament_id
                      where tr.team_id = tm.id
                        and tr.status = 'approved'
                        and""" + " " + PublicTournamentVisibility.sqlCondition("t") + """
                    )
                  )
                """, (resultSet, rowNumber) -> mapTeamRef(resultSet), slug).stream().findFirst();
    }

    /** The public tournaments the team has an approved registration in, newest first. */
    private List<PublicTournamentEntry> teamTournaments(UUID teamId) {
        return jdbcTemplate.query("""
                select t.id, t.slug, t.title, t.status::text as status, t.starts_at, tr.seed_number
                from public.tournament_registrations tr
                join public.tournaments t on t.id = tr.tournament_id
                where tr.team_id = ?
                  and tr.status = 'approved'
                  and""" + " " + PublicTournamentVisibility.sqlCondition("t") + """
                order by t.starts_at desc, t.id
                """, (resultSet, rowNumber) -> new PublicTournamentEntry(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("slug"),
                resultSet.getString("title"),
                resultSet.getString("status"),
                resultSet.getObject("starts_at", OffsetDateTime.class),
                (Integer) resultSet.getObject("seed_number"),
                null,
                null), teamId);
    }

    /** The public tournaments whose approved roster snapshot lists the player, with the team, newest first. */
    private List<PublicTournamentEntry> playerTournaments(UUID profileId) {
        return jdbcTemplate.query("""
                select t.id, t.slug, t.title, t.status::text as status, t.starts_at, trm.member_role::text as role,
                """ + TEAM_COLUMNS + """
                from public.tournament_registration_members trm
                join public.tournament_registrations tr on tr.id = trm.registration_id
                join public.tournaments t on t.id = tr.tournament_id
                join public.teams tm on tm.id = tr.team_id
                where trm.profile_id = ?
                  and tr.status = 'approved'
                  and""" + " " + PublicTournamentVisibility.sqlCondition("t") + """
                order by t.starts_at desc, t.id
                """, (resultSet, rowNumber) -> new PublicTournamentEntry(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("slug"),
                resultSet.getString("title"),
                resultSet.getString("status"),
                resultSet.getObject("starts_at", OffsetDateTime.class),
                null,
                mapTeamRef(resultSet),
                resultSet.getString("role")), profileId);
    }

    public PublicHeroDetail findHeroDetail(PublicHeroDetail.Hero hero, PublicStatsQuery query) {
        ScopedRow<PublicHeroStats> row = publicStatsRepository.findHeroRow(query, hero.id());

        List<PositionRow> positionRows = positions(query, "mp.hero_id = ?", hero.id());
        List<PublicHeroDetail.Position> positions = new ArrayList<>();
        int unassignedGames = 0;
        for (PositionRow position : positionRows) {
            if (position.position() == null) {
                unassignedGames = position.games();
            } else {
                positions.add(new PublicHeroDetail.Position(
                        position.position(),
                        position.games(),
                        position.wins(),
                        position.losses(),
                        position.winRate(),
                        position.kda(),
                        position.avgGpm(),
                        position.avgXpm()));
            }
        }

        return new PublicHeroDetail(
                hero,
                row.scope(),
                row.row(),
                List.copyOf(positions),
                unassignedGames,
                heroPlayers(query, hero.id()),
                heroTeams(query, hero.id()));
    }

    public PublicPlayerDetail findPlayerDetail(PlayerRef player, PublicStatsQuery query) {
        ScopedRow<PublicPlayerStats> row = publicStatsRepository.findPlayerRow(query, player.profileId());
        UUID profileId = player.profileId();

        Sql teams = new Sql();
        publicStatsRepository.appendCounted(teams, query, "mp.profile_id = ?", profileId);
        teams.append("""
                select""" + " " + TEAM_COLUMNS + ",\n" + RECORD + """
                  , min(c.played_at) as first_played_at,
                  max(c.played_at) as last_played_at
                from counted c
                join public.teams tm on tm.id = c.team_id
                group by tm.id
                order by last_played_at desc nulls last, lower(tm.name) collate "C", tm.name collate "C", tm.id
                """);
        List<PublicPlayerDetail.Team> teamRows = teams.query(jdbcTemplate, (resultSet, rowNumber) ->
                new PublicPlayerDetail.Team(
                        mapTeamRef(resultSet),
                        resultSet.getInt("games"),
                        resultSet.getInt("wins"),
                        resultSet.getInt("losses"),
                        resultSet.getBigDecimal("win_rate"),
                        resultSet.getObject("first_played_at", OffsetDateTime.class),
                        resultSet.getObject("last_played_at", OffsetDateTime.class)));

        Sql noTeam = new Sql();
        publicStatsRepository.appendCounted(noTeam, query, "mp.profile_id = ?", profileId);
        noTeam.append("select count(*)::integer as games from counted c where c.team_id is null\n");
        int noTeamGames = noTeam.query(jdbcTemplate, (resultSet, rowNumber) -> resultSet.getInt("games")).get(0);

        Sql heroes = new Sql();
        publicStatsRepository.appendCounted(heroes, query, "mp.profile_id = ?", profileId);
        heroes.append("""
                select""" + " " + HERO_COLUMNS + ",\n" + RECORD + KDA_GPM_XPM + """
                from counted c
                join public.heroes h on h.id = c.hero_id
                group by h.id
                order by games desc,""" + " " + HERO_ORDER + """
                  , h.id
                """);
        List<PublicPlayerDetail.Hero> heroRows = heroes.query(jdbcTemplate, (resultSet, rowNumber) ->
                new PublicPlayerDetail.Hero(
                        mapHeroRef(resultSet),
                        resultSet.getInt("games"),
                        resultSet.getInt("wins"),
                        resultSet.getInt("losses"),
                        resultSet.getBigDecimal("win_rate"),
                        resultSet.getBigDecimal("kda"),
                        resultSet.getBigDecimal("avg_gpm"),
                        resultSet.getBigDecimal("avg_xpm")));

        List<PublicPlayerDetail.Position> positions = new ArrayList<>();
        int unassignedGames = 0;
        for (PositionRow position : positions(query, "mp.profile_id = ?", profileId)) {
            if (position.position() == null) {
                unassignedGames = position.games();
            } else {
                positions.add(new PublicPlayerDetail.Position(
                        position.position(),
                        position.games(),
                        position.wins(),
                        position.losses(),
                        position.winRate()));
            }
        }

        String bio = jdbcTemplate.queryForObject(
                "select nullif(btrim(p.bio), '') from public.profiles p where p.id = ?", String.class, profileId);

        return new PublicPlayerDetail(
                player,
                bio,
                row.scope(),
                row.row(),
                teamRows,
                noTeamGames,
                heroRows,
                List.copyOf(positions),
                unassignedGames,
                playerTournaments(profileId));
    }

    /** {@code query} must carry the team as {@code teamId}, so the scope is the team's games. */
    public PublicTeamDetail findTeamDetail(TeamRef team, PublicStatsQuery query) {
        ScopedRow<PublicTeamStats> row = publicStatsRepository.findTeamRow(query, team.id());
        UUID teamId = team.id();

        List<PublicTeamDetail.Player> players = teamQuery(query, teamId, """
                , team_rows as (
                  select c.* from counted c
                  where c.team_id = ?
                )
                , latest_game as (
                  select tg.game_id
                  from team_games tg
                  join public.match_games g on g.id = tg.game_id
                  order by tg.played_at desc nulls last, g.dota_match_id::numeric desc nulls last, g.id
                  limit 1
                )
                , player_position as (
                  select distinct on (profile_id) profile_id, position
                  from (
                    select c.profile_id, c.position, count(*) as row_count
                    from team_rows c
                    where c.profile_id is not null and""" + " " + CONFIDENT + """
                    group by c.profile_id, c.position
                  ) per_position
                  order by profile_id, row_count desc, position asc
                )
                select
                  p.id as profile_id,""" + " " + PLAYER_NAME + " as name,\n" + RECORD + KDA_GPM_XPM + """
                  , pp.position::integer as most_played_position,
                  min(c.played_at) as first_played_at,
                  max(c.played_at) as last_played_at,
                  coalesce(bool_or(c.game_id = (select game_id from latest_game)), false) as in_latest_lineup
                from team_rows c
                join public.profiles p on p.id = c.profile_id
                left join player_position pp on pp.profile_id = c.profile_id
                group by p.id, pp.position
                order by in_latest_lineup desc, games desc,""" + " " + PLAYER_ORDER + """
                  , p.id
                """, List.of(teamId), (resultSet, rowNumber) -> new PublicTeamDetail.Player(
                new PlayerRef(resultSet.getObject("profile_id", UUID.class), resultSet.getString("name")),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getBigDecimal("kda"),
                (Integer) resultSet.getObject("most_played_position"),
                resultSet.getObject("first_played_at", OffsetDateTime.class),
                resultSet.getObject("last_played_at", OffsetDateTime.class),
                resultSet.getBoolean("in_latest_lineup")));

        List<PublicTeamDetail.Hero> heroes = teamQuery(query, teamId, """
                select""" + " " + HERO_COLUMNS + ",\n" + RECORD + """
                from counted c
                join public.heroes h on h.id = c.hero_id
                where c.team_id = ?
                group by h.id
                order by games desc,""" + " " + HERO_ORDER + """
                  , h.id
                """, List.of(teamId), this::mapTeamHero);

        // The other side's rows: wins and losses are the team's, so they come from the team's game result. The
        // team's result and side per game are window aggregates over counted, not a join back to team_games (#168).
        List<PublicTeamDetail.Hero> opponentPicks = teamQuery(query, teamId, """
                select""" + " " + HERO_COLUMNS + """
                  , count(*)::integer as games,
                  count(*) filter (where c.team_won)::integer as wins,
                  count(*) filter (where not c.team_won)::integer as losses,
                  round(100.0 * count(*) filter (where c.team_won) / nullif(count(*), 0), 2) as win_rate
                from (
                  select
                    rows_of_game.*,
                    bool_and(rows_of_game.won) filter (where rows_of_game.team_id = ?) over game as team_won,
                    bool_or(rows_of_game.player_slot < 128) filter (where rows_of_game.team_id = ?) over game
                      as team_radiant
                  from counted rows_of_game
                  window game as (partition by rows_of_game.game_id)
                ) c
                join public.heroes h on h.id = c.hero_id
                where (c.player_slot < 128) <> c.team_radiant
                group by h.id
                order by games desc,""" + " " + HERO_ORDER + """
                  , h.id
                limit 10
                """, List.of(teamId, teamId), this::mapTeamHero);

        List<PublicTeamDetail.Ban> opponentBans = teamQuery(query, teamId, """
                select""" + " " + HERO_COLUMNS + """
                  , count(*)::integer as bans
                from public.match_game_draft d
                join team_games tg on tg.game_id = d.match_game_id
                join public.heroes h on h.id = d.hero_id
                where not d.is_pick
                  and d.team_side <> tg.side
                group by h.id
                order by bans desc,""" + " " + HERO_ORDER + """
                  , h.id
                limit 10
                """, List.of(), (resultSet, rowNumber) -> new PublicTeamDetail.Ban(
                mapHeroRef(resultSet),
                resultSet.getInt("bans")));

        return new PublicTeamDetail(
                team,
                row.scope(),
                row.row(),
                players,
                heroes,
                opponentPicks,
                opponentBans,
                teamTournaments(teamId));
    }

    /**
     * Counted rows of the team's complete games in scope (all ten player rows, as the teams table) and
     * {@code team_games}, one row per such game with the team's result and side; then {@code body} with its
     * parameters.
     *
     * <p>The lineup check is part of {@code counted}, one index lookup per row, so the bodies read the team's games
     * from {@code counted} alone. Joining {@code counted} back to a CTE of games was planned as a nested loop over
     * {@code counted}, because the planner takes both CTEs for a row or two, and grew with the square of the games
     * (#168, docs/reference/query-budget.md).
     */
    private <T> List<T> teamQuery(
            PublicStatsQuery query,
            UUID teamId,
            String body,
            List<Object> bodyParameters,
            RowMapper<T> mapper
    ) {
        Sql sql = new Sql();
        publicStatsRepository.appendCounted(sql, query,
                "mg.id in (select team_lineup.match_game_id from public.match_players team_lineup"
                        + " where team_lineup.team_id = ?)"
                        + " and (select count(*) from public.match_players lineup where lineup.match_game_id = mg.id)"
                        + " = " + TeamGameFact.FULL_LINEUP,
                teamId);
        sql.append("""
                , team_games as materialized (
                  select
                    c.game_id,
                    bool_and(c.won) as won,
                    max(c.played_at) as played_at,
                """ + SIDE + " as side\n" + """
                  from counted c
                  where c.team_id = ?
                  group by c.game_id
                )
                """, teamId);
        sql.append(body, bodyParameters.toArray());
        return sql.query(jdbcTemplate, mapper);
    }

    /** The ten players with most games on the hero; each with the team of most of those rows. */
    private List<PublicHeroDetail.Player> heroPlayers(PublicStatsQuery query, UUID heroId) {
        Sql sql = new Sql();
        publicStatsRepository.appendCounted(sql, query, "mp.hero_id = ?", heroId);
        sql.append("""
                , per_player as (
                  select c.profile_id,""" + "\n" + RECORD + KDA_GPM_XPM + """
                  from counted c
                  where c.profile_id is not null
                  group by c.profile_id
                )
                , player_team as (
                  select distinct on (profile_id) profile_id, team_id
                  from (
                    select profile_id, team_id, count(*) as row_count, max(played_at) as latest
                    from counted
                    where profile_id is not null and team_id is not null
                    group by profile_id, team_id
                  ) per_team
                  order by profile_id, row_count desc, latest desc nulls last, team_id
                )
                select
                  pp.*,""" + " " + PLAYER_NAME + " as name,\n" + TEAM_COLUMNS + """
                from per_player pp
                join public.profiles p on p.id = pp.profile_id
                left join player_team pt on pt.profile_id = pp.profile_id
                left join public.teams tm on tm.id = pt.team_id
                order by pp.games desc, pp.win_rate desc nulls last,""" + " " + PLAYER_ORDER + """
                  , pp.profile_id
                limit 10
                """);
        return sql.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicHeroDetail.Player(
                new PlayerRef(resultSet.getObject("profile_id", UUID.class), resultSet.getString("name")),
                resultSet.getObject("team_id") == null ? null : mapTeamRef(resultSet),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getBigDecimal("kda"),
                resultSet.getBigDecimal("avg_gpm"),
                resultSet.getBigDecimal("avg_xpm")));
    }

    /**
     * The ten teams with most picks plus bans of the hero. A ban counts for the team whose own rows in that game are
     * on the banning side, so the counted rows are those of the games where the hero was played or banned.
     */
    private List<PublicHeroDetail.Team> heroTeams(PublicStatsQuery query, UUID heroId) {
        Sql sql = new Sql();
        publicStatsRepository.appendCounted(sql, query, """
                mp.hero_id = ? or exists (
                      select 1 from public.match_game_draft hero_ban
                      where hero_ban.match_game_id = mg.id and hero_ban.hero_id = ? and not hero_ban.is_pick
                    )""", heroId, heroId);
        sql.append("""
                , team_sides as (
                  select c.team_id, c.game_id,""" + " " + SIDE + """
                 as side
                  from counted c
                  where c.team_id is not null
                  group by c.team_id, c.game_id
                )
                , picks as (
                  select c.team_id,""" + "\n" + RECORD + """
                  from counted c
                  where c.hero_id = ? and c.team_id is not null
                  group by c.team_id
                )
                , bans as (
                  select ts.team_id, count(*)::integer as bans
                  from public.match_game_draft d
                  join team_sides ts on ts.game_id = d.match_game_id and ts.side = d.team_side
                  where d.hero_id = ? and not d.is_pick
                  group by ts.team_id
                )
                select""" + " " + TEAM_COLUMNS + """
                  , coalesce(pk.games, 0) as picks,
                  coalesce(pk.wins, 0) as wins,
                  coalesce(pk.losses, 0) as losses,
                  pk.win_rate,
                  coalesce(b.bans, 0) as bans
                from (select team_id from picks union select team_id from bans) ids
                join public.teams tm on tm.id = ids.team_id
                left join picks pk on pk.team_id = ids.team_id
                left join bans b on b.team_id = ids.team_id
                order by coalesce(pk.games, 0) + coalesce(b.bans, 0) desc, coalesce(pk.games, 0) desc,
                  lower(tm.name) collate "C", tm.name collate "C", tm.id
                limit 10
                """, heroId, heroId);
        return sql.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicHeroDetail.Team(
                mapTeamRef(resultSet),
                resultSet.getInt("picks"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getInt("bans")));
    }

    /**
     * The entity's rows by confident position, ascending; the row with a null position counts the rows without one
     * ({@code unassignedGames}).
     */
    private List<PositionRow> positions(PublicStatsQuery query, String condition, UUID id) {
        Sql sql = new Sql();
        publicStatsRepository.appendCounted(sql, query, condition, id);
        sql.append("""
                select
                  case when""" + " " + CONFIDENT + """
                 then c.position end as position,
                """ + RECORD + KDA_GPM_XPM + """
                from counted c
                group by 1
                order by 1 nulls last
                """);
        return sql.query(jdbcTemplate, (resultSet, rowNumber) -> new PositionRow(
                (Integer) resultSet.getObject("position"),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getBigDecimal("kda"),
                resultSet.getBigDecimal("avg_gpm"),
                resultSet.getBigDecimal("avg_xpm")));
    }

    private PublicTeamDetail.Hero mapTeamHero(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PublicTeamDetail.Hero(
                mapHeroRef(resultSet),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"));
    }

    private static HeroRef mapHeroRef(ResultSet resultSet) throws SQLException {
        return new HeroRef(
                resultSet.getObject("hero_id", UUID.class),
                (Integer) resultSet.getObject("dota_hero_id"),
                resultSet.getString("hero_name"),
                resultSet.getString("hero_slug"),
                resultSet.getString("icon_url"),
                resultSet.getString("image_url"));
    }

    private static TeamRef mapTeamRef(ResultSet resultSet) throws SQLException {
        return new TeamRef(
                resultSet.getObject("team_id", UUID.class),
                resultSet.getString("team_name"),
                resultSet.getString("team_tag"),
                resultSet.getString("team_slug"),
                resultSet.getString("team_logo_url"));
    }

    private static List<String> strings(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object values = array.getArray();
        return values instanceof String[] strings ? List.copyOf(Arrays.asList(strings)) : List.of();
    }

    private record PositionRow(
            Integer position,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm
    ) {
    }
}
