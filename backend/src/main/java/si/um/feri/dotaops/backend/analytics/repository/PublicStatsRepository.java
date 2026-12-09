package si.um.feri.dotaops.backend.analytics.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.PublicHeroStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsFilterOptions;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsPage;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsScope;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamStats;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.tournament.domain.PublicTeamVisibility;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

/**
 * The login-free stats tables of the public analytics plan, phase 2 ({@code docs/reference/public-analytics-api.md}). Every
 * query starts from the same dataset: player rows of a live game in a live series of a public tournament, with a known
 * outcome ({@link AnalyticsRepository#ROW_OUTCOME_JOIN}). Standalone games, private and draft tournaments, games
 * without a winner and cancelled games never appear.
 *
 * <p>Each table is one query that returns the scope, the number of rows on all pages and one sorted page. Sort columns
 * come only from the allowlists below; every value is bound as a parameter.
 */
@Repository
public class PublicStatsRepository {

    /** Sort keys of the heroes table and their result columns. */
    public static final Map<String, String> HERO_SORTS = sorts(
            "name", "name",
            "games", "games",
            "wins", "wins",
            "losses", "losses",
            "winRate", "win_rate",
            "radiantGames", "radiant_games",
            "radiantWinRate", "radiant_win_rate",
            "direGames", "dire_games",
            "direWinRate", "dire_win_rate",
            "pickRate", "pick_rate",
            "bans", "bans",
            "banRate", "ban_rate",
            "contestRate", "contest_rate",
            "avgKills", "avg_kills",
            "avgDeaths", "avg_deaths",
            "avgAssists", "avg_assists",
            "kda", "kda",
            "avgGpm", "avg_gpm",
            "avgXpm", "avg_xpm",
            "avgLastHits", "avg_last_hits",
            "avgDenies", "avg_denies",
            "avgLevel", "avg_level",
            "avgHeroDamage", "avg_hero_damage",
            "avgTowerDamage", "avg_tower_damage",
            "avgHealing", "avg_healing",
            "avgNetWorth", "avg_net_worth");

    /** Sort keys of the players table and their result columns. */
    public static final Map<String, String> PLAYER_SORTS = sorts(
            "name", "name",
            "teamName", "team_name",
            "games", "games",
            "wins", "wins",
            "losses", "losses",
            "winRate", "win_rate",
            "mostPlayedPosition", "most_played_position",
            "avgKills", "avg_kills",
            "avgDeaths", "avg_deaths",
            "avgAssists", "avg_assists",
            "kda", "kda",
            "avgGpm", "avg_gpm",
            "avgXpm", "avg_xpm",
            "avgLastHits", "avg_last_hits",
            "avgDenies", "avg_denies",
            "avgLevel", "avg_level",
            "avgHeroDamage", "avg_hero_damage",
            "avgTowerDamage", "avg_tower_damage",
            "avgHealing", "avg_healing",
            "avgNetWorth", "avg_net_worth");

    /** Sort keys of the teams table and their result columns. */
    public static final Map<String, String> TEAM_SORTS = sorts(
            "name", "name",
            "games", "games",
            "wins", "wins",
            "losses", "losses",
            "winRate", "win_rate",
            "series", "series",
            "seriesWins", "series_wins",
            "seriesLosses", "series_losses",
            "avgKills", "avg_kills",
            "avgDeaths", "avg_deaths",
            "avgAssists", "avg_assists",
            "avgGpm", "avg_gpm",
            "avgXpm", "avg_xpm",
            "avgLastHits", "avg_last_hits",
            "avgDenies", "avg_denies",
            "avgDurationSeconds", "avg_duration_seconds",
            "avgDurationWinsSeconds", "avg_duration_wins_seconds",
            "avgDurationLossesSeconds", "avg_duration_losses_seconds");

    /**
     * The from and where clauses of the public dataset ({@code docs/reference/public-analytics-api.md} section 1): counted player
     * rows {@code mp} of a live game {@code mg} in a live series {@code m} of a public tournament {@code t}, with a
     * known outcome ({@code outcome.won}). The stats tables and the public games use it, so a game is listed and opens
     * exactly when the tables count it. Callers may append further {@code and} conditions.
     */
    static final String PUBLIC_ROWS = """
              from public.match_players mp
              join public.match_games mg on mg.id = mp.match_game_id
              join public.matches m on m.id = mg.match_id
              join public.tournaments t on t.id = m.tournament_id
            """ + AnalyticsRepository.ROW_OUTCOME_JOIN + """
              where """ + " " + PublicTournamentVisibility.sqlCondition("t") + """
                and outcome.won is not null
                and mg.status <> 'cancelled'
                and m.status <> 'cancelled'
            """;

    /** A position counts only when the position model was sure enough (analytics plan, section 5). */
    static final String CONFIDENT_POSITION = "position_confidence in ('high', 'medium')";

    /** Per-row averages shared by the heroes and players tables (aliases of {@link #mapAverages}). */
    static final String ROW_AVERAGES = """
              round(avg(kills), 2) as avg_kills,
              round(avg(deaths), 2) as avg_deaths,
              round(avg(assists), 2) as avg_assists,
              round((coalesce(sum(kills), 0) + coalesce(sum(assists), 0))::numeric
                / greatest(coalesce(sum(deaths), 0), 1), 2) as kda,
              round(avg(gold_per_min), 2) as avg_gpm,
              round(avg(xp_per_min), 2) as avg_xpm,
              round(avg(last_hits), 2) as avg_last_hits,
              round(avg(denies), 2) as avg_denies,
              round(avg(level), 2) as avg_level,
              round(avg(hero_damage), 2) as avg_hero_damage,
              round(avg(tower_damage), 2) as avg_tower_damage,
              round(avg(hero_healing), 2) as avg_healing,
              round(avg(net_worth), 2) as avg_net_worth
            """;

    private final JdbcTemplate jdbcTemplate;

    public PublicStatsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public PublicStatsPage<PublicHeroStats> findHeroes(PublicStatsQuery query) {
        Sql sql = new Sql();
        appendHeroResult(sql, query);
        return page(sql, query, HERO_SORTS, this::mapHero);
    }

    /**
     * The {@code row} of a hero page ({@code docs/reference/public-analytics-api.md} section 15): the item the table would
     * list for this hero with the same filters (null when it would not), and the table's scope.
     */
    public ScopedRow<PublicHeroStats> findHeroRow(PublicStatsQuery query, UUID id) {
        Sql sql = new Sql();
        appendHeroResult(sql, query);
        return single(sql, id, this::mapHero);
    }

    /** The CTEs of the heroes table up to {@code result}, one row per hero before {@code minGames} and {@code q}. */
    private void appendHeroResult(Sql sql, PublicStatsQuery query) {
        appendCountedAndScope(sql, query);
        sql.append("""
                , hero_rows as (
                  select c.* from counted c
                  where c.hero_id is not null
                """);
        appendRowFilters(sql, query, "c");
        sql.append("""
                )
                , hero_stats as (
                  select
                    hero_id,
                    count(*)::integer as games,
                    count(*) filter (where won)::integer as wins,
                    count(*) filter (where not won)::integer as losses,
                    count(*) filter (where player_slot < 128)::integer as radiant_games,
                    count(*) filter (where player_slot < 128 and won)::integer as radiant_wins,
                    count(*) filter (where player_slot >= 128)::integer as dire_games,
                    count(*) filter (where player_slot >= 128 and won)::integer as dire_wins,
                """ + ROW_AVERAGES + """
                  from hero_rows
                  group by hero_id
                )
                """);

        boolean byPosition = query.position() != null;
        if (!byPosition) {
            if (query.teamId() != null) {
                // The side the team played on in each of its games, from its own rows.
                sql.append("""
                        , team_sides as (
                          select
                            game_id,
                            case
                              when bool_or(player_slot < 128) then 'RADIANT'
                              when bool_or(player_slot >= 128) then 'DIRE'
                            end as side
                          from counted
                          where team_id = ?
                          group by game_id
                        )
                        """, query.teamId());
            }
            sql.append("""
                    , hero_draft as (
                      select
                        d.hero_id,
                        count(*) filter (where not d.is_pick)::integer as bans,
                        count(distinct d.match_game_id)::integer as contested
                      from public.match_game_draft d
                      join scope_games sg on sg.game_id = d.match_game_id
                    """);
            if (query.teamId() != null) {
                sql.append("  join team_sides ts on ts.game_id = d.match_game_id and ts.side = d.team_side\n");
            }
            sql.append("""
                      where d.hero_id is not null
                      group by d.hero_id
                    )
                    """);
        }

        sql.append("""
                , result as (
                  select
                    h.id as row_id,
                    h.dota_hero_id,
                    coalesce(h.localized_name, h.name) as name,
                    h.slug,
                    h.icon_url,
                    h.image_url,
                    coalesce(s.games, 0) as games,
                    coalesce(s.wins, 0) as wins,
                    coalesce(s.losses, 0) as losses,
                    round(100.0 * s.wins / nullif(s.games, 0), 2) as win_rate,
                    coalesce(s.radiant_games, 0) as radiant_games,
                    round(100.0 * s.radiant_wins / nullif(s.radiant_games, 0), 2) as radiant_win_rate,
                    coalesce(s.dire_games, 0) as dire_games,
                    round(100.0 * s.dire_wins / nullif(s.dire_games, 0), 2) as dire_win_rate,
                    round(100.0 * coalesce(s.games, 0) / nullif(sc.games, 0), 2) as pick_rate,
                """);
        if (byPosition) {
            sql.append("""
                        null::integer as bans,
                        null::numeric as ban_rate,
                        null::numeric as contest_rate,
                    """);
        } else {
            sql.append("""
                        coalesce(hd.bans, 0) as bans,
                        round(100.0 * coalesce(hd.bans, 0) / nullif(sc.games_with_draft, 0), 2) as ban_rate,
                        round(100.0 * coalesce(hd.contested, 0) / nullif(sc.games_with_draft, 0), 2) as contest_rate,
                    """);
        }
        sql.append("""
                    s.avg_kills, s.avg_deaths, s.avg_assists, s.kda, s.avg_gpm, s.avg_xpm, s.avg_last_hits,
                    s.avg_denies, s.avg_level, s.avg_hero_damage, s.avg_tower_damage, s.avg_healing, s.avg_net_worth,
                    coalesce(h.localized_name, h.name) as search_text,
                    null::text as search_alt
                  from public.heroes h
                  cross join scope sc
                  left join hero_stats s on s.hero_id = h.id
                """);
        if (byPosition) {
            sql.append("  where s.hero_id is not null\n");
        } else {
            sql.append("""
                      left join hero_draft hd on hd.hero_id = h.id
                      where s.hero_id is not null or hd.bans > 0
                    """);
        }
        sql.append(")\n");
    }

    public PublicStatsPage<PublicPlayerStats> findPlayers(PublicStatsQuery query) {
        Sql sql = new Sql();
        appendPlayerResult(sql, query);
        return page(sql, query, PLAYER_SORTS, this::mapPlayer);
    }

    /**
     * The {@code row} of a player page ({@code docs/reference/public-analytics-api.md} section 15): the item the table would
     * list for this player with the same filters (null when it would not), and the table's scope.
     */
    public ScopedRow<PublicPlayerStats> findPlayerRow(PublicStatsQuery query, UUID id) {
        Sql sql = new Sql();
        appendPlayerResult(sql, query);
        return single(sql, id, this::mapPlayer);
    }

    /** The CTEs of the players table up to {@code result}, one row per player before {@code minGames} and {@code q}. */
    private void appendPlayerResult(Sql sql, PublicStatsQuery query) {
        appendCountedAndScope(sql, query);
        sql.append("""
                , player_rows as (
                  select c.* from counted c
                  where c.profile_id is not null
                """);
        appendRowFilters(sql, query, "c");
        sql.append("""
                )
                , player_stats as (
                  select
                    profile_id,
                    count(*)::integer as games,
                    count(*) filter (where won)::integer as wins,
                    count(*) filter (where not won)::integer as losses,
                """ + ROW_AVERAGES + """
                  from player_rows
                  group by profile_id
                )
                , player_team as (
                  select distinct on (profile_id) profile_id, team_id
                  from (
                    select profile_id, team_id, count(*) as row_count, max(played_at) as latest
                    from player_rows
                    where team_id is not null
                    group by profile_id, team_id
                  ) per_team
                  order by profile_id, row_count desc, latest desc nulls last, team_id
                )
                , player_position as (
                  select distinct on (profile_id) profile_id, position
                  from (
                    select profile_id, position, count(*) as row_count
                    from player_rows
                    where position is not null and """ + " " + CONFIDENT_POSITION + """
                    group by profile_id, position
                  ) per_position
                  order by profile_id, row_count desc, position asc
                )
                , result as (
                  select
                    p.id as row_id,
                    coalesce(nullif(btrim(p.display_name), ''), p.nickname) as name,
                    tm.id as team_id,
                    tm.name as team_name,
                    """ + PublicTeamVisibility.slug("tm") + """
                   as team_slug,
                    tm.logo_url as team_logo_url,
                    s.games,
                    s.wins,
                    s.losses,
                    round(100.0 * s.wins / nullif(s.games, 0), 2) as win_rate,
                    pp.position::integer as most_played_position,
                    s.avg_kills, s.avg_deaths, s.avg_assists, s.kda, s.avg_gpm, s.avg_xpm, s.avg_last_hits,
                    s.avg_denies, s.avg_level, s.avg_hero_damage, s.avg_tower_damage, s.avg_healing, s.avg_net_worth,
                    coalesce(nullif(btrim(p.display_name), ''), p.nickname) as search_text,
                    null::text as search_alt
                  from player_stats s
                  join public.profiles p on p.id = s.profile_id
                  left join player_team pt on pt.profile_id = s.profile_id
                  left join public.teams tm on tm.id = pt.team_id
                  left join player_position pp on pp.profile_id = s.profile_id
                )
                """);
    }

    public PublicStatsPage<PublicTeamStats> findTeams(PublicStatsQuery query) {
        Sql sql = new Sql();
        appendTeamResult(sql, query);
        return page(sql, query, TEAM_SORTS, this::mapTeam);
    }

    /**
     * The {@code row} of a team page ({@code docs/reference/public-analytics-api.md} section 15): the item the table would
     * list for this team with the same filters (null when it would not), and the table's scope.
     */
    public ScopedRow<PublicTeamStats> findTeamRow(PublicStatsQuery query, UUID id) {
        Sql sql = new Sql();
        appendTeamResult(sql, query);
        return single(sql, id, this::mapTeam);
    }

    /** The CTEs of the teams table up to {@code result}, one row per team before {@code minGames} and {@code q}. */
    private void appendTeamResult(Sql sql, PublicStatsQuery query) {
        appendCountedAndScope(sql, query);
        // A game counts only with its full lineup. The check runs once per team game against the index on
        // match_players.match_game_id; a join to a CTE of complete games was planned as a nested loop over counted,
        // which grew with the square of the games (#168, docs/reference/query-budget.md).
        sql.append("""
                , team_games as (
                  select
                    c.team_id,
                    c.game_id,
                    c.series_id,
                    c.series_winner_team_id,
                    c.duration_seconds,
                    bool_and(c.won) as won,
                    sum(c.kills) as kills,
                    sum(c.deaths) as deaths,
                    sum(c.assists) as assists,
                    sum(c.gold_per_min) as gpm,
                    sum(c.xp_per_min) as xpm,
                    sum(c.last_hits) as last_hits,
                    sum(c.denies) as denies
                  from counted c
                  where c.team_id is not null
                """);
        if (query.teamId() != null) {
            sql.append("    and c.team_id = ?\n", query.teamId());
        }
        sql.append("""
                  group by c.team_id, c.game_id, c.series_id, c.series_winner_team_id, c.duration_seconds
                  having (
                    select count(*) from public.match_players lineup where lineup.match_game_id = c.game_id
                  ) = """ + TeamGameFact.FULL_LINEUP + """
                )
                , team_stats as (
                  select
                    team_id,
                    count(*)::integer as games,
                    count(*) filter (where won)::integer as wins,
                    count(*) filter (where not won)::integer as losses,
                    count(distinct series_id)::integer as series,
                    count(distinct series_id) filter (where series_winner_team_id = team_id)::integer as series_wins,
                    count(distinct series_id) filter (where series_winner_team_id <> team_id)::integer as series_losses,
                    round(avg(kills), 2) as avg_kills,
                    round(avg(deaths), 2) as avg_deaths,
                    round(avg(assists), 2) as avg_assists,
                    round(avg(gpm), 2) as avg_gpm,
                    round(avg(xpm), 2) as avg_xpm,
                    round(avg(last_hits), 2) as avg_last_hits,
                    round(avg(denies), 2) as avg_denies,
                    round(avg(duration_seconds), 2) as avg_duration_seconds,
                    round(avg(duration_seconds) filter (where won), 2) as avg_duration_wins_seconds,
                    round(avg(duration_seconds) filter (where not won), 2) as avg_duration_losses_seconds
                  from team_games
                  group by team_id
                )
                , result as (
                  select
                    tm.id as row_id,
                    tm.name,
                    tm.tag,
                    """ + PublicTeamVisibility.slug("tm") + """
                   as slug,
                    tm.logo_url,
                    s.games,
                    s.wins,
                    s.losses,
                    round(100.0 * s.wins / nullif(s.games, 0), 2) as win_rate,
                    s.series,
                    s.series_wins,
                    s.series_losses,
                    s.avg_kills, s.avg_deaths, s.avg_assists, s.avg_gpm, s.avg_xpm, s.avg_last_hits, s.avg_denies,
                    s.avg_duration_seconds, s.avg_duration_wins_seconds, s.avg_duration_losses_seconds,
                    tm.name as search_text,
                    tm.tag as search_alt
                  from team_stats s
                  join public.teams tm on tm.id = s.team_id
                )
                """);
    }

    public PublicStatsFilterOptions findFilterOptions() {
        PublicStatsQuery everything = new PublicStatsQuery(
                null, null, null, null, null, null, 0, null, "games", true, 0, 1);

        Sql tournaments = new Sql();
        appendCounted(tournaments, everything);
        tournaments.append("""
                select t.id, t.slug, t.title, t.starts_at, t.status::text as status
                from public.tournaments t
                where t.id in (select tournament_id from counted)
                order by t.starts_at desc, t.title, t.id
                """);

        Sql patches = new Sql();
        appendCounted(patches, everything);
        patches.append("""
                select ids.patch_id, p.name
                from (select distinct patch_id from counted where patch_id is not null) ids
                left join public.patches p on p.dota_patch_id = ids.patch_id
                order by ids.patch_id desc
                """);

        Sql teams = new Sql();
        appendCounted(teams, everything);
        teams.append("""
                select tm.id, tm.name, tm.tag, """ + PublicTeamVisibility.slug("tm") + """
                   as slug, tm.logo_url
                from public.teams tm
                where tm.id in (select team_id from counted where team_id is not null)
                order by lower(tm.name) collate "C", tm.name collate "C", tm.id
                """);

        Sql heroes = new Sql();
        appendCounted(heroes, everything);
        heroes.append("""
                select h.id, h.dota_hero_id, coalesce(h.localized_name, h.name) as name, h.slug, h.icon_url
                from public.heroes h
                where h.id in (select hero_id from counted where hero_id is not null)
                order by lower(coalesce(h.localized_name, h.name)) collate "C",
                  coalesce(h.localized_name, h.name) collate "C", h.id
                """);

        return new PublicStatsFilterOptions(
                tournaments.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicStatsFilterOptions.Tournament(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("slug"),
                        resultSet.getString("title"),
                        resultSet.getObject("starts_at", OffsetDateTime.class),
                        resultSet.getString("status"))),
                patches.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicStatsFilterOptions.Patch(
                        resultSet.getInt("patch_id"),
                        resultSet.getString("name"))),
                teams.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicStatsFilterOptions.Team(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("tag"),
                        resultSet.getString("slug"),
                        resultSet.getString("logo_url"))),
                heroes.query(jdbcTemplate, (resultSet, rowNumber) -> new PublicStatsFilterOptions.Hero(
                        resultSet.getObject("id", UUID.class),
                        (Integer) resultSet.getObject("dota_hero_id"),
                        resultSet.getString("name"),
                        resultSet.getString("slug"),
                        resultSet.getString("icon_url"))));
    }

    /**
     * The dataset ({@code counted}, one row per counted player row passing the game filters), the games in scope
     * ({@code scope_games}; with a team filter only that team's games) and {@code scope}, their count with and
     * without a recorded draft.
     */
    void appendCountedAndScope(Sql sql, PublicStatsQuery query) {
        appendCounted(sql, query);
        sql.append("""
                , scope_games as (
                  select distinct game_id from counted
                """);
        if (query.teamId() != null) {
            sql.append("  where team_id = ?\n", query.teamId());
        }
        sql.append("""
                )
                , scope as (
                  select
                    count(*)::integer as games,
                    count(*) filter (
                      where exists (select 1 from public.match_game_draft d where d.match_game_id = sg.game_id)
                    )::integer as games_with_draft
                  from scope_games sg
                )
                """);
    }

    void appendCounted(Sql sql, PublicStatsQuery query) {
        appendCounted(sql, query, null);
    }

    /**
     * {@code counted} limited by one more condition on the aliases of {@link #PUBLIC_ROWS}, so a detail page reads only
     * the rows of its entity; {@code parameters} are bound in order.
     */
    void appendCounted(Sql sql, PublicStatsQuery query, String condition, Object... parameters) {
        sql.append("""
                with counted as (
                  select
                    mp.profile_id,
                    mp.team_id,
                    mp.hero_id,
                    mp.player_slot,
                    mp.position,
                    mp.position_confidence,
                    mp.kills,
                    mp.deaths,
                    mp.assists,
                    mp.gold_per_min,
                    mp.xp_per_min,
                    mp.last_hits,
                    mp.denies,
                    mp.level,
                    mp.hero_damage,
                    mp.tower_damage,
                    mp.hero_healing,
                    mp.net_worth,
                    outcome.won,
                    mg.id as game_id,
                    mg.patch_id,
                    mg.duration_seconds,
                    m.id as series_id,
                    m.winner_team_id as series_winner_team_id,
                    m.tournament_id,
                    coalesce(mg.started_at, m.started_at) as played_at
                """ + PUBLIC_ROWS);
        if (query.tournamentId() != null) {
            sql.append("    and m.tournament_id = ?\n", query.tournamentId());
        }
        if (query.from() != null) {
            sql.append("    and coalesce(mg.started_at, m.started_at) >= ?\n", query.from());
        }
        if (query.to() != null) {
            sql.append("    and coalesce(mg.started_at, m.started_at) < ?\n", query.to());
        }
        if (query.patchId() != null) {
            sql.append("    and mg.patch_id = ?\n", query.patchId());
        }
        if (condition != null) {
            sql.append("    and (" + condition + ")\n", parameters);
        }
        sql.append(")\n");
    }

    /** The row filters of the heroes and players tables: the team the row was played for, and the position. */
    private static void appendRowFilters(Sql sql, PublicStatsQuery query, String alias) {
        if (query.teamId() != null) {
            sql.append("    and " + alias + ".team_id = ?\n", query.teamId());
        }
        if (query.position() != null) {
            sql.append("    and " + alias + ".position = ? and " + alias + "." + CONFIDENT_POSITION + "\n",
                    query.position());
        }
    }

    /**
     * Applies {@code minGames} and {@code q} to {@code result}, sorts and pages it. The outer query always returns at
     * least the scope row, so the scope and the row count are known even for a page past the end.
     */
    private <T> PublicStatsPage<T> page(
            Sql sql,
            PublicStatsQuery query,
            Map<String, String> sorts,
            RowMapper<T> mapper
    ) {
        String sortColumn = sorts.get(query.sort());
        if (sortColumn == null) {
            throw new IllegalArgumentException("Not a sort key of this table: " + query.sort());
        }
        sql.append("""
                , filtered as (
                  select * from result
                  where games >= ?
                """, query.minGames());
        if (query.q() != null) {
            sql.append("""
                        and (position(lower(?) in lower(search_text)) > 0
                          or position(lower(?) in lower(coalesce(search_alt, ''))) > 0)
                    """, query.q(), query.q());
        }
        sql.append("""
                )
                select
                  sc.games as scope_games,
                  sc.games_with_draft as scope_games_with_draft,
                  total.row_count as total_elements,
                  pick.*
                from scope sc
                cross join (select count(*) as row_count from filtered) total
                left join lateral (
                  select * from filtered
                  order by """ + " " + orderBy("", sortColumn, query.descending()) + """
                  limit ? offset ?
                ) pick on true
                order by """ + " " + orderBy("pick.", sortColumn, query.descending()) + "\n",
                query.size(), query.offset());

        List<T> items = new ArrayList<>();
        long[] totalElements = {0};
        PublicStatsScope[] scope = {new PublicStatsScope(0, 0)};
        sql.query(jdbcTemplate, (resultSet, rowNumber) -> {
            scope[0] = new PublicStatsScope(
                    resultSet.getInt("scope_games"),
                    resultSet.getInt("scope_games_with_draft"));
            totalElements[0] = resultSet.getLong("total_elements");
            if (resultSet.getObject("row_id") != null) {
                items.add(mapper.mapRow(resultSet, rowNumber));
            }
            return null;
        });

        return new PublicStatsPage<>(List.copyOf(items), totalElements[0], scope[0], query);
    }

    /** The scope and the {@code result} row with this id, if there is one. */
    private <T> ScopedRow<T> single(Sql sql, UUID id, RowMapper<T> mapper) {
        sql.append("""
                select
                  sc.games as scope_games,
                  sc.games_with_draft as scope_games_with_draft,
                  pick.*
                from scope sc
                left join lateral (select * from result where row_id = ?) pick on true
                """, id);

        List<ScopedRow<T>> rows = sql.query(jdbcTemplate, (resultSet, rowNumber) -> new ScopedRow<>(
                new PublicStatsScope(resultSet.getInt("scope_games"), resultSet.getInt("scope_games_with_draft")),
                resultSet.getObject("row_id") == null ? null : mapper.mapRow(resultSet, rowNumber)));
        return rows.get(0);
    }

    /**
     * The sort column in the requested direction with nulls last, then the name (lower case first, both by code
     * point, so the order does not depend on the database locale), then the id.
     */
    private static String orderBy(String prefix, String sortColumn, boolean descending) {
        String direction = descending ? "desc" : "asc";
        String primary = "name".equals(sortColumn)
                ? "lower(" + prefix + "name) collate \"C\" " + direction + " nulls last, "
                + prefix + "name collate \"C\" " + direction + " nulls last"
                : prefix + sortColumn + " " + direction + " nulls last";

        return primary
                + ", lower(" + prefix + "name) collate \"C\" asc, "
                + prefix + "name collate \"C\" asc, "
                + prefix + "row_id asc";
    }

    private PublicHeroStats mapHero(ResultSet resultSet, int rowNumber) throws SQLException {
        Averages averages = mapAverages(resultSet);
        return new PublicHeroStats(
                resultSet.getObject("row_id", UUID.class),
                (Integer) resultSet.getObject("dota_hero_id"),
                resultSet.getString("name"),
                resultSet.getString("slug"),
                resultSet.getString("icon_url"),
                resultSet.getString("image_url"),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getInt("radiant_games"),
                resultSet.getBigDecimal("radiant_win_rate"),
                resultSet.getInt("dire_games"),
                resultSet.getBigDecimal("dire_win_rate"),
                resultSet.getBigDecimal("pick_rate"),
                (Integer) resultSet.getObject("bans"),
                resultSet.getBigDecimal("ban_rate"),
                resultSet.getBigDecimal("contest_rate"),
                averages.kills(),
                averages.deaths(),
                averages.assists(),
                averages.kda(),
                averages.gpm(),
                averages.xpm(),
                averages.lastHits(),
                averages.denies(),
                averages.level(),
                averages.heroDamage(),
                averages.towerDamage(),
                averages.healing(),
                averages.netWorth());
    }

    private PublicPlayerStats mapPlayer(ResultSet resultSet, int rowNumber) throws SQLException {
        Averages averages = mapAverages(resultSet);
        return new PublicPlayerStats(
                resultSet.getObject("row_id", UUID.class),
                resultSet.getString("name"),
                resultSet.getObject("team_id", UUID.class),
                resultSet.getString("team_name"),
                resultSet.getString("team_slug"),
                resultSet.getString("team_logo_url"),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                (Integer) resultSet.getObject("most_played_position"),
                averages.kills(),
                averages.deaths(),
                averages.assists(),
                averages.kda(),
                averages.gpm(),
                averages.xpm(),
                averages.lastHits(),
                averages.denies(),
                averages.level(),
                averages.heroDamage(),
                averages.towerDamage(),
                averages.healing(),
                averages.netWorth());
    }

    private PublicTeamStats mapTeam(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PublicTeamStats(
                resultSet.getObject("row_id", UUID.class),
                resultSet.getString("name"),
                resultSet.getString("tag"),
                resultSet.getString("slug"),
                resultSet.getString("logo_url"),
                resultSet.getInt("games"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getInt("series"),
                resultSet.getInt("series_wins"),
                resultSet.getInt("series_losses"),
                resultSet.getBigDecimal("avg_kills"),
                resultSet.getBigDecimal("avg_deaths"),
                resultSet.getBigDecimal("avg_assists"),
                resultSet.getBigDecimal("avg_gpm"),
                resultSet.getBigDecimal("avg_xpm"),
                resultSet.getBigDecimal("avg_last_hits"),
                resultSet.getBigDecimal("avg_denies"),
                resultSet.getBigDecimal("avg_duration_seconds"),
                resultSet.getBigDecimal("avg_duration_wins_seconds"),
                resultSet.getBigDecimal("avg_duration_losses_seconds"));
    }

    private static Averages mapAverages(ResultSet resultSet) throws SQLException {
        return new Averages(
                resultSet.getBigDecimal("avg_kills"),
                resultSet.getBigDecimal("avg_deaths"),
                resultSet.getBigDecimal("avg_assists"),
                resultSet.getBigDecimal("kda"),
                resultSet.getBigDecimal("avg_gpm"),
                resultSet.getBigDecimal("avg_xpm"),
                resultSet.getBigDecimal("avg_last_hits"),
                resultSet.getBigDecimal("avg_denies"),
                resultSet.getBigDecimal("avg_level"),
                resultSet.getBigDecimal("avg_hero_damage"),
                resultSet.getBigDecimal("avg_tower_damage"),
                resultSet.getBigDecimal("avg_healing"),
                resultSet.getBigDecimal("avg_net_worth"));
    }

    private static Map<String, String> sorts(String... keysAndColumns) {
        Map<String, String> sorts = new LinkedHashMap<>();
        for (int index = 0; index < keysAndColumns.length; index += 2) {
            sorts.put(keysAndColumns[index], keysAndColumns[index + 1]);
        }
        return java.util.Collections.unmodifiableMap(sorts);
    }

    private record Averages(
            BigDecimal kills,
            BigDecimal deaths,
            BigDecimal assists,
            BigDecimal kda,
            BigDecimal gpm,
            BigDecimal xpm,
            BigDecimal lastHits,
            BigDecimal denies,
            BigDecimal level,
            BigDecimal heroDamage,
            BigDecimal towerDamage,
            BigDecimal healing,
            BigDecimal netWorth
    ) {
    }

    /** A table's scope and one of its rows; {@code row} is null when the table would not list the entity. */
    public record ScopedRow<T>(PublicStatsScope scope, T row) {
    }

    /** SQL text with its positional parameters in order. */
    static final class Sql {

        private final StringBuilder text = new StringBuilder();
        private final List<Object> parameters = new ArrayList<>();

        Sql append(String fragment, Object... fragmentParameters) {
            text.append(fragment);
            parameters.addAll(List.of(fragmentParameters));
            return this;
        }

        <T> List<T> query(JdbcTemplate jdbcTemplate, RowMapper<T> mapper) {
            return jdbcTemplate.query(text.toString(), mapper, parameters.toArray());
        }
    }
}
