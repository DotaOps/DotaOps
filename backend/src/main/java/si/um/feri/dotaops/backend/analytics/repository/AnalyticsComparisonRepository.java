package si.um.feri.dotaops.backend.analytics.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.ComparisonSideCoverage;
import si.um.feri.dotaops.backend.analytics.domain.TeamHeroMetrics;

import static si.um.feri.dotaops.backend.analytics.repository.AnalyticsRepository.COMPLETE_GAME;
import static si.um.feri.dotaops.backend.analytics.repository.AnalyticsRepository.ROW_OUTCOME_JOIN;
import static si.um.feri.dotaops.backend.analytics.repository.AnalyticsRepository.filteredWhere;
import static si.um.feri.dotaops.backend.analytics.repository.AnalyticsRepository.tournamentVisibilityCondition;

/**
 * Compare V2 queries (analytics contract, sections 7, 8 and 19). Every query reads only application-linked games
 * ({@code match_game -> match -> tournament}), so standalone imports never enter a comparison, and every number is
 * computed per side: one profile or one team, with its own denominator.
 */
@Repository
public class AnalyticsComparisonRepository {

    private static final String GAME_KEY = "coalesce(mp.match_game_id::text, mp.match_id::text)";

    private static final String APPLICATION_ROWS = """
            from public.match_players mp
            left join public.match_games mg on mg.id = mp.match_game_id
            """ + ROW_OUTCOME_JOIN + """
            join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
            join public.tournaments t on t.id = m.tournament_id
            """;

    private final JdbcTemplate jdbcTemplate;

    public AnalyticsComparisonRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Games of one profile in the comparison scope. Empty only when the profile does not exist. */
    public Optional<ComparisonSideCoverage> findPlayerCoverage(
            UUID profileId,
            AnalyticsFilters filters,
            boolean publicOnly
    ) {
        AnalyticsRepository.QueryParts queryParts = filteredWhere(filters.withProfileId(null), "mp", "m");
        List<Object> parameters = new ArrayList<>(queryParts.parameters());
        parameters.add(profileId);

        return jdbcTemplate.query(
                        """
                        select
                          p.id,
                          coalesce(p.display_name, p.nickname, 'Unknown player') as name,
                          coalesce(c.eligible_games, 0) as eligible_games,
                          coalesce(c.unknown_outcome_games, 0) as unknown_outcome_games,
                          coalesce(c.missing_hero_rows, 0) as missing_hero_rows
                        from public.profiles p
                        left join lateral (
                          select
                            count(distinct\s""" + GAME_KEY + """
                        ) filter (where outcome.won is not null)::integer as eligible_games,
                            count(distinct\s""" + GAME_KEY + """
                        ) filter (where outcome.won is null)::integer as unknown_outcome_games,
                            count(*) filter (where outcome.won is not null and mp.hero_id is null)::integer
                              as missing_hero_rows
                        """ + APPLICATION_ROWS + """
                          where""" + tournamentVisibilityCondition(publicOnly) + """
                            and mp.profile_id = p.id
                        """ + queryParts.sql() + """
                        ) c on true
                        where p.id = ?
                        """,
                        this::mapCoverage,
                        parameters.toArray())
                .stream()
                .findFirst();
    }

    /**
     * Games of one team in the comparison scope, complete games only (as in team metrics). Empty only when the team
     * does not exist.
     */
    public Optional<ComparisonSideCoverage> findTeamCoverage(
            UUID teamId,
            AnalyticsFilters filters,
            boolean publicOnly
    ) {
        AnalyticsRepository.QueryParts queryParts = filteredWhere(
                filters.withTeamId(null).withProfileId(null), "mp", "m");
        List<Object> parameters = new ArrayList<>(queryParts.parameters());
        parameters.add(teamId);

        return jdbcTemplate.query(
                        """
                        select
                          tm.id,
                          tm.name,
                          coalesce(c.eligible_games, 0) as eligible_games,
                          coalesce(c.unknown_outcome_games, 0) as unknown_outcome_games,
                          coalesce(c.missing_hero_rows, 0) as missing_hero_rows
                        from public.teams tm
                        left join lateral (
                          select
                            count(distinct\s""" + GAME_KEY + """
                        ) filter (where outcome.won is not null)::integer as eligible_games,
                            count(distinct\s""" + GAME_KEY + """
                        ) filter (where outcome.won is null)::integer as unknown_outcome_games,
                            count(*) filter (where outcome.won is not null and mp.hero_id is null)::integer
                              as missing_hero_rows
                        """ + APPLICATION_ROWS + """
                          where""" + tournamentVisibilityCondition(publicOnly) + """
                            and mp.team_id = tm.id
                        """ + " and " + COMPLETE_GAME + queryParts.sql() + """
                        ) c on true
                        where tm.id = ?
                        """,
                        this::mapCoverage,
                        parameters.toArray())
                .stream()
                .findFirst();
    }

    /**
     * Hero metrics for two teams, grouped by team and hero. The same filters apply to both teams; each team's pick
     * rate divides by its own eligible games. There is no A+B row: a hero both teams played comes back twice.
     */
    public List<TeamHeroMetrics> findTeamHeroMetrics(
            UUID teamAId,
            UUID teamBId,
            AnalyticsFilters filters,
            boolean publicOnly
    ) {
        AnalyticsRepository.QueryParts queryParts = filteredWhere(
                filters.withTeamId(null).withProfileId(null), "mp", "m");
        List<Object> parameters = new ArrayList<>();
        parameters.add(teamAId);
        parameters.add(teamBId);
        parameters.addAll(queryParts.parameters());

        return jdbcTemplate.query(
                """
                with team_rows as (
                  select
                    mp.team_id,
                    mp.hero_id,
                    """ + GAME_KEY + """
                 as game_key,
                    outcome.won,
                    mp.kills,
                    mp.deaths,
                    mp.assists,
                    mp.gold_per_min,
                    mp.xp_per_min,
                    mp.hero_damage
                """ + APPLICATION_ROWS + """
                  where""" + tournamentVisibilityCondition(publicOnly) + """
                    and outcome.won is not null
                    and mp.team_id in (?, ?)
                """ + " and " + COMPLETE_GAME + queryParts.sql() + """
                ),
                team_games as (
                  select team_id, count(distinct game_key)::integer as team_games
                  from team_rows
                  group by team_id
                )
                select
                  r.team_id,
                  tg.team_games,
                  h.id as hero_id,
                  h.dota_hero_id,
                  h.name,
                  h.localized_name,
                  h.icon_url,
                  count(distinct r.game_key)::integer as games_played,
                  count(distinct r.game_key) filter (where r.won is true)::integer as wins,
                  count(distinct r.game_key) filter (where r.won is false)::integer as losses,
                  round((count(distinct r.game_key) filter (where r.won is true))::numeric
                    / count(distinct r.game_key) * 100, 2) as win_rate,
                  round(count(distinct r.game_key)::numeric / tg.team_games * 100, 2) as pick_rate,
                  case when count(r.kills) = 0 then null
                    else round((coalesce(sum(r.kills), 0) + coalesce(sum(r.assists), 0))::numeric
                      / greatest(coalesce(sum(r.deaths), 0), 1), 2)
                  end as kda,
                  round(avg(r.kills), 2) as avg_kills,
                  round(avg(r.deaths), 2) as avg_deaths,
                  round(avg(r.assists), 2) as avg_assists,
                  round(avg(r.gold_per_min), 2) as avg_gpm,
                  round(avg(r.xp_per_min), 2) as avg_xpm,
                  round(avg(r.hero_damage), 2) as avg_hero_damage
                from team_rows r
                join team_games tg on tg.team_id = r.team_id
                join public.heroes h on h.id = r.hero_id
                group by r.team_id, tg.team_games, h.id, h.dota_hero_id, h.name, h.localized_name, h.icon_url
                order by r.team_id, games_played desc, win_rate desc, h.localized_name asc
                """,
                this::mapTeamHeroMetrics,
                parameters.toArray());
    }

    private ComparisonSideCoverage mapCoverage(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ComparisonSideCoverage(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("name"),
                resultSet.getInt("eligible_games"),
                resultSet.getInt("unknown_outcome_games"),
                resultSet.getInt("missing_hero_rows"));
    }

    private TeamHeroMetrics mapTeamHeroMetrics(ResultSet resultSet, int rowNumber) throws SQLException {
        return new TeamHeroMetrics(
                resultSet.getObject("team_id", UUID.class),
                resultSet.getObject("hero_id", UUID.class),
                resultSet.getObject("dota_hero_id", Integer.class),
                resultSet.getString("name"),
                resultSet.getString("localized_name"),
                resultSet.getString("icon_url"),
                resultSet.getInt("team_games"),
                resultSet.getInt("games_played"),
                resultSet.getInt("wins"),
                resultSet.getInt("losses"),
                resultSet.getBigDecimal("win_rate"),
                resultSet.getBigDecimal("pick_rate"),
                resultSet.getBigDecimal("kda"),
                resultSet.getBigDecimal("avg_kills"),
                resultSet.getBigDecimal("avg_deaths"),
                resultSet.getBigDecimal("avg_assists"),
                resultSet.getBigDecimal("avg_gpm"),
                resultSet.getBigDecimal("avg_xpm"),
                resultSet.getBigDecimal("avg_hero_damage"));
    }
}
