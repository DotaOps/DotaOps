package si.um.feri.dotaops.backend.integration;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The database applies the same public rule as the backend (task 06 / #145): a tournament, everything under it and the
 * anon-readable analytics views are public only when the tournament is flagged public and
 * {@link TournamentStatus#isPublicVisible()} allows its status. Tournament staff and captains keep their own access to
 * the tables. Every status of the Java enum is checked against the database, so the SQL status list cannot drift from
 * the backend. Each test runs in a rolled-back transaction.
 *
 * <p>The views are checked in one test for all statuses: once by the backend role, which bypasses RLS, so only the
 * view's own condition applies (this is also what staff see), and once as anon. Reading v_player_metrics,
 * v_team_metrics, v_hero_metrics or v_tournament_metrics through RLS runs the RLS functions on every player row in the
 * database (the views join players to matches through coalesce, and v_tournament_metrics materializes its CTE). That
 * takes seconds per query on the shared local database, and as authenticated it sometimes fails there with a bogus
 * "invalid input syntax for type uuid" from auth.uid(), before and after V40 alike. So views are not read as
 * authenticated here. public_match_import_status is not read either: anon and authenticated cannot read it at all,
 * because its error_code column is not granted to them.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class PublicTournamentLifecycleDatabaseIntegrationTest extends PostgresIntegrationTestSupport {

    /** The fixture's rows in each table anon can reach, by the column that ties them to the fixture. */
    private static final List<Read> TABLES = List.of(
            new Read("tournaments", "id", Fixture::tournamentId, 1),
            new Read("tournament_staff", "tournament_id", Fixture::tournamentId, 1),
            new Read("tournament_groups", "tournament_id", Fixture::tournamentId, 1),
            new Read("tournament_group_teams", "group_id", Fixture::groupId, 2),
            new Read("tournament_registrations", "tournament_id", Fixture::tournamentId, 2),
            new Read("matches", "tournament_id", Fixture::tournamentId, 1),
            new Read("match_games", "match_id", Fixture::matchId, 1),
            new Read("match_imports", "match_id", Fixture::matchId, 1),
            new Read("match_players", "match_id", Fixture::matchId, 2));

    /** The anon-readable analytics views, each with a tournament_id column. */
    private static final List<String> VIEWS = List.of(
            "v_group_standings",
            "v_player_metrics",
            "v_team_metrics",
            "v_hero_metrics",
            "v_tournament_metrics");

    @Test
    void javaTournamentStatusesMatchTheDatabaseEnum() {
        List<String> databaseValues = jdbcTemplate.queryForList(
                "select unnest(enum_range(null::public.dotaops_tournament_status))::text", String.class);

        assertThat(databaseValues).containsExactly(Arrays.stream(TournamentStatus.values())
                .map(TournamentStatus::databaseValue)
                .toArray(String[]::new));
    }

    @ParameterizedTest
    @EnumSource(TournamentStatus.class)
    void anonAndUnrelatedUsersReadAPublicFlaggedTournamentOnlyInAPublicStatus(TournamentStatus status) {
        inRolledBackTransaction(() -> {
            Fixture fixture = insertFixture(status, true);
            Map<String, Integer> expected = expectedRows(status.isPublicVisible());

            assertThat(visibleRows("anon", null, fixture))
                    .as("anon, public flag, status %s", status.databaseValue())
                    .isEqualTo(expected);
            assertThat(visibleRows("authenticated", fixture.strangerAuthUserId(), fixture))
                    .as("unrelated player, public flag, status %s", status.databaseValue())
                    .isEqualTo(expected);
            return null;
        });
    }

    /** One tournament in every status; each view is read once without RLS (its own condition) and once as anon. */
    @Test
    void analyticsViewsListOnlyPublicStatusTournaments() {
        inRolledBackTransaction(() -> {
            Map<UUID, TournamentStatus> tournaments = new LinkedHashMap<>();
            for (TournamentStatus status : TournamentStatus.values()) {
                tournaments.put(insertFixture(status, true).tournamentId(), status);
            }
            List<UUID> publicTournaments = tournaments.entrySet().stream()
                    .filter(entry -> entry.getValue().isPublicVisible())
                    .map(Map.Entry::getKey)
                    .toList();
            Object[] ids = tournaments.keySet().toArray();
            String placeholders = String.join(", ", tournaments.keySet().stream().map(id -> "?").toList());

            for (String view : VIEWS) {
                String sql = "select distinct tournament_id from public." + view
                        + " where tournament_id in (" + placeholders + ")";
                assertThat(jdbcTemplate.queryForList(sql, UUID.class, ids))
                        .as("%s, backend role without RLS", view)
                        .containsExactlyInAnyOrderElementsOf(publicTournaments);
                assertThat(readAs("anon", null, () -> jdbcTemplate.queryForList(sql, UUID.class, ids)))
                        .as("%s, anon", view)
                        .containsExactlyInAnyOrderElementsOf(publicTournaments);
            }
            return null;
        });
    }

    @Test
    void privateTournamentStaysHiddenInAPublicStatus() {
        inRolledBackTransaction(() -> {
            Fixture fixture = insertFixture(TournamentStatus.PUBLISHED, false);

            assertThat(visibleRows("anon", null, fixture)).isEqualTo(expectedRows(false));
            return null;
        });
    }

    @ParameterizedTest
    @EnumSource(value = TournamentStatus.class, names = {"DRAFT", "ARCHIVED"})
    void organizerAdminAndCaptainKeepReadingTheirNonPublicTournament(TournamentStatus status) {
        inRolledBackTransaction(() -> {
            Fixture fixture = insertFixture(status, true);
            Map<String, Integer> allRows = expectedRows(true);

            assertThat(visibleRows("authenticated", fixture.organizerAuthUserId(), fixture))
                    .as("tournament organizer, status %s", status.databaseValue())
                    .isEqualTo(allRows);
            assertThat(visibleRows("authenticated", fixture.adminAuthUserId(), fixture))
                    .as("admin, status %s", status.databaseValue())
                    .isEqualTo(allRows);
            assertThat(visibleRows("authenticated", fixture.captainAuthUserId(), fixture))
                    .as("registered captain, status %s", status.databaseValue())
                    .isEqualTo(allRows);
            return null;
        });
    }

    /** The fixture's rows in each table, counted as {@code role}. */
    private Map<String, Integer> visibleRows(String role, UUID authUserId, Fixture fixture) {
        return readAs(role, authUserId, () -> {
            Map<String, Integer> visible = new LinkedHashMap<>();
            for (Read read : TABLES) {
                visible.put(read.relation(), jdbcTemplate.queryForObject(
                        "select count(*)::integer from public." + read.relation() + " where " + read.column() + " = ?",
                        Integer.class,
                        read.id().apply(fixture)));
            }
            return visible;
        });
    }

    /**
     * Runs {@code reads} as {@code role}. {@code asRole} joins the surrounding rolled-back transaction, where
     * {@code set local role} would last until the end, so the role is reset before returning. After a failed read the
     * transaction is aborted and rolled back anyway, so the reset is skipped and the real error surfaces.
     *
     * <p>Custom plans make the planner use the fixture's ids, so the RLS functions run only on the fixture's rows where
     * the query allows it. Once the driver prepares a statement, a generic plan can run them on every row instead.
     */
    private <T> T readAs(String role, UUID authUserId, Supplier<T> reads) {
        return asRole(role, authUserId, () -> {
            jdbcTemplate.execute("set local plan_cache_mode = force_custom_plan");
            T result = reads.get();
            jdbcTemplate.execute("reset role");
            return result;
        });
    }

    private Fixture insertFixture(TournamentStatus status, boolean isPublic) {
        String suffix = uniqueSuffix();
        UUID organizerAuthUserId = UUID.randomUUID();
        UUID adminAuthUserId = UUID.randomUUID();
        UUID captainAuthUserId = UUID.randomUUID();
        UUID strangerAuthUserId = UUID.randomUUID();
        UUID organizer = upsertProfile(organizerAuthUserId, "organizer");
        upsertProfile(adminAuthUserId, "admin");
        UUID captain = upsertProfile(captainAuthUserId, "player");
        upsertProfile(strangerAuthUserId, "player");
        UUID otherPlayer = jdbcTemplate.queryForObject(
                "insert into public.profiles (nickname) values (?) returning id", UUID.class, "lifecycle_b_" + suffix);

        UUID teamA = insertTeam("Lifecycle A " + suffix, "lifecycle-a-" + suffix, captain);
        UUID teamB = insertTeam("Lifecycle B " + suffix, "lifecycle-b-" + suffix, null);
        jdbcTemplate.update("insert into public.team_members (team_id, profile_id) values (?, ?)", teamA, captain);
        UUID heroA = insertHero("lifecycle_a_" + suffix);
        UUID heroB = insertHero("lifecycle_b_" + suffix);

        UUID tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments
                  (slug, title, status, format, starts_at, is_public, max_teams, organizer_profile_id)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '1 day', ?, 8, ?)
                returning id
                """,
                UUID.class,
                "lifecycle-" + suffix,
                "Lifecycle " + suffix,
                status.databaseValue(),
                isPublic,
                organizer);
        jdbcTemplate.update(
                "insert into public.tournament_staff (tournament_id, profile_id, staff_role) values (?, ?, 'owner')",
                tournamentId,
                organizer);
        UUID registrationA = insertApprovedRegistration(tournamentId, teamA, captain);
        UUID registrationB = insertApprovedRegistration(tournamentId, teamB, null);
        UUID groupId = jdbcTemplate.queryForObject(
                "insert into public.tournament_groups (tournament_id, name) values (?, 'Group A') returning id",
                UUID.class,
                tournamentId);
        insertGroupTeam(groupId, teamA, registrationA);
        insertGroupTeam(groupId, teamB, registrationB);

        UUID matchId = jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, group_id, round_name, round_number, status, best_of, team_a_id, team_b_id,
                   score_a, score_b, winner_team_id)
                values (?, ?, 'Group A', 1, 'finished', 1, ?, ?, 1, 0, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                groupId,
                teamA,
                teamB,
                teamA);
        UUID gameId = jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, 1, 'finished', ?, ?, ?, ?, 2100, now() - interval '2 hours')
                returning id
                """,
                UUID.class,
                matchId,
                Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L)),
                teamA,
                teamB,
                teamA);
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id)
                select ?, mg.id, mg.dota_match_id from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class,
                matchId,
                gameId);
        insertPlayer(importId, matchId, gameId, teamA, captain, heroA, true);
        insertPlayer(importId, matchId, gameId, teamB, otherPlayer, heroB, false);

        return new Fixture(
                tournamentId,
                groupId,
                matchId,
                organizerAuthUserId,
                adminAuthUserId,
                captainAuthUserId,
                strangerAuthUserId);
    }

    private UUID insertTeam(String name, String slug, UUID captainProfileId) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id",
                UUID.class,
                name,
                slug,
                captainProfileId);
    }

    /** A hero with a Dota id far above the real ones, so it cannot collide with synced reference data. */
    private UUID insertHero(String name) {
        return jdbcTemplate.queryForObject(
                "insert into public.heroes (dota_hero_id, name, localized_name) values (?, ?, ?) returning id",
                UUID.class,
                ThreadLocalRandom.current().nextInt(1_000_000, 2_000_000_000),
                "npc_dota_hero_" + name,
                name);
    }

    private UUID insertApprovedRegistration(UUID tournamentId, UUID teamId, UUID captainProfileId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, captain_profile_id, status)
                values (?, ?, ?, 'approved')
                returning id
                """,
                UUID.class,
                tournamentId,
                teamId,
                captainProfileId);
    }

    private void insertGroupTeam(UUID groupId, UUID teamId, UUID registrationId) {
        jdbcTemplate.update(
                "insert into public.tournament_group_teams (group_id, team_id, registration_id) values (?, ?, ?)",
                groupId,
                teamId,
                registrationId);
    }

    private void insertPlayer(
            UUID importId,
            UUID matchId,
            UUID gameId,
            UUID teamId,
            UUID profileId,
            UUID heroId,
            boolean radiant
    ) {
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                   is_winner, kills, deaths, assists)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 7)
                """,
                importId,
                matchId,
                gameId,
                teamId,
                profileId,
                heroId,
                radiant ? 0 : 128,
                radiant,
                radiant);
    }

    /** The fixture's row count in each table, or zero everywhere when it should not be visible. */
    private static Map<String, Integer> expectedRows(boolean visible) {
        Map<String, Integer> expected = new LinkedHashMap<>();
        TABLES.forEach(read -> expected.put(read.relation(), visible ? read.rows() : 0));
        return expected;
    }

    private record Read(String relation, String column, Function<Fixture, UUID> id, int rows) {
    }

    private record Fixture(
            UUID tournamentId,
            UUID groupId,
            UUID matchId,
            UUID organizerAuthUserId,
            UUID adminAuthUserId,
            UUID captainAuthUserId,
            UUID strangerAuthUserId
    ) {
    }
}
