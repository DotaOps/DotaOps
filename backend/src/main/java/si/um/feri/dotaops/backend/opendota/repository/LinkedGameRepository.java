package si.um.feri.dotaops.backend.opendota.repository;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.opendota.service.GameSideResolver.TeamEvidence;

/** Reads what side resolution needs about a game that is linked to a tournament match (#157). */
@Repository
public class LinkedGameRepository {

    private final JdbcTemplate jdbcTemplate;

    public LinkedGameRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * The linked match's teams with their OpenDota team ids and registration roster snapshots, plus the
     * organizer's explicit Radiant pick if there is one. Empty for a standalone game or a match without both teams.
     */
    public Optional<LinkedGameContext> findContext(UUID matchGameId) {
        return jdbcTemplate.query(
                        """
                        select
                          m.tournament_id,
                          m.team_a_id,
                          ta.opendota_team_id as team_a_opendota_id,
                          m.team_b_id,
                          tb.opendota_team_id as team_b_opendota_id,
                          case when mg.side_source = 'organizer' then mg.radiant_team_id end as explicit_radiant_team_id
                        from public.match_games mg
                        join public.matches m on m.id = mg.match_id
                        join public.teams ta on ta.id = m.team_a_id
                        join public.teams tb on tb.id = m.team_b_id
                        where mg.id = ?
                        """,
                        (resultSet, rowNumber) -> {
                            UUID tournamentId = resultSet.getObject("tournament_id", UUID.class);
                            UUID teamA = resultSet.getObject("team_a_id", UUID.class);
                            UUID teamB = resultSet.getObject("team_b_id", UUID.class);
                            return new LinkedGameContext(
                                    new TeamEvidence(
                                            teamA,
                                            nullableLong(resultSet.getObject("team_a_opendota_id")),
                                            rosterAccountIds(tournamentId, teamA)),
                                    new TeamEvidence(
                                            teamB,
                                            nullableLong(resultSet.getObject("team_b_opendota_id")),
                                            rosterAccountIds(tournamentId, teamB)),
                                    resultSet.getObject("explicit_radiant_team_id", UUID.class));
                        },
                        matchGameId)
                .stream()
                .findFirst();
    }

    private Set<Long> rosterAccountIds(UUID tournamentId, UUID teamId) {
        return new HashSet<>(jdbcTemplate.queryForList(
                """
                select distinct p.opendota_account_id
                from public.tournament_registrations tr
                join public.tournament_registration_members trm on trm.registration_id = tr.id
                join public.profiles p on p.id = trm.profile_id
                where tr.tournament_id = ?
                  and tr.team_id = ?
                  and tr.status <> 'rejected'
                  and p.opendota_account_id is not null
                """,
                Long.class,
                tournamentId,
                teamId));
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    public record LinkedGameContext(TeamEvidence teamA, TeamEvidence teamB, UUID explicitRadiantTeamId) {
    }
}
