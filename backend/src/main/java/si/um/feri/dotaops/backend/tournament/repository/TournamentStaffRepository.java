package si.um.feri.dotaops.backend.tournament.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;

@Repository
public class TournamentStaffRepository {

    private final JdbcTemplate jdbcTemplate;

    public TournamentStaffRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<StaffMember> findByTournamentId(UUID tournamentId, UUID ownerProfileId) {
        return jdbcTemplate.query(
                """
                select p.id as profile_id, p.nickname, 'owner' as staff_role
                from public.profiles p
                where p.id = ?
                union all
                select s.profile_id, p.nickname, s.staff_role::text
                from public.tournament_staff s
                join public.profiles p on p.id = s.profile_id
                where s.tournament_id = ?
                  and s.profile_id is distinct from ?
                order by staff_role, nickname, profile_id
                """,
                (result, row) -> new StaffMember(
                        result.getObject("profile_id", UUID.class),
                        result.getString("nickname"),
                        result.getString("staff_role")),
                ownerProfileId,
                tournamentId,
                ownerProfileId);
    }

    public boolean add(UUID tournamentId, UUID profileId, TournamentStaffRole role) {
        return jdbcTemplate.update(
                """
                insert into public.tournament_staff (tournament_id, profile_id, staff_role)
                values (?, ?, cast(? as public.dotaops_tournament_staff_role))
                on conflict (tournament_id, profile_id) do nothing
                """,
                tournamentId,
                profileId,
                role.databaseValue()) > 0;
    }

    public boolean remove(UUID tournamentId, UUID profileId) {
        return jdbcTemplate.update(
                """
                delete from public.tournament_staff
                where tournament_id = ? and profile_id = ? and staff_role <> 'owner'
                """,
                tournamentId,
                profileId) > 0;
    }

    public record StaffMember(UUID profileId, String nickname, String role) {
    }
}
