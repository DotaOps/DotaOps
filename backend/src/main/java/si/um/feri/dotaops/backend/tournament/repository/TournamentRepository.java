package si.um.feri.dotaops.backend.tournament.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.mapper.TournamentSettingsMapper;

@Repository
public class TournamentRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TournamentSettingsMapper settingsMapper;

    public TournamentRepository(
            JdbcTemplate jdbcTemplate,
            TournamentSettingsMapper settingsMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.settingsMapper = settingsMapper;
    }

    public boolean hasCompetitionSetup(UUID tournamentId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (select 1 from public.matches where tournament_id = ?)
                    or exists (select 1 from public.tournament_groups where tournament_id = ?)
                """, Boolean.class, tournamentId, tournamentId));
    }

    public boolean rosterLocked(UUID tournamentId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (
                  select 1 from public.matches m where m.tournament_id = ? and (
                    m.group_id is not null or (
                      exists (select 1 from public.match_slots slot where slot.match_id = m.id)
                      and (
                        m.status in ('live', 'cancelled')
                        or (m.status = 'finished' and not exists (
                          select 1 from public.match_slots s where s.match_id = m.id and s.source_type = 'bye'
                        ))
                        or m.dota_match_id is not null
                        or exists (select 1 from public.match_games mg where mg.match_id = m.id)
                        or exists (select 1 from public.match_imports mi where mi.match_id = m.id)
                      )
                    )
                  )
                )
                """, Boolean.class, tournamentId));
    }

    public boolean hasMissingCheckIns(UUID tournamentId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (
                  select 1 from public.tournament_registrations r join public.teams t on t.id = r.team_id
                  where r.tournament_id = ? and r.status = 'approved'
                    and t.disbanded_at is null and r.checked_in_at is null
                )
                """, Boolean.class, tournamentId));
    }

    public boolean bracketRosterChanged(UUID tournamentId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                with seeded as (
                  select s.team_id from public.match_slots s join public.matches m on m.id = s.match_id
                  where m.tournament_id = ? and m.group_id is null and m.round_number = 1
                    and s.source_type = 'seed'
                ), approved as (
                  select r.team_id from public.tournament_registrations r join public.teams t on t.id = r.team_id
                  where r.tournament_id = ? and r.status = 'approved' and t.disbanded_at is null
                )
                select exists (select 1 from seeded) and exists (
                  select 1 from seeded full join approved using (team_id)
                  where seeded.team_id is null or approved.team_id is null
                )
                """, Boolean.class, tournamentId, tournamentId));
    }

    public Optional<Tournament> resetCompetition(UUID tournamentId) {
        // Keep registration decisions and check-ins, including when their original windows have closed.
        jdbcTemplate.update("""
                delete from public.notification_outbox n using public.matches m
                where m.tournament_id = ? and n.payload->>'matchId' = m.id::text
                """, tournamentId);
        deleteMatchSlots(tournamentId);
        jdbcTemplate.update("delete from public.matches where tournament_id = ?", tournamentId);
        jdbcTemplate.update("delete from public.tournament_groups where tournament_id = ?", tournamentId);
        return jdbcTemplate.query("""
                update public.tournaments
                set status = 'published', updated_at = now()
                where id = ? and status = 'live'
                """ + returningTournamentSql(), this::mapTournament, tournamentId).stream().findFirst();
    }

    public void deleteTournament(UUID tournamentId) {
        // Remove dependent slot and registration references before their source rows cascade.
        jdbcTemplate.update("delete from public.notification_outbox where payload->>'tournamentId' = ?", tournamentId.toString());
        deleteMatchSlots(tournamentId);
        jdbcTemplate.update("""
                delete from public.tournament_group_teams t using public.tournament_groups g
                where t.group_id = g.id and g.tournament_id = ?
                """, tournamentId);
        jdbcTemplate.update("delete from public.tournaments where id = ?", tournamentId);
    }

    private void deleteMatchSlots(UUID tournamentId) {
        jdbcTemplate.update("""
                delete from public.match_slots s using public.matches m
                where s.match_id = m.id and m.tournament_id = ?
                """, tournamentId);
    }

    public List<Tournament> findPublicVisible(String search, int size, long offset) {
        String normalizedSearch = normalizeSearch(search);

        return jdbcTemplate.query(
                selectTournamentSql() + """
                where """ + PublicTournamentVisibility.sqlCondition("t") + """
                  and (
                    cast(? as text) is null
                    or t.title ilike '%' || cast(? as text) || '%'
                    or t.slug ilike '%' || cast(? as text) || '%'
                    or t.description ilike '%' || cast(? as text) || '%'
                  )
                order by t.starts_at asc, t.created_at desc, t.id desc
                limit ? offset ?
                """,
                this::mapTournament,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                size,
                offset);
    }

    public long countPublicVisible(String search) {
        String normalizedSearch = normalizeSearch(search);
        Long count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from public.tournaments t
                where """ + PublicTournamentVisibility.sqlCondition("t") + """
                  and (
                    cast(? as text) is null
                    or t.title ilike '%' || cast(? as text) || '%'
                    or t.slug ilike '%' || cast(? as text) || '%'
                    or t.description ilike '%' || cast(? as text) || '%'
                  )
                """,
                Long.class,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch);

        return count == null ? 0 : count;
    }

    public Optional<Tournament> findPublicBySlug(String slug) {
        return jdbcTemplate.query(
                        selectTournamentSql() + """
                        where t.slug = ?
                          and """ + PublicTournamentVisibility.sqlCondition("t") + """
                        limit 1
                        """,
                        this::mapTournament,
                        slug)
                .stream()
                .findFirst();
    }

    public Optional<Tournament> findPublicById(UUID tournamentId) {
        return jdbcTemplate.query(
                        selectTournamentSql() + """
                        where t.id = ?
                          and """ + PublicTournamentVisibility.sqlCondition("t") + """
                        limit 1
                        """,
                        this::mapTournament,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public List<Tournament> findAccessible(UUID profileId, boolean admin, String search, int size, long offset) {
        String normalizedSearch = normalizeSearch(search);

        return jdbcTemplate.query(
                selectTournamentSql() + """
                where (
                    ? = true
                    or t.organizer_profile_id = ?
                    or exists (
                      select 1
                      from public.tournament_staff ts
                      where ts.tournament_id = t.id
                        and ts.profile_id = ?
                    )
                  )
                  and (
                    cast(? as text) is null
                    or t.title ilike '%' || cast(? as text) || '%'
                    or t.slug ilike '%' || cast(? as text) || '%'
                    or t.description ilike '%' || cast(? as text) || '%'
                  )
                order by t.updated_at desc, t.created_at desc, t.id desc
                limit ? offset ?
                """,
                this::mapTournament,
                admin,
                profileId,
                profileId,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                size,
                offset);
    }

    public long countAccessible(UUID profileId, boolean admin, String search) {
        String normalizedSearch = normalizeSearch(search);
        Long count = jdbcTemplate.queryForObject(
                """
                select count(*)
                from public.tournaments t
                where (
                    ? = true
                    or t.organizer_profile_id = ?
                    or exists (
                      select 1
                      from public.tournament_staff ts
                      where ts.tournament_id = t.id
                        and ts.profile_id = ?
                    )
                  )
                  and (
                    cast(? as text) is null
                    or t.title ilike '%' || cast(? as text) || '%'
                    or t.slug ilike '%' || cast(? as text) || '%'
                    or t.description ilike '%' || cast(? as text) || '%'
                  )
                """,
                Long.class,
                admin,
                profileId,
                profileId,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch,
                normalizedSearch);

        return count == null ? 0 : count;
    }

    public Optional<Tournament> findById(UUID tournamentId) {
        return jdbcTemplate.query(
                        selectTournamentSql() + "where t.id = ? limit 1",
                        this::mapTournament,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public boolean canManage(UUID tournamentId, UUID profileId, boolean admin) {
        if (admin) {
            return true;
        }

        Boolean canManage = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.tournaments t
                  where t.id = ?
                    and (
                      t.organizer_profile_id = ?
                      or exists (
                        select 1
                        from public.tournament_staff ts
                        where ts.tournament_id = t.id
                          and ts.profile_id = ?
                          and ts.staff_role in ('owner', 'organizer')
                      )
                    )
                )
                """,
                Boolean.class,
                tournamentId,
                profileId,
                profileId);

        return Boolean.TRUE.equals(canManage);
    }

    public Map<UUID, TournamentStaffRole> findStaffRoles(UUID profileId, List<UUID> tournamentIds) {
        if (tournamentIds.isEmpty()) return Map.of();
        return jdbcTemplate.query(
                """
                select tournament_id, staff_role::text
                from public.tournament_staff
                where profile_id = ? and tournament_id = any (?)
                """,
                statement -> {
                    statement.setObject(1, profileId);
                    statement.setArray(2, statement.getConnection().createArrayOf("uuid", tournamentIds.toArray()));
                },
                result -> {
                    Map<UUID, TournamentStaffRole> roles = new HashMap<>();
                    while (result.next()) {
                        roles.put(result.getObject("tournament_id", UUID.class),
                                TournamentStaffRole.fromDatabaseValue(result.getString("staff_role")));
                    }
                    return roles;
                });
    }

    public boolean hasStaffRole(UUID tournamentId, UUID profileId, TournamentStaffRole role) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1 from public.tournament_staff
                  where tournament_id = ? and profile_id = ?
                    and staff_role = cast(? as public.dotaops_tournament_staff_role)
                )
                """,
                Boolean.class,
                tournamentId, profileId, role.databaseValue()));
    }

    public void lockForUpdate(UUID tournamentId) {
        jdbcTemplate.queryForList(
                "select id from public.tournaments where id = ? for update",
                UUID.class,
                tournamentId);
    }

    public Tournament create(CreateTournamentCommand command) {
        Tournament tournament = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug,
                  title,
                  status,
                  format,
                  organizer_profile_id,
                  description,
                  rules,
                  prize_pool,
                  max_teams,
                  starts_at,
                  ends_at,
                  registration_opens_at,
                  registration_closes_at,
                  is_public,
                  created_by,
                  timezone,
                  check_in_opens_at,
                  check_in_closes_at,
                  settings
                )
                values (
                  ?,
                  ?,
                  'draft',
                  cast(? as public.dotaops_tournament_format),
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  false,
                  ?,
                  ?,
                  ?,
                  ?,
                  cast(? as jsonb)
                )
                """ + returningTournamentSql(),
                this::mapTournament,
                command.slug(),
                command.title(),
                command.format().databaseValue(),
                command.organizerProfileId(),
                command.description(),
                command.rules(),
                command.prizePool(),
                command.maxTeams(),
                command.startsAt(),
                command.endsAt(),
                command.registrationOpensAt(),
                command.registrationClosesAt(),
                command.createdBy(),
                command.timezone(),
                command.checkInOpensAt(),
                command.checkInClosesAt(),
                command.settingsJson());

        jdbcTemplate.update(
                """
                insert into public.tournament_staff (tournament_id, profile_id, staff_role)
                values (?, ?, 'owner')
                on conflict (tournament_id, profile_id) do nothing
                """,
                tournament.id(),
                command.organizerProfileId());

        return findById(tournament.id()).orElse(tournament);
    }

    public Optional<Tournament> update(UUID tournamentId, UpdateTournamentCommand command) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set
                          title = case when ? then ? else title end,
                          slug = case when ? then ? else slug end,
                          format = case when ? then cast(? as public.dotaops_tournament_format) else format end,
                          description = case when ? then ? else description end,
                          rules = case when ? then ? else rules end,
                          prize_pool = case when ? then ? else prize_pool end,
                          max_teams = case when ? then ? else max_teams end,
                          starts_at = case when ? then ? else starts_at end,
                          ends_at = case when ? then ? else ends_at end,
                          registration_opens_at = case when ? then ? else registration_opens_at end,
                          registration_closes_at = case when ? then ? else registration_closes_at end,
                          timezone = case when ? then ? else timezone end,
                          check_in_opens_at = case when ? then ? else check_in_opens_at end,
                          check_in_closes_at = case when ? then ? else check_in_closes_at end,
                          settings = case when ? then cast(? as jsonb) else settings end,
                          updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        command.titlePresent(),
                        command.title(),
                        command.slugPresent(),
                        command.slug(),
                        command.formatPresent(),
                        command.format() == null ? null : command.format().databaseValue(),
                        command.descriptionPresent(),
                        command.description(),
                        command.rulesPresent(),
                        command.rules(),
                        command.prizePoolPresent(),
                        command.prizePool(),
                        command.maxTeamsPresent(),
                        command.maxTeams(),
                        command.startsAtPresent(),
                        command.startsAt(),
                        command.endsAtPresent(),
                        command.endsAt(),
                        command.registrationOpensAtPresent(),
                        command.registrationOpensAt(),
                        command.registrationClosesAtPresent(),
                        command.registrationClosesAt(),
                        command.timezonePresent(),
                        command.timezone(),
                        command.checkInOpensAtPresent(),
                        command.checkInOpensAt(),
                        command.checkInClosesAtPresent(),
                        command.checkInClosesAt(),
                        command.settingsPresent(),
                        command.settingsJson(),
                        tournamentId)
                .stream()
                .findFirst();
    }

    /** Sets or clears (null) the tournament photo URL. */
    public Optional<Tournament> updateImageUrl(UUID tournamentId, String imageUrl) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set
                          image_url = ?,
                          updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        imageUrl,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public Optional<Tournament> publish(UUID tournamentId) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set
                          status = 'published',
                          is_public = true,
                          published_at = coalesce(published_at, now()),
                          updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public Optional<Tournament> start(UUID tournamentId) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set status = 'live', updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public Optional<Tournament> finish(UUID tournamentId, OffsetDateTime finishedAt) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set status = 'finished', ends_at = greatest(starts_at, ?), updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        finishedAt,
                        tournamentId)
                .stream()
                .findFirst();
    }

    public Optional<Tournament> archive(UUID tournamentId) {
        return jdbcTemplate.query(
                        """
                        update public.tournaments
                        set
                          status = 'archived',
                          is_public = false,
                          updated_at = now()
                        where id = ?
                        """ + returningTournamentSql(),
                        this::mapTournament,
                        tournamentId)
                .stream()
                .findFirst();
    }

    private String selectTournamentSql() {
        return """
                select
                  t.id,
                  t.slug,
                  t.title,
                  t.status::text as status,
                  t.format::text as format,
                  t.organizer_profile_id,
                  p.nickname as organizer_nickname,
                  t.description,
                  t.rules,
                  t.prize_pool,
                  t.max_teams,
                  t.starts_at,
                  t.ends_at,
                  t.registration_opens_at,
                  t.registration_closes_at,
                  t.is_public,
                  t.created_by,
                  t.timezone,
                  t.check_in_opens_at,
                  t.check_in_closes_at,
                  t.published_at,
                  t.settings::text as settings,
                  (
                    select count(*)
                    from public.tournament_registrations tr
                    where tr.tournament_id = t.id
                      and tr.status = 'approved'
                  ) as registrations_count,
                  t.created_at,
                  t.updated_at,
                  t.image_url
                from public.tournaments t
                left join public.profiles p on p.id = t.organizer_profile_id
                """;
    }

    private String returningTournamentSql() {
        return """
                returning
                  id,
                  slug,
                  title,
                  status::text as status,
                  format::text as format,
                  organizer_profile_id,
                  (
                    select p.nickname
                    from public.profiles p
                    where p.id = organizer_profile_id
                  ) as organizer_nickname,
                  description,
                  rules,
                  prize_pool,
                  max_teams,
                  starts_at,
                  ends_at,
                  registration_opens_at,
                  registration_closes_at,
                  is_public,
                  created_by,
                  timezone,
                  check_in_opens_at,
                  check_in_closes_at,
                  published_at,
                  settings::text as settings,
                  (
                    select count(*)
                    from public.tournament_registrations tr
                    where tr.tournament_id = public.tournaments.id
                      and tr.status = 'approved'
                  ) as registrations_count,
                  created_at,
                  updated_at,
                  image_url
                """;
    }

    private Tournament mapTournament(ResultSet resultSet, int rowNumber) throws SQLException {
        TournamentFormat format = TournamentFormat.fromDatabaseValue(resultSet.getString("format"));
        int maxTeams = resultSet.getInt("max_teams");

        return new Tournament(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("slug"),
                resultSet.getString("title"),
                TournamentStatus.fromDatabaseValue(resultSet.getString("status")),
                format,
                resultSet.getObject("organizer_profile_id", UUID.class),
                resultSet.getString("organizer_nickname"),
                resultSet.getString("description"),
                resultSet.getString("rules"),
                resultSet.getString("prize_pool"),
                maxTeams,
                resultSet.getObject("starts_at", OffsetDateTime.class),
                resultSet.getObject("ends_at", OffsetDateTime.class),
                resultSet.getObject("registration_opens_at", OffsetDateTime.class),
                resultSet.getObject("registration_closes_at", OffsetDateTime.class),
                resultSet.getBoolean("is_public"),
                resultSet.getObject("created_by", UUID.class),
                resultSet.getString("timezone"),
                resultSet.getObject("check_in_opens_at", OffsetDateTime.class),
                resultSet.getObject("check_in_closes_at", OffsetDateTime.class),
                resultSet.getObject("published_at", OffsetDateTime.class),
                settingsMapper.fromJson(resultSet.getString("settings"), format, maxTeams),
                resultSet.getLong("registrations_count"),
                resultSet.getObject("created_at", OffsetDateTime.class),
                resultSet.getObject("updated_at", OffsetDateTime.class),
                resultSet.getString("image_url"));
    }

    private String normalizeSearch(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }

        return search.trim();
    }
}
