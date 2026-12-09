package si.um.feri.dotaops.backend.analytics.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.BenchmarkCohortEntry;
import si.um.feri.dotaops.backend.analytics.domain.PersonalBenchmarkValue;
import si.um.feri.dotaops.backend.analytics.domain.TeamBenchmarkMetric;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

/** The two benchmark populations of #165 (docs/reference/analytics-benchmarks.md, sections 3 and 4). */
@Repository
public class BenchmarkRepository {

    private static final String TEAM_PLAYED_IN_TOURNAMENT = """
            exists (
              select 1
              from public.match_players x
              join public.match_games xg on xg.id = x.match_game_id
              join public.matches xm on xm.id = xg.match_id
              where xm.tournament_id = t.id
                and x.team_id = ?
            )""";

    private final JdbcTemplate jdbcTemplate;

    public BenchmarkRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Every OpenDota benchmark key of the profile's own games: the snapshot population (standalone imports included,
     * cancelled games left out), limited to games with a played-at time. A game without benchmarks comes back once
     * with a {@code null} key.
     */
    public List<PersonalBenchmarkValue> findPersonalValues(UUID profileId, AnalyticsFilters filters) {
        List<Object> parameters = new ArrayList<>();
        parameters.add(profileId);
        StringBuilder scope = new StringBuilder();
        if (filters.teamId() != null) {
            scope.append(" and m.id is not null and mp.team_id = ?\n");
            parameters.add(filters.teamId());
        }
        if (filters.tournamentId() != null) {
            scope.append(" and m.tournament_id = ?\n");
            parameters.add(filters.tournamentId());
        }
        if (filters.from() != null) {
            scope.append(" and coalesce(mg.started_at, m.started_at) >= ?\n");
            parameters.add(filters.from());
        }
        if (filters.to() != null) {
            scope.append(" and coalesce(mg.started_at, m.started_at) < ?\n");
            parameters.add(filters.to());
        }

        return jdbcTemplate.query(
                """
                with own as (
                  select distinct on (coalesce(mg.id, m.id))
                    coalesce(mg.id, m.id) as game_key,
                    coalesce(mg.started_at, m.started_at) as played_at,
                    %s as won,
                    case when jsonb_typeof(mp.benchmarks) = 'object' then mp.benchmarks else '{}'::jsonb end
                      as benchmarks
                  from public.match_players mp
                  left join public.match_games mg on mg.id = mp.match_game_id
                  left join public.matches m
                    on m.id = case when mg.id is null then mp.match_id else mg.match_id end
                  where mp.profile_id = ?
                    and coalesce(mg.id, m.id) is not null
                    and (mg.id is null or mg.status <> 'cancelled')
                    and (m.id is null or m.status <> 'cancelled')
                    and coalesce(mg.started_at, m.started_at) is not null
                """.formatted(PersonalAnalyticsRepository.OWN_GAME_OUTCOME) + scope + """
                  order by coalesce(mg.id, m.id), mp.id
                )
                select
                  own.game_key,
                  own.played_at,
                  b.key,
                  case when jsonb_typeof(b.value -> 'pct') = 'number' then (b.value ->> 'pct')::numeric end as pct,
                  case when jsonb_typeof(b.value -> 'raw') = 'number' then (b.value ->> 'raw')::numeric end as raw
                from own
                left join lateral jsonb_each(own.benchmarks) b on true
                where own.won is not null
                """,
                this::mapPersonalValue,
                parameters.toArray());
    }

    /**
     * Every player-position pair in the team benchmark scope, with its metric values and the games it played for
     * {@code teamId}. The organizer path reads one managed tournament; the member path reads the chosen tournament if
     * it is public or the team played in it, otherwise every such tournament.
     */
    public List<BenchmarkCohortEntry> findCohort(
            UUID teamId,
            UUID tournamentId,
            boolean organizerPath,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
        List<Object> parameters = new ArrayList<>();
        StringBuilder scope = new StringBuilder();
        if (tournamentId != null) {
            scope.append(" and m.tournament_id = ?\n");
            parameters.add(tournamentId);
        }
        if (!organizerPath) {
            scope.append(" and (").append(PublicTournamentVisibility.sqlCondition("t"))
                    .append(" or ").append(TEAM_PLAYED_IN_TOURNAMENT).append(")\n");
            parameters.add(teamId);
        }
        if (from != null) {
            scope.append(" and coalesce(mg.started_at, m.started_at) >= ?\n");
            parameters.add(from);
        }
        if (to != null) {
            scope.append(" and coalesce(mg.started_at, m.started_at) < ?\n");
            parameters.add(to);
        }
        parameters.add(teamId);

        StringBuilder metrics = new StringBuilder();
        for (TeamBenchmarkMetric metric : TeamBenchmarkMetric.values()) {
            metrics.append(",\n  ").append(metric.valueSql()).append(" as ").append(metric.key())
                    .append(",\n  ").append(metric.gamesSql()).append("::integer as ").append(metric.key())
                    .append("_games");
        }

        return jdbcTemplate.query(
                """
                with eligible as (
                  select mg.id as game_id
                  from public.match_games mg
                  join public.matches m on m.id = mg.match_id
                  join public.tournaments t on t.id = m.tournament_id
                  where mg.status <> 'cancelled'
                    and m.status <> 'cancelled'
                    and mg.winner_team_id is not null
                    and coalesce(mg.started_at, m.started_at) is not null
                    and (select count(*) from public.match_players c where c.match_game_id = mg.id) = 10
                """ + scope + """
                ),
                rows as (
                  select
                    mp.profile_id,
                    mp.position,
                    mp.team_id,
                    mp.match_game_id,
                    coalesce(mg.duration_seconds, mp.duration_seconds) / 60.0 as minutes,
                    mp.gold_per_min,
                    mp.xp_per_min,
                    mp.kills,
                    mp.deaths,
                    mp.assists,
                    mp.last_hits,
                    mp.hero_damage,
                    mp.tower_damage,
                    mp.lane_efficiency_pct,
                    mp.teamfight_participation
                  from eligible e
                  join public.match_games mg on mg.id = e.game_id
                  join public.match_players mp on mp.match_game_id = e.game_id
                  where mp.profile_id is not null
                    and mp.position is not null
                    and mp.position_confidence in ('medium', 'high')
                    and coalesce(mg.duration_seconds, mp.duration_seconds) > 0
                )
                select
                  r.profile_id,
                  coalesce(p.display_name, p.nickname, 'Unknown player') as display_name,
                  r.position,
                  count(distinct r.match_game_id)::integer as games,
                  count(distinct r.match_game_id) filter (where r.team_id = ?)::integer as team_games"""
                        + metrics + """

                from rows r
                join public.profiles p on p.id = r.profile_id
                group by r.profile_id, p.display_name, p.nickname, r.position
                """,
                this::mapCohortEntry,
                parameters.toArray());
    }

    private PersonalBenchmarkValue mapPersonalValue(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PersonalBenchmarkValue(
                resultSet.getObject("game_key", UUID.class),
                resultSet.getObject("played_at", OffsetDateTime.class),
                resultSet.getString("key"),
                resultSet.getBigDecimal("pct"),
                resultSet.getBigDecimal("raw"));
    }

    private BenchmarkCohortEntry mapCohortEntry(ResultSet resultSet, int rowNumber) throws SQLException {
        Map<TeamBenchmarkMetric, BenchmarkCohortEntry.MetricValue> values = new EnumMap<>(TeamBenchmarkMetric.class);
        for (TeamBenchmarkMetric metric : TeamBenchmarkMetric.values()) {
            BigDecimal value = resultSet.getBigDecimal(metric.key());
            values.put(metric, new BenchmarkCohortEntry.MetricValue(value, resultSet.getInt(metric.key() + "_games")));
        }
        return new BenchmarkCohortEntry(
                resultSet.getObject("profile_id", UUID.class),
                resultSet.getString("display_name"),
                resultSet.getInt("position"),
                resultSet.getInt("games"),
                resultSet.getInt("team_games"),
                values);
    }
}
