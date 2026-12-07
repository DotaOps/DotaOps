package si.um.feri.dotaops.backend.analytics.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.PersonalGameFact;

/**
 * The one population query behind the personal snapshot and recent form (#163, #164). Unlike
 * {@link AnalyticsRepository} it reads standalone games ({@code match_games.match_id} null) too, because the actor
 * reads only their own rows here (docs/analytics-source-and-scope.md, section 4).
 */
@Repository
public class PersonalAnalyticsRepository {

    static final String OWN_GAME_OUTCOME = """
            case
              when mg.id is null then mp.is_winner
              when mg.winner_team_id is null and mg.match_id is not null then null
              when mg.winner_team_id is null or mp.team_id is null then mp.is_winner
              else mg.winner_team_id = mp.team_id
            end
            """;

    private final JdbcTemplate jdbcTemplate;

    public PersonalAnalyticsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Every non-cancelled game in which the profile has a player row and that matches the team, tournament and hero
     * filters, one row per game, unknown outcomes and missing played-at times included. The time range is not applied
     * here: the service applies it, so it can still count the games it could not place in time.
     */
    public List<PersonalGameFact> findGameFacts(UUID profileId, AnalyticsFilters filters) {
        List<String> clauses = new ArrayList<>();
        List<Object> parameters = new ArrayList<>();
        parameters.add(profileId);

        if (filters.teamId() != null) {
            clauses.add("m.id is not null and mp.team_id = ?");
            parameters.add(filters.teamId());
        }
        if (filters.tournamentId() != null) {
            clauses.add("m.tournament_id = ?");
            parameters.add(filters.tournamentId());
        }
        if (filters.heroId() != null) {
            clauses.add("mp.hero_id = ?");
            parameters.add(filters.heroId());
        }

        String extraWhere = clauses.isEmpty() ? "" : " and " + String.join(" and ", clauses);
        return jdbcTemplate.query(
                """
                select distinct on (coalesce(mg.id, m.id))
                  coalesce(mg.id, m.id) as game_key,
                  mg.id as match_game_id,
                  coalesce(mg.dota_match_id, m.dota_match_id) as dota_match_id,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  m.id is null as standalone,
                  t.title as tournament_name,
                  team.name as team_name,
                  mp.hero_id,
                  coalesce(h.dota_hero_id, mp.dota_hero_id) as dota_hero_id,
                  h.localized_name as hero_name,
                  coalesce(h.icon_url, h.image_url) as hero_icon_url,
                  coalesce(mp.team_side, case mp.is_radiant when true then 'RADIANT' when false then 'DIRE' end)
                    as side,
                  outcome.won,
                  mp.kills,
                  mp.deaths,
                  mp.assists,
                  mp.gold_per_min,
                  mp.xp_per_min,
                  mp.hero_damage,
                  coalesce(mg.duration_seconds, mp.duration_seconds) as duration_seconds,
                  mg.opendota_parse_version is not null as parsed
                from public.match_players mp
                left join public.match_games mg on mg.id = mp.match_game_id
                left join public.matches m
                  on m.id = case when mg.id is null then mp.match_id else mg.match_id end
                left join public.tournaments t on t.id = m.tournament_id
                left join public.teams team on team.id = mp.team_id
                left join public.heroes h on h.id = mp.hero_id
                cross join lateral (select %s as won) outcome
                where mp.profile_id = ?
                  and coalesce(mg.id, m.id) is not null
                  and (mg.id is null or mg.status <> 'cancelled')
                  and (m.id is null or m.status <> 'cancelled')
                """.formatted(OWN_GAME_OUTCOME) + extraWhere + """

                order by coalesce(mg.id, m.id), mp.id
                """,
                this::mapFact,
                parameters.toArray());
    }

    /** The actor's own imports (the set {@code GET /api/me/match-imports} lists) by whether they are pending or failed. */
    public ImportCounts countOwnImports(UUID profileId) {
        return jdbcTemplate.queryForObject(
                """
                select
                  count(*) filter (where mi.status in ('queued', 'processing'))::integer as pending,
                  count(*) filter (where mi.status = 'error')::integer as failed
                from public.match_imports mi
                where mi.requested_by = ?
                   or exists (
                     select 1
                     from public.match_players mp
                     where mp.match_import_id = mi.id
                       and mp.profile_id = ?
                   )
                """,
                (resultSet, rowNumber) -> new ImportCounts(resultSet.getInt("pending"), resultSet.getInt("failed")),
                profileId,
                profileId);
    }

    private PersonalGameFact mapFact(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PersonalGameFact(
                resultSet.getObject("game_key", UUID.class),
                resultSet.getObject("match_game_id", UUID.class),
                resultSet.getString("dota_match_id"),
                resultSet.getObject("played_at", OffsetDateTime.class),
                resultSet.getBoolean("standalone"),
                resultSet.getString("tournament_name"),
                resultSet.getString("team_name"),
                resultSet.getObject("hero_id", UUID.class),
                resultSet.getObject("dota_hero_id", Integer.class),
                resultSet.getString("hero_name"),
                resultSet.getString("hero_icon_url"),
                resultSet.getString("side"),
                resultSet.getObject("won", Boolean.class),
                resultSet.getInt("kills"),
                resultSet.getInt("deaths"),
                resultSet.getInt("assists"),
                resultSet.getObject("gold_per_min", Integer.class),
                resultSet.getObject("xp_per_min", Integer.class),
                resultSet.getObject("hero_damage", Integer.class),
                resultSet.getObject("duration_seconds", Integer.class),
                resultSet.getBoolean("parsed"));
    }

    public record ImportCounts(int pending, int failed) {
    }
}
