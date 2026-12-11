package si.um.feri.dotaops.backend.replay;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Idempotent writes of the replayed season's structure: profiles, teams, memberships, tournaments, registrations,
 * roster snapshots, series and their locked slots. Every row has a deterministic id from {@link ReplayNaming}, so a
 * rerun updates rows in place. Games and their imports are not written here: they go through the linked-import
 * path ({@code LinkedMatchImportService.linkTrusted}) and the import worker.
 */
@Repository
public class ReplayRepository {

    private final JdbcTemplate jdbcTemplate;

    public ReplayRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // Profiles

    public void upsertBotProfile(UUID botId) {
        jdbcTemplate.update(
                """
                insert into public.profiles (id, auth_user_id, nickname, display_name, role, bio)
                values (?, null, 'replay-bot', 'Replay bot', 'admin',
                        'System profile that owns the replayed professional season. It has no login.')
                on conflict (id) do update
                set role = 'admin',
                    updated_at = now()
                """,
                botId);
    }

    public Optional<UUID> findProfileIdByAccount(long accountId) {
        return jdbcTemplate.query(
                "select id from public.profiles where opendota_account_id = ?",
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                accountId).stream().findFirst();
    }

    public boolean nicknameTaken(String nickname, UUID exceptProfileId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists (select 1 from public.profiles where lower(nickname) = lower(?) and id <> ?)",
                Boolean.class,
                nickname,
                exceptProfileId));
    }

    public void upsertPlayerProfile(UUID profileId, String nickname, String handle, long accountId, String dataset) {
        jdbcTemplate.update(
                """
                insert into public.profiles (id, auth_user_id, nickname, display_name, role, opendota_account_id, bio)
                values (?, null, ?, ?, 'player', ?, ?)
                on conflict (id) do update
                set nickname = excluded.nickname,
                    display_name = excluded.display_name,
                    opendota_account_id = excluded.opendota_account_id,
                    bio = excluded.bio,
                    updated_at = now()
                """,
                profileId,
                nickname,
                handle,
                accountId,
                "Professional player replayed from OpenDota (%s). Placeholder profile without a login.".formatted(dataset));
        jdbcTemplate.update(
                """
                insert into public.profile_external_accounts (
                  profile_id, provider, provider_account_id, display_name, profile_url, metadata
                )
                values (?, 'opendota', ?, ?, ?, jsonb_build_object('dataset', cast(? as text), 'source', 'replay'))
                on conflict (provider, provider_account_id) do nothing
                """,
                profileId,
                Long.toString(accountId),
                handle,
                "https://www.opendota.com/players/" + accountId,
                dataset);
    }

    // Teams and memberships

    public Optional<UUID> findTeamIdByOpendotaId(long opendotaTeamId) {
        return jdbcTemplate.query(
                "select id from public.teams where opendota_team_id = ?",
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                opendotaTeamId).stream().findFirst();
    }

    public boolean teamNameTaken(String name, UUID exceptTeamId) {
        return exists("select exists (select 1 from public.teams where name = ? and id <> ?)", name, exceptTeamId);
    }

    public boolean teamSlugTaken(String slug, UUID exceptTeamId) {
        return exists("select exists (select 1 from public.teams where slug = ? and id <> ?)", slug, exceptTeamId);
    }

    public void upsertTeam(
            UUID teamId,
            String name,
            String tag,
            String slug,
            String logoUrl,
            long opendotaTeamId,
            UUID captainProfileId,
            String dataset
    ) {
        jdbcTemplate.update(
                """
                insert into public.teams (
                  id, name, tag, slug, captain_profile_id, logo_url, description, created_by, opendota_team_id
                )
                values (?, ?, ?, ?, ?, ?, ?, null, ?)
                on conflict (id) do update
                set name = excluded.name,
                    tag = excluded.tag,
                    slug = excluded.slug,
                    captain_profile_id = excluded.captain_profile_id,
                    logo_url = excluded.logo_url,
                    description = excluded.description,
                    opendota_team_id = excluded.opendota_team_id,
                    disbanded_at = null,
                    updated_at = now()
                """,
                teamId,
                name,
                tag,
                slug,
                captainProfileId,
                logoUrl,
                "Professional Dota 2 team replayed from OpenDota league data (%s).".formatted(dataset),
                opendotaTeamId);
    }

    /** Ids of replay-owned membership rows that the current manifest no longer produces. */
    public List<UUID> findStaleMemberships(Collection<UUID> replayProfileIds, Collection<UUID> currentMemberIds) {
        if (replayProfileIds.isEmpty()) {
            return List.of();
        }

        return jdbcTemplate.query(
                """
                select id
                from public.team_members
                where profile_id = any(cast(? as uuid[]))
                  and not (id = any(cast(? as uuid[])))
                """,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                uuidArray(replayProfileIds),
                uuidArray(currentMemberIds));
    }

    public void deactivateMemberships(Collection<UUID> memberIds) {
        if (!memberIds.isEmpty()) {
            jdbcTemplate.update(
                    "update public.team_members set is_active = false, updated_at = now() where id = any(cast(? as uuid[]))",
                    uuidArray(memberIds));
        }
    }

    public void deleteMemberships(Collection<UUID> memberIds) {
        if (!memberIds.isEmpty()) {
            jdbcTemplate.update("delete from public.team_members where id = any(cast(? as uuid[]))", uuidArray(memberIds));
        }
    }

    public void upsertMembership(
            UUID memberId,
            UUID teamId,
            UUID profileId,
            String memberRole,
            OffsetDateTime joinedAt,
            OffsetDateTime leftAt
    ) {
        jdbcTemplate.update(
                """
                insert into public.team_members (id, team_id, profile_id, member_role, is_active, joined_at, left_at)
                values (?, ?, ?, cast(? as public.dotaops_team_member_role), ?, ?, ?)
                on conflict (id) do update
                set team_id = excluded.team_id,
                    profile_id = excluded.profile_id,
                    member_role = excluded.member_role,
                    is_active = excluded.is_active,
                    joined_at = excluded.joined_at,
                    left_at = excluded.left_at,
                    updated_at = now()
                """,
                memberId,
                teamId,
                profileId,
                memberRole,
                leftAt == null,
                joinedAt,
                leftAt);
    }

    // Tournaments

    public boolean tournamentSlugTaken(String slug, UUID exceptTournamentId) {
        return exists("select exists (select 1 from public.tournaments where slug = ? and id <> ?)", slug, exceptTournamentId);
    }

    public void upsertTournament(
            UUID tournamentId,
            String slug,
            String title,
            UUID ownerProfileId,
            int maxTeams,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            String settingsJson,
            String description
    ) {
        jdbcTemplate.update(
                """
                insert into public.tournaments (
                  id, slug, title, status, format, organizer_profile_id, description, rules, max_teams,
                  starts_at, ends_at, is_public, created_by, timezone, published_at, settings
                )
                values (?, ?, ?, 'finished', 'groups_playoff', ?, ?, null, ?, ?, ?, true, null, 'UTC', ?,
                        cast(? as jsonb))
                on conflict (id) do update
                set slug = excluded.slug,
                    title = excluded.title,
                    status = excluded.status,
                    format = excluded.format,
                    organizer_profile_id = excluded.organizer_profile_id,
                    description = excluded.description,
                    max_teams = excluded.max_teams,
                    starts_at = excluded.starts_at,
                    ends_at = excluded.ends_at,
                    is_public = excluded.is_public,
                    published_at = excluded.published_at,
                    settings = excluded.settings,
                    updated_at = now()
                """,
                tournamentId,
                slug,
                title,
                ownerProfileId,
                description,
                maxTeams,
                startsAt,
                endsAt,
                startsAt,
                settingsJson);
    }

    public boolean profileExists(UUID profileId) {
        return exists("select exists (select 1 from public.profiles where id = ?)", profileId);
    }

    public void upsertStaff(UUID tournamentId, UUID profileId, String staffRole) {
        jdbcTemplate.update(
                """
                insert into public.tournament_staff (id, tournament_id, profile_id, staff_role)
                values (?, ?, ?, cast(? as public.dotaops_tournament_staff_role))
                on conflict (tournament_id, profile_id) do update
                set staff_role = excluded.staff_role,
                    updated_at = now()
                """,
                ReplayNaming.id("tournament-staff:" + tournamentId + ":" + profileId),
                tournamentId,
                profileId,
                staffRole);
    }

    /** Upserts an approved registration and returns its id (an existing registration of the team keeps its id). */
    public UUID upsertRegistration(
            UUID registrationId,
            UUID tournamentId,
            UUID teamId,
            UUID captainProfileId,
            UUID reviewedBy,
            OffsetDateTime reviewedAt,
            String metadataJson
    ) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (
                  id, tournament_id, team_id, captain_profile_id, status, message, reviewed_by, reviewed_at, metadata
                )
                values (?, ?, ?, ?, 'approved', 'Registration replayed from OpenDota league data.', ?, ?,
                        cast(? as jsonb))
                on conflict (tournament_id, team_id) do update
                set captain_profile_id = excluded.captain_profile_id,
                    status = excluded.status,
                    message = excluded.message,
                    reviewed_by = excluded.reviewed_by,
                    reviewed_at = excluded.reviewed_at,
                    metadata = excluded.metadata,
                    updated_at = now()
                returning id
                """,
                UUID.class,
                registrationId,
                tournamentId,
                teamId,
                captainProfileId,
                reviewedBy,
                reviewedAt,
                metadataJson);
    }

    /**
     * Clears the registration's starters and removes members the manifest no longer lists, so the snapshot can be
     * rewritten without tripping the five-starter limit.
     */
    public void resetRosterSnapshot(UUID registrationId, Collection<UUID> keptProfileIds) {
        jdbcTemplate.update(
                """
                delete from public.tournament_registration_members
                where registration_id = ?
                  and (profile_id is null or not (profile_id = any(cast(? as uuid[]))))
                """,
                registrationId,
                uuidArray(keptProfileIds));
        jdbcTemplate.update(
                "update public.tournament_registration_members set is_starter = false where registration_id = ?",
                registrationId);
    }

    public void upsertRosterMember(
            UUID registrationId,
            UUID profileId,
            UUID teamMemberId,
            String memberRole,
            boolean starter
    ) {
        jdbcTemplate.update(
                """
                insert into public.tournament_registration_members (
                  id, registration_id, profile_id, team_member_id, member_role, is_starter
                )
                values (?, ?, ?, ?, cast(? as public.dotaops_team_member_role), ?)
                on conflict (registration_id, profile_id) do update
                set team_member_id = excluded.team_member_id,
                    member_role = excluded.member_role,
                    is_starter = excluded.is_starter,
                    updated_at = now()
                """,
                ReplayNaming.id("registration-member:" + registrationId + ":" + profileId),
                registrationId,
                profileId,
                teamMemberId,
                memberRole,
                starter);
    }

    // Groups

    /**
     * Deletes the groups of a replayed tournament that the manifest no longer lists, and moves each kept group whose
     * sort order changes out of the way first, so that upserting them one by one never puts two groups on one sort
     * order (unique per tournament). A deleted group's series lose their group (foreign key set null) until they are
     * upserted again.
     */
    public void releaseGroups(UUID tournamentId, List<ReplayGroupRow> groups) {
        jdbcTemplate.update(
                "delete from public.tournament_groups where tournament_id = ? and not (id = any(cast(? as uuid[])))",
                tournamentId,
                uuidArray(groups.stream().map(ReplayGroupRow::id).toList()));
        jdbcTemplate.batchUpdate(
                """
                update public.tournament_groups
                set sort_order = sort_order + 1000
                where id = ? and tournament_id = ? and sort_order <> ? and sort_order < 1000
                """,
                groups,
                groups.size(),
                (statement, group) -> {
                    statement.setObject(1, group.id());
                    statement.setObject(2, tournamentId);
                    statement.setInt(3, group.sortOrder());
                });
    }

    /**
     * Upserts a group of a group stage. Its stage and format ({@code round_robin}, {@code gsl} or {@code swiss}) are in
     * {@code settings}, which the public tournament page reads to draw it.
     */
    public void upsertGroup(ReplayGroupRow group) {
        jdbcTemplate.update(
                """
                insert into public.tournament_groups (id, tournament_id, name, sort_order, settings)
                values (?, ?, ?, ?, cast(? as jsonb))
                on conflict (id) do update
                set name = excluded.name,
                    sort_order = excluded.sort_order,
                    settings = excluded.settings
                where (tournament_groups.name, tournament_groups.sort_order, tournament_groups.settings)
                      is distinct from (excluded.name, excluded.sort_order, excluded.settings)
                """,
                group.id(),
                group.tournamentId(),
                group.name(),
                group.sortOrder(),
                group.settingsJson());
    }

    /**
     * Removes every team of a replayed tournament's groups that the manifest puts elsewhere or no longer lists, before
     * any is added: the database keeps a team in one group per tournament, so a team that moves between groups has to
     * leave the old one first.
     */
    public void releaseGroupTeams(UUID tournamentId, List<GroupTeamRow> kept) {
        jdbcTemplate.update(
                """
                delete from public.tournament_group_teams tgt
                using public.tournament_groups tg
                where tg.id = tgt.group_id
                  and tg.tournament_id = ?
                  and not exists (
                    select 1
                    from unnest(cast(? as uuid[]), cast(? as uuid[])) as kept(group_id, team_id)
                    where kept.group_id = tgt.group_id and kept.team_id = tgt.team_id
                  )
                """,
                tournamentId,
                uuidArray(kept.stream().map(GroupTeamRow::groupId).toList()),
                uuidArray(kept.stream().map(GroupTeamRow::teamId).toList()));
    }

    /** Puts a team in its group with its registration. */
    public void upsertGroupTeam(GroupTeamRow row) {
        jdbcTemplate.update(
                """
                insert into public.tournament_group_teams (id, group_id, team_id, registration_id)
                values (?, ?, ?, ?)
                on conflict (group_id, team_id) do update
                set registration_id = excluded.registration_id
                where tournament_group_teams.registration_id is distinct from excluded.registration_id
                """,
                ReplayNaming.id("group-team:" + row.groupId() + ":" + row.teamId()),
                row.groupId(),
                row.teamId(),
                row.registrationId());
    }

    // Series

    public void upsertMatch(ReplayMatchRow match) {
        jdbcTemplate.update(
                """
                insert into public.matches (
                  id, tournament_id, stage_name, group_id, bracket_section, round_name, round_number, bracket_position,
                  series_number, status, scheduled_at, started_at, finished_at, best_of, team_a_id, team_b_id, score_a,
                  score_b, winner_team_id, settings, notes
                )
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'finished', ?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), ?)
                on conflict (id) do update
                set stage_name = excluded.stage_name,
                    group_id = excluded.group_id,
                    bracket_section = excluded.bracket_section,
                    round_name = excluded.round_name,
                    round_number = excluded.round_number,
                    bracket_position = excluded.bracket_position,
                    series_number = excluded.series_number,
                    status = excluded.status,
                    scheduled_at = excluded.scheduled_at,
                    started_at = excluded.started_at,
                    finished_at = excluded.finished_at,
                    best_of = excluded.best_of,
                    team_a_id = excluded.team_a_id,
                    team_b_id = excluded.team_b_id,
                    score_a = excluded.score_a,
                    score_b = excluded.score_b,
                    winner_team_id = excluded.winner_team_id,
                    settings = excluded.settings,
                    notes = excluded.notes,
                    updated_at = now()
                """,
                match.id(),
                match.tournamentId(),
                match.stageName(),
                match.groupId(),
                match.bracketSection(),
                match.roundName(),
                match.roundNumber(),
                match.bracketPosition(),
                match.seriesNumber(),
                match.startedAt(),
                match.startedAt(),
                match.finishedAt(),
                match.bestOf(),
                match.teamAId(),
                match.teamBId(),
                match.scoreA(),
                match.scoreB(),
                match.winnerTeamId(),
                match.settingsJson(),
                match.notes());
        upsertLockedSlot(match.id(), "team_a", match.teamAId(), match.registrationAId(), match.sourceA());
        upsertLockedSlot(match.id(), "team_b", match.teamBId(), match.registrationBId(), match.sourceB());
    }

    /**
     * Clears the bracket position of each listed series whose section, round or position changes, so that upserting
     * them one by one never puts two series in one place of the unique index (V48, V54) on the way.
     */
    public void releaseMovedBracketPositions(List<ReplayMatchRow> matches) {
        jdbcTemplate.batchUpdate(
                """
                update public.matches
                set bracket_position = null
                where id = ?
                  and bracket_position is not null
                  and (bracket_section, round_number, bracket_position) is distinct from (?, ?, ?)
                """,
                matches,
                matches.size(),
                (statement, match) -> {
                    statement.setObject(1, match.id());
                    statement.setString(2, match.bracketSection());
                    statement.setInt(3, match.roundNumber());
                    statement.setInt(4, match.bracketPosition());
                });
    }

    /**
     * Deletes the series of a replayed tournament that the manifest no longer lists (for example after the manifest
     * joined a stray game to its series). Their games, imports and player rows go with them (foreign-key cascade).
     *
     * @return how many series were deleted
     */
    public int deleteMatchesOutside(UUID tournamentId, Collection<UUID> matchIds) {
        return jdbcTemplate.update(
                "delete from public.matches where tournament_id = ? and not (id = any(cast(? as uuid[])))",
                tournamentId,
                uuidArray(matchIds));
    }

    /**
     * A replayed slot is locked to the team that played. In a derived bracket it also names the series the team came
     * from ({@code winner} or {@code loser} of it); otherwise it is a manual slot.
     */
    private void upsertLockedSlot(UUID matchId, String slot, UUID teamId, UUID registrationId, SlotSource source) {
        jdbcTemplate.update(
                """
                insert into public.match_slots (
                  id, match_id, slot, source_type, source_match_id, team_id, source_registration_id, is_locked
                )
                values (?, ?, cast(? as public.dotaops_match_slot), cast(? as public.dotaops_match_slot_source), ?, ?, ?,
                        true)
                on conflict (match_id, slot) do update
                set source_type = excluded.source_type,
                    team_id = excluded.team_id,
                    source_match_id = excluded.source_match_id,
                    source_registration_id = excluded.source_registration_id,
                    is_locked = true,
                    updated_at = now()
                """,
                ReplayNaming.id("match-slot:" + matchId + ":" + slot),
                matchId,
                slot,
                source == null ? "manual" : source.type(),
                source == null ? null : source.matchId(),
                teamId,
                registrationId);
    }

    // Verification

    /** The stored state of each replayed game, keyed by Dota match id. */
    public List<StoredGame> findStoredGames(Collection<String> dotaMatchIds) {
        if (dotaMatchIds.isEmpty()) {
            return List.of();
        }

        return jdbcTemplate.query(
                """
                select mg.dota_match_id,
                       mi.status::text as import_status,
                       mi.error_code,
                       winner.opendota_team_id as winner_opendota_team_id,
                       radiant.opendota_team_id as radiant_opendota_team_id,
                       mg.side_source,
                       (select count(*) from public.match_players mp where mp.match_game_id = mg.id) as players,
                       (select count(*) from public.match_players mp
                         where mp.match_game_id = mg.id and mp.hero_id is null) as players_without_hero
                from public.match_games mg
                left join public.match_imports mi on mi.match_game_id = mg.id
                left join public.teams winner on winner.id = mg.winner_team_id
                left join public.teams radiant on radiant.id = mg.radiant_team_id
                where mg.dota_match_id = any(cast(? as text[]))
                """,
                (rs, rowNum) -> new StoredGame(
                        rs.getString("dota_match_id"),
                        rs.getString("import_status"),
                        rs.getString("error_code"),
                        (Long) rs.getObject("winner_opendota_team_id"),
                        (Long) rs.getObject("radiant_opendota_team_id"),
                        rs.getString("side_source"),
                        rs.getInt("players"),
                        rs.getInt("players_without_hero")),
                textArray(dotaMatchIds));
    }

    public record StoredGame(
            String dotaMatchId,
            String importStatus,
            String errorCode,
            Long winnerOpendotaTeamId,
            Long radiantOpendotaTeamId,
            String sideSource,
            int players,
            int playersWithoutHero
    ) {
    }

    /** A group of a replayed group stage; {@code settingsJson} holds its stage and format. */
    public record ReplayGroupRow(UUID id, UUID tournamentId, String name, int sortOrder, String settingsJson) {
    }

    /** A team in a replayed group, with its registration in the tournament. */
    public record GroupTeamRow(UUID groupId, UUID teamId, UUID registrationId) {
    }

    public record ReplayMatchRow(
            UUID id,
            UUID tournamentId,
            String stageName,
            /** The series' group in a group stage; null elsewhere. */
            UUID groupId,
            String bracketSection,
            String roundName,
            int roundNumber,
            int bracketPosition,
            int seriesNumber,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            int bestOf,
            UUID teamAId,
            UUID teamBId,
            UUID registrationAId,
            UUID registrationBId,
            int scoreA,
            int scoreB,
            UUID winnerTeamId,
            SlotSource sourceA,
            SlotSource sourceB,
            String settingsJson,
            String notes
    ) {
    }

    /** The earlier series a bracket slot's team came from: {@code winner} or {@code loser} of it. */
    public record SlotSource(String type, UUID matchId) {
    }

    private boolean exists(String sql, Object... args) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(sql, Boolean.class, args));
    }

    private static String uuidArray(Collection<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
    }

    private static String textArray(Collection<String> values) {
        // Dota match ids are digits only, so no quoting is needed inside the array literal.
        return values.stream().collect(Collectors.joining(",", "{", "}"));
    }
}
