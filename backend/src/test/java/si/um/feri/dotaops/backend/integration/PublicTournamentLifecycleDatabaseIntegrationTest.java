package si.um.feri.dotaops.backend.integration;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The database applies the same public rule as the backend (task 06 / #145): a tournament and everything under it are
 * public only when the tournament is flagged public and {@link TournamentStatus#isPublicVisible()} allows its status.
 * Tournament staff and captains keep their own access to the tables. Every status of the Java enum is checked against
 * the database, so the SQL status list cannot drift from the backend. Each test runs in a rolled-back transaction.
 *
 * <p>The analytics views and public_match_import_status apply the same status condition themselves. They are read by the
 * backend role, which bypasses RLS, so only the view's own condition applies. Since V41 anon and authenticated cannot
 * read them at all: the frontend reads analytics only through Spring, and through RLS the metrics views ran the RLS
 * helpers on every player row in the database, seconds per query.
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
            new Read("match_players", "match_id", Fixture::matchId, 2),
            new Read("match_game_draft", "match_game_id", Fixture::gameId, 1),
            new Read("match_game_objectives", "match_game_id", Fixture::gameId, 1),
            new Read("match_player_timelines", "match_game_id", Fixture::gameId, 2),
            new Read("match_game_kills", "match_game_id", Fixture::gameId, 1),
            new Read("match_game_teamfights", "match_game_id", Fixture::gameId, 1));

    /** The analytics views, each with a tournament_id column. */
    private static final List<String> VIEWS = List.of(
            "v_group_standings",
            "v_player_metrics",
            "v_team_metrics",
            "v_hero_metrics",
            "v_tournament_metrics");

    /** The view of imports, with a match_id column. */
    private static final String IMPORT_STATUS_VIEW = "public_match_import_status";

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

    /** One tournament in every status; each view is read by the backend role, so only its own condition applies. */
    @Test
    void analyticsViewsListOnlyPublicStatusTournaments() {
        inRolledBackTransaction(() -> {
            Map<Fixture, TournamentStatus> fixtures = new LinkedHashMap<>();
            for (TournamentStatus status : TournamentStatus.values()) {
                fixtures.put(insertFixture(status, true), status);
            }
            List<Fixture> publicFixtures = fixtures.entrySet().stream()
                    .filter(entry -> entry.getValue().isPublicVisible())
                    .map(Map.Entry::getKey)
                    .toList();
            List<UUID> publicTournamentIds = publicFixtures.stream().map(Fixture::tournamentId).toList();
            List<UUID> publicMatchIds = publicFixtures.stream().map(Fixture::matchId).toList();

            for (String view : VIEWS) {
                assertThat(distinctIds(view, "tournament_id", fixtures.keySet(), Fixture::tournamentId))
                        .as("%s, backend role without RLS", view)
                        .containsExactlyInAnyOrderElementsOf(publicTournamentIds);
            }
            assertThat(distinctIds(IMPORT_STATUS_VIEW, "match_id", fixtures.keySet(), Fixture::matchId))
                    .as("%s, backend role without RLS", IMPORT_STATUS_VIEW)
                    .containsExactlyInAnyOrderElementsOf(publicMatchIds);
            return null;
        });
    }

    /** Since V41 browsers cannot read the views at all; analytics reaches the frontend only through Spring. */
    @Test
    void browserRolesCannotReadTheViews() {
        for (String view : Stream.concat(VIEWS.stream(), Stream.of(IMPORT_STATUS_VIEW)).toList()) {
            for (String role : List.of("anon", "authenticated")) {
                UUID authUserId = "anon".equals(role) ? null : UUID.randomUUID();

                assertThatThrownBy(() -> asRole(role, authUserId,
                        () -> jdbcTemplate.queryForList("select 1 from public." + view + " limit 1")))
                        .as("%s reading %s", role, view)
                        .isInstanceOf(DataAccessException.class)
                        .rootCause()
                        .hasMessageContaining("permission denied");
            }
        }
    }

    @Test
    void privateTournamentStaysHiddenInAPublicStatus() {
        inRolledBackTransaction(() -> {
            Fixture fixture = insertFixture(TournamentStatus.PUBLISHED, false);

            assertThat(visibleRows("anon", null, fixture)).isEqualTo(expectedRows(false));
            return null;
        });
    }

    @Test
    void browserRolesReadTournamentIdentityWithoutPrivateColumns() {
        Map<String, List<String>> protectedColumns = Map.of(
                "tournaments", List.of("created_by", "settings"),
                "tournament_registrations", List.of("message", "contact_email", "metadata", "checked_in_at", "reviewed_by"),
                "matches", List.of("notes", "settings", "cancellation_reason"));
        for (String role : List.of("anon", "authenticated")) {
            protectedColumns.forEach((table, columns) -> {
                assertThat(jdbcTemplate.queryForObject(
                        "select has_column_privilege(?, ?, 'id', 'SELECT')", Boolean.class, role, "public." + table))
                        .as("%s can read the id of %s subject to RLS", role, table).isTrue();
                for (String column : columns) {
                    assertThat(jdbcTemplate.queryForObject(
                            "select has_column_privilege(?, ?, ?, 'SELECT')", Boolean.class, role, "public." + table, column))
                            .as("%s has no SELECT grant on %s.%s", role, table, column).isFalse();
                }
            });
        }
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

    /** The distinct {@code column} values of {@code relation} among the fixtures' ids, read by the backend role. */
    private List<UUID> distinctIds(
            String relation,
            String column,
            Collection<Fixture> fixtures,
            Function<Fixture, UUID> id
    ) {
        Object[] ids = fixtures.stream().map(id).toArray();
        String placeholders = String.join(", ", Collections.nCopies(ids.length, "?"));
        return jdbcTemplate.queryForList(
                "select distinct " + column + " from public." + relation
                        + " where " + column + " in (" + placeholders + ")",
                UUID.class,
                ids);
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
        insertGameFacts(gameId);

        return new Fixture(
                tournamentId,
                groupId,
                matchId,
                gameId,
                organizerAuthUserId,
                adminAuthUserId,
                captainAuthUserId,
                strangerAuthUserId);
    }

    /** One row in each V39 and V42 per-game table, so their read rule is checked with the game's. */
    private void insertGameFacts(UUID gameId) {
        jdbcTemplate.update(
                """
                insert into public.match_game_draft (match_game_id, draft_order, is_pick, team_side, dota_hero_id)
                values (?, 0, true, 'RADIANT', 1)
                """,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_game_objectives (match_game_id, seq, time_seconds, objective, team_side)
                values (?, 0, 600, 'tower', 'RADIANT')
                """,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_player_timelines (match_player_id, match_game_id, player_slot, gold_t)
                select mp.id, mp.match_game_id, mp.player_slot, array[600, 1200]
                from public.match_players mp
                where mp.match_game_id = ?
                """,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_game_kills (match_game_id, seq, time_seconds, killer_slot, victim_slot)
                values (?, 0, 500, 0, 128)
                """,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_game_teamfights (match_game_id, seq, start_seconds, end_seconds, deaths)
                values (?, 0, 480, 520, 3)
                """,
                gameId);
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
            UUID gameId,
            UUID organizerAuthUserId,
            UUID adminAuthUserId,
            UUID captainAuthUserId,
            UUID strangerAuthUserId
    ) {
    }
}
