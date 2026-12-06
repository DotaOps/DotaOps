package si.um.feri.dotaops.backend.analytics.repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;

/**
 * The population behind Team Analytics V1 (#169): application-linked, non-cancelled games in which at least one
 * player row carries the team's id. Standalone games never count. The time range and the ten-row rule (#170) are
 * applied by the service, so it can count the games it left out.
 */
@Repository
public class TeamAnalyticsRepository {

    /** The games of {@code ?} (the team) that match the tournament and hero filters appended after it. */
    private static final String TEAM_GAMES_WHERE = """
            where mg.match_id is not null
              and mg.status <> 'cancelled'
              and m.status <> 'cancelled'
              and exists (
                select 1 from public.match_players own
                where own.match_game_id = mg.id and own.team_id = ?
              )
            """;

    private final JdbcTemplate jdbcTemplate;

    public TeamAnalyticsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<TeamGameFact> findGames(UUID teamId, AnalyticsFilters filters) {
        List<Object> parameters = new ArrayList<>(List.of(teamId, teamId, teamId, teamId, teamId, teamId, teamId, teamId));
        String extra = filterClauses(teamId, filters, parameters);
        return jdbcTemplate.query(
                """
                select
                  mg.id as match_game_id,
                  m.id as match_id,
                  m.tournament_id,
                  t.title as tournament_name,
                  m.round_name,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  mg.duration_seconds,
                  case when mg.winner_team_id is null then null else mg.winner_team_id = ? end as won,
                  opponent.id as opponent_id,
                  opponent.name as opponent_name,
                  m.best_of,
                  case when m.team_a_id = ? then m.score_a when m.team_b_id = ? then m.score_b end as score_for,
                  case when m.team_a_id = ? then m.score_b when m.team_b_id = ? then m.score_a end as score_against,
                  case
                    when m.status = 'finished' and m.winner_team_id is not null then m.winner_team_id = ?
                  end as series_won,
                  (select count(*) from public.match_players lineup where lineup.match_game_id = mg.id)::integer
                    as player_rows
                from public.match_games mg
                join public.matches m on m.id = mg.match_id
                join public.tournaments t on t.id = m.tournament_id
                left join public.teams opponent on opponent.id = (
                  select other.team_id
                  from public.match_players other
                  where other.match_game_id = mg.id
                    and other.team_id is not null
                    and other.team_id <> ?
                  group by other.team_id
                  order by count(*) desc, other.team_id
                  limit 1
                )
                """ + TEAM_GAMES_WHERE + extra,
                (resultSet, rowNumber) -> new TeamGameFact(
                        resultSet.getObject("match_game_id", UUID.class),
                        resultSet.getObject("match_id", UUID.class),
                        resultSet.getObject("tournament_id", UUID.class),
                        resultSet.getString("tournament_name"),
                        resultSet.getString("round_name"),
                        resultSet.getObject("played_at", OffsetDateTime.class),
                        resultSet.getObject("duration_seconds", Integer.class),
                        resultSet.getObject("won", Boolean.class),
                        resultSet.getObject("opponent_id", UUID.class),
                        resultSet.getString("opponent_name"),
                        resultSet.getObject("best_of", Integer.class),
                        resultSet.getObject("score_for", Integer.class),
                        resultSet.getObject("score_against", Integer.class),
                        resultSet.getObject("series_won", Boolean.class),
                        resultSet.getInt("player_rows")),
                parameters.toArray());
    }

    /** The team's player rows in the same games: the players who played for the team in each game. */
    public List<TeamPlayerFact> findPlayers(UUID teamId, AnalyticsFilters filters) {
        List<Object> parameters = new ArrayList<>(List.of(teamId, teamId));
        String extra = filterClauses(teamId, filters, parameters);
        return jdbcTemplate.query(
                """
                select
                  mp.match_game_id,
                  mp.profile_id,
                  coalesce(p.display_name, p.nickname) as display_name,
                  mp.hero_id,
                  coalesce(h.dota_hero_id, mp.dota_hero_id) as dota_hero_id,
                  h.localized_name as hero_name,
                  coalesce(h.icon_url, h.image_url) as hero_icon_url,
                  mp.kills,
                  mp.deaths,
                  mp.assists,
                  mp.gold_per_min,
                  mp.xp_per_min
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                join public.matches m on m.id = mg.match_id
                left join public.profiles p on p.id = mp.profile_id
                left join public.heroes h on h.id = mp.hero_id
                """ + TEAM_GAMES_WHERE + " and mp.team_id = ?\n" + extra,
                (resultSet, rowNumber) -> new TeamPlayerFact(
                        resultSet.getObject("match_game_id", UUID.class),
                        resultSet.getObject("profile_id", UUID.class),
                        resultSet.getString("display_name"),
                        resultSet.getObject("hero_id", UUID.class),
                        resultSet.getObject("dota_hero_id", Integer.class),
                        resultSet.getString("hero_name"),
                        resultSet.getString("hero_icon_url"),
                        resultSet.getInt("kills"),
                        resultSet.getInt("deaths"),
                        resultSet.getInt("assists"),
                        resultSet.getObject("gold_per_min", Integer.class),
                        resultSet.getObject("xp_per_min", Integer.class)),
                parameters.toArray());
    }

    /** Profiles on the team today (active members and the captain), to mark former players in the history. */
    public Set<UUID> findCurrentMemberIds(UUID teamId) {
        return Set.copyOf(jdbcTemplate.queryForList(
                """
                select tm.profile_id from public.team_members tm where tm.team_id = ? and tm.is_active
                union
                select t.captain_profile_id from public.teams t where t.id = ? and t.captain_profile_id is not null
                """,
                UUID.class,
                teamId,
                teamId));
    }

    private static String filterClauses(UUID teamId, AnalyticsFilters filters, List<Object> parameters) {
        StringBuilder clauses = new StringBuilder();
        if (filters.tournamentId() != null) {
            clauses.append(" and m.tournament_id = ?\n");
            parameters.add(filters.tournamentId());
        }
        if (filters.heroId() != null) {
            clauses.append("""
                     and exists (
                       select 1 from public.match_players picked
                       where picked.match_game_id = mg.id and picked.team_id = ? and picked.hero_id = ?
                     )
                    """);
            parameters.add(teamId);
            parameters.add(filters.heroId());
        }
        return clauses.toString();
    }
}
