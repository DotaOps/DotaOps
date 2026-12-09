package si.um.feri.dotaops.backend.integration;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #149: the database half of the security matrix in {@code docs/reference/security-and-role-model.md} §20, run as the real
 * Supabase roles. The inventory of grants is in {@link DatabasePolicyIntegrationTest}; this class tries the refused
 * statements themselves.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class SecurityMatrixDatabaseIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String INSUFFICIENT_PRIVILEGE = "42501";

    @Test
    void everyPublicTableHasRowLevelSecurity() {
        List<String> withoutRls = jdbcTemplate.queryForList(
                """
                select c.relname
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = 'public'
                  and c.relkind in ('r', 'p')
                  and not c.relrowsecurity
                  and c.relname <> 'flyway_schema_history'
                order by 1
                """,
                String.class);

        assertThat(withoutRls).isEmpty();
    }

    /**
     * Every table in public and private, as anon and as a signed-in player: INSERT, UPDATE and DELETE are refused with
     * insufficient_privilege before a row is touched. A table that a migration opens to direct writes fails here.
     */
    @Test
    void browserRolesCannotWriteAnyTable() {
        UUID authUserId = UUID.randomUUID();
        upsertProfile(authUserId, "player");
        List<Map<String, Object>> tables = jdbcTemplate.queryForList(
                """
                select n.nspname as schema_name, c.relname as table_name,
                       (select a.attname from pg_attribute a
                        where a.attrelid = c.oid and a.attnum > 0 and not a.attisdropped
                        order by a.attnum limit 1) as first_column
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname in ('public', 'private')
                  and c.relkind in ('r', 'p')
                  and c.relname <> 'flyway_schema_history'
                order by 1, 2
                """);
        List<String> allowed = new ArrayList<>();

        for (Map<String, Object> table : tables) {
            String name = "%s.%s".formatted(table.get("schema_name"), table.get("table_name"));
            String column = (String) table.get("first_column");
            List<String> statements = List.of(
                    "insert into " + name + " default values",
                    "update " + name + " set " + column + " = " + column + " where false",
                    "delete from " + name + " where false");
            for (String role : List.of("anon", "authenticated")) {
                for (String statement : statements) {
                    String sqlState = sqlStateOf(() -> asRole(role, role.equals("anon") ? null : authUserId, () -> {
                        jdbcTemplate.execute(statement);
                        return null;
                    }));
                    if (!INSUFFICIENT_PRIVILEGE.equals(sqlState)) {
                        allowed.add("%s: %s -> %s".formatted(role, statement, sqlState));
                    }
                }
            }
        }

        assertThat(tables).hasSizeGreaterThan(30);
        assertThat(allowed).as("statements not refused with insufficient_privilege").isEmpty();
    }

    @Test
    void browserRolesCannotReadPrivateTables() {
        for (String table : List.of("steam_login_states", "steam_session_revocations", "rate_limit_counters")) {
            for (String role : List.of("anon", "authenticated")) {
                String sqlState = sqlStateOf(() -> asRole(role, null, () -> jdbcTemplate.queryForList(
                        "select * from private." + table + " limit 1")));
                assertThat(sqlState).as("%s reads private.%s", role, table).isEqualTo(INSUFFICIENT_PRIVILEGE);
            }
        }
    }

    /** V51: a signed-in user reads the same public columns as anon, not the private ones. */
    @Test
    void signedInUsersDoNotReadPrivateColumns() {
        Map<String, List<String>> hidden = Map.of(
                "profiles", List.of("auth_user_id", "role", "steam_id", "opendota_account_id",
                        "steam_profile_synced_at", "opendota_profile_synced_at", "opendota_last_failure_at"),
                "teams", List.of("created_by"),
                "team_manual_players", List.of("note"),
                "tournament_registration_members", List.of("manual_note"),
                "tournament_groups", List.of("settings"),
                "tournament_registrations", List.of("contact_email", "metadata", "message"),
                "tournaments", List.of("settings", "created_by"),
                "matches", List.of("notes", "settings"));
        hidden.forEach((table, columns) -> columns.forEach(column -> assertThat(jdbcTemplate.queryForObject(
                "select has_column_privilege('authenticated', ?, ?, 'SELECT')", Boolean.class, "public." + table,
                column))
                .as("authenticated reads public.%s.%s", table, column)
                .isFalse()));

        UUID authUserId = UUID.randomUUID();
        upsertProfile(authUserId, "player");
        assertThat(sqlStateOf(() -> asAuthenticated(authUserId, () -> jdbcTemplate.queryForList(
                "select auth_user_id from public.profiles limit 1")))).isEqualTo(INSUFFICIENT_PRIVILEGE);
        // V57: the game ids of a profile are not public columns either.
        assertThat(sqlStateOf(() -> asAuthenticated(authUserId, () -> jdbcTemplate.queryForList(
                "select steam_id, opendota_account_id from public.profiles limit 1"))))
                .isEqualTo(INSUFFICIENT_PRIVILEGE);
        UUID profileId = jdbcTemplate.queryForObject(
                "select id from public.profiles where auth_user_id = ?", UUID.class, authUserId);
        assertThat(asAuthenticated(authUserId, () -> jdbcTemplate.queryForObject(
                "select nickname from public.profiles where id = ?", String.class, profileId)))
                .as("the public columns stay readable")
                .isNotNull();
    }

    /** A player reads their own private rows and nobody else's. */
    @Test
    void aPlayerReadsOnlyTheirOwnPrivateRows() {
        UUID ownerAuthUserId = UUID.randomUUID();
        UUID ownerProfileId = upsertProfile(ownerAuthUserId, "player");
        UUID strangerAuthUserId = UUID.randomUUID();
        upsertProfile(strangerAuthUserId, "player");
        String suffix = uniqueSuffix();
        UUID teamId = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id",
                UUID.class,
                "Own Rows " + suffix,
                "own-rows-" + suffix,
                ownerProfileId);
        jdbcTemplate.update(
                "insert into public.team_members (team_id, profile_id) values (?, ?)", teamId, ownerProfileId);
        jdbcTemplate.update(
                """
                insert into public.notification_outbox (recipient_profile_id, channel, title, message)
                values (?, 'in_app'::public.dotaops_notification_channel, 'Private', 'Only for the owner')
                """,
                ownerProfileId);
        jdbcTemplate.update(
                """
                insert into public.profile_external_accounts (profile_id, provider, provider_account_id, is_primary)
                values (?, 'steam'::public.dotaops_external_account_provider, ?, true)
                """,
                ownerProfileId,
                uniqueSteamId64());
        jdbcTemplate.update(
                """
                insert into public.team_invitations (team_id, inviter_profile_id, invitee_email, token_hash, expires_at)
                values (?, ?, ?, ?, now() + interval '7 days')
                """,
                teamId,
                ownerProfileId,
                "invitee-" + suffix + "@example.test",
                "hash-" + suffix);

        String[] reads = {
                "select count(*) from public.notification_outbox where recipient_profile_id = ?",
                "select count(*) from public.profile_external_accounts where profile_id = ?",
                "select count(*) from public.team_invitations where inviter_profile_id = ?"};
        for (String read : reads) {
            assertThat(asAuthenticated(ownerAuthUserId, () -> jdbcTemplate.queryForObject(
                    read, Integer.class, ownerProfileId))).as("owner: %s", read).isOne();
            assertThat(asAuthenticated(strangerAuthUserId, () -> jdbcTemplate.queryForObject(
                    read, Integer.class, ownerProfileId))).as("stranger: %s", read).isZero();
        }
    }

    private static String sqlStateOf(Supplier<?> call) {
        try {
            call.get();
            return "allowed";
        } catch (DataAccessException exception) {
            Throwable cause = exception.getMostSpecificCause();
            return cause instanceof SQLException sql ? sql.getSQLState() : cause.getClass().getSimpleName();
        }
    }
}
