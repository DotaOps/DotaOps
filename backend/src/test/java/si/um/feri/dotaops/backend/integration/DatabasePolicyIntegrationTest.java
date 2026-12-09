package si.um.feri.dotaops.backend.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class DatabasePolicyIntegrationTest extends PostgresIntegrationTestSupport {

    @Test
    void authUserInsertCreatesDefaultPlayerProfile() {
        UUID authUserId = UUID.randomUUID();
        seedAuthUser(authUserId);

        Map<String, Object> profile = jdbcTemplate.queryForMap(
                """
                select auth_user_id, role::text as role
                from public.profiles
                where auth_user_id = ?
                """,
                authUserId);

        assertThat(profile.get("auth_user_id")).isEqualTo(authUserId);
        assertThat(profile.get("role")).isEqualTo("player");
    }

    @Test
    void authUserProfileTriggerDoesNotCreateDuplicateRows() {
        UUID authUserId = UUID.randomUUID();
        seedAuthUser(authUserId);
        seedAuthUser(authUserId);

        Integer profileCount = jdbcTemplate.queryForObject(
                """
                select count(*)
                from public.profiles
                where auth_user_id = ?
                """,
                Integer.class,
                authUserId);

        assertThat(profileCount).isOne();
    }

    @Test
    void serviceRoleProfileHelperIgnoresMetadataRolesDuringAutoProvisioning() {
        UUID organizerAuthUserId = UUID.randomUUID();
        UUID captainAuthUserId = UUID.randomUUID();
        UUID adminAuthUserId = UUID.randomUUID();
        seedAuthUser(organizerAuthUserId);
        seedAuthUser(captainAuthUserId);
        seedAuthUser(adminAuthUserId);

        jdbcTemplate.update("delete from public.profiles where auth_user_id in (?, ?, ?)",
                organizerAuthUserId,
                captainAuthUserId,
                adminAuthUserId);

        asServiceRole(() -> {
            jdbcTemplate.queryForObject(
                    """
                    select private.ensure_profile_for_auth_user(
                      ?,
                      ?,
                      ?::jsonb,
                      '{}'::jsonb
                    )
                    """,
                    UUID.class,
                    organizerAuthUserId,
                    "organizer@example.test",
                    "{\"desired_role\":\"organizer\",\"nickname\":\"metadata_organizer\"}");
            jdbcTemplate.queryForObject(
                    """
                    select private.ensure_profile_for_auth_user(
                      ?,
                      ?,
                      ?::jsonb,
                      '{}'::jsonb
                    )
                    """,
                    UUID.class,
                    captainAuthUserId,
                    "captain@example.test",
                    "{\"desired_role\":\"captain\",\"nickname\":\"metadata_captain\"}");
            jdbcTemplate.queryForObject(
                    """
                    select private.ensure_profile_for_auth_user(
                      ?,
                      ?,
                      '{}'::jsonb,
                      ?::jsonb
                    )
                    """,
                    UUID.class,
                    adminAuthUserId,
                    "admin@example.test",
                    "{\"desired_role\":\"admin\",\"nickname\":\"metadata_admin\"}");

            return null;
        });

        Map<String, Object> organizerProfile = jdbcTemplate.queryForMap(
                "select role::text as role from public.profiles where auth_user_id = ?",
                organizerAuthUserId);
        Map<String, Object> captainProfile = jdbcTemplate.queryForMap(
                "select role::text as role from public.profiles where auth_user_id = ?",
                captainAuthUserId);
        Map<String, Object> adminProfile = jdbcTemplate.queryForMap(
                "select role::text as role from public.profiles where auth_user_id = ?",
                adminAuthUserId);

        assertThat(organizerProfile.get("role")).isEqualTo("player");
        assertThat(captainProfile.get("role")).isEqualTo("player");
        assertThat(adminProfile.get("role")).isEqualTo("player");
    }

    @Test
    void authenticatedUserCannotCreateProfileForAnotherUser() {
        UUID authUserId = UUID.randomUUID();
        UUID otherAuthUserId = UUID.randomUUID();
        seedAuthUser(authUserId);
        seedAuthUser(otherAuthUserId);

        assertThatThrownBy(() -> asAuthenticated(authUserId, () -> {
            jdbcTemplate.update(
                    """
                    insert into public.profiles (auth_user_id, nickname)
                    values (?, ?)
                    """,
                    otherAuthUserId,
                    "other_" + uniqueSuffix());
            return null;
        })).isInstanceOf(DataAccessException.class);
    }

    @Test
    void profileConstraintRejectsPersistedVisitorRole() {
        UUID authUserId = UUID.randomUUID();
        seedAuthUser(authUserId);

        assertThatThrownBy(() -> upsertProfile(authUserId, "visitor"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void authenticatedClientCannotMutateSteamExternalAccountsDirectly() {
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");

        assertThatThrownBy(() -> asAuthenticated(authUserId, () -> {
            jdbcTemplate.update(
                    """
                    insert into public.profile_external_accounts (
                        profile_id,
                        provider,
                        provider_account_id,
                        is_primary
                    )
                    values (?, 'steam'::public.dotaops_external_account_provider, ?, true)
                    """,
                    profileId,
                    uniqueSteamId64());
            return null;
        })).isInstanceOf(DataAccessException.class);
    }

    @Test
    void browserRolesHaveNoDirectBusinessDmlPrivileges() {
        List<String> unexpectedPrivileges = jdbcTemplate.queryForList(
                """
                with browser_roles(role_name) as (
                  values ('anon'), ('authenticated')
                ),
                business_tables(table_name) as (
                  values
                    ('profiles'),
                    ('profile_external_accounts'),
                    ('teams'),
                    ('team_members'),
                    ('team_invitations'),
                    ('team_join_requests'),
                    ('team_manual_players'),
                    ('tournaments'),
                    ('tournament_registrations'),
                    ('tournament_registration_members'),
                    ('tournament_staff'),
                    ('tournament_groups'),
                    ('tournament_group_teams'),
                    ('matches'),
                    ('match_slots'),
                    ('match_games'),
                    ('match_players'),
                    ('match_imports'),
                    ('match_import_events'),
                    ('match_advancement_audit_logs'),
                    ('match_game_draft'),
                    ('match_game_objectives'),
                    ('match_player_timelines'),
                    ('match_game_kills'),
                    ('match_game_teamfights'),
                    ('heroes'),
                    ('items'),
                    ('abilities'),
                    ('patches'),
                    ('notification_outbox'),
                    ('audit_log')
                ),
                dml_privileges(privilege_name) as (
                  values ('INSERT'), ('UPDATE'), ('DELETE')
                )
                select concat(role_name, ':', table_name, ':', privilege_name)
                from browser_roles
                cross join business_tables
                cross join dml_privileges
                where has_table_privilege(
                        role_name,
                        format('public.%I', table_name),
                        privilege_name
                      )
                   or case
                        when privilege_name in ('INSERT', 'UPDATE') then
                          has_any_column_privilege(
                            role_name,
                            format('public.%I', table_name),
                            privilege_name
                          )
                        else false
                      end
                order by role_name, table_name, privilege_name
                """,
                String.class);

        assertThat(unexpectedPrivileges)
                .as("anon/authenticated must not have effective business INSERT, UPDATE or DELETE privileges")
                .isEmpty();
    }

    /**
     * Since V41 browsers read no view or materialized view in public: analytics and standings reach the frontend only
     * through Spring. The schema's default privileges grant browser roles SELECT, TRUNCATE, REFERENCES and TRIGGER on
     * every new view, so a view that a migration creates or creates again must be revoked explicitly.
     */
    @Test
    void browserRolesHaveNoPrivilegesOnViews() {
        Integer viewCount = jdbcTemplate.queryForObject(
                """
                select count(*)::integer
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = 'public'
                  and c.relkind in ('v', 'm')
                """,
                Integer.class);
        List<String> unexpectedPrivileges = jdbcTemplate.queryForList(
                """
                with browser_roles(role_name) as (
                  values ('anon'), ('authenticated')
                ),
                view_privileges(privilege_name) as (
                  values ('SELECT'), ('INSERT'), ('UPDATE'), ('DELETE'), ('TRUNCATE'), ('REFERENCES'), ('TRIGGER')
                ),
                public_views as (
                  select c.oid, c.relname
                  from pg_class c
                  join pg_namespace n on n.oid = c.relnamespace
                  where n.nspname = 'public'
                    and c.relkind in ('v', 'm')
                )
                select concat(role_name, ':', relname, ':', privilege_name)
                from browser_roles
                cross join public_views
                cross join view_privileges
                where has_table_privilege(role_name, public_views.oid, privilege_name)
                   or (
                     privilege_name in ('SELECT', 'INSERT', 'UPDATE', 'REFERENCES')
                     and has_any_column_privilege(role_name, public_views.oid, privilege_name)
                   )
                order by role_name, relname, privilege_name
                """,
                String.class);

        assertThat(viewCount).as("views and materialized views in public").isPositive();
        assertThat(unexpectedPrivileges)
                .as("anon/authenticated must not have any privilege on a view or materialized view in public")
                .isEmpty();
    }

    @Test
    void authenticatedClientCannotUpdateOwnProfileDirectly() {
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");

        assertThatThrownBy(() -> asAuthenticated(authUserId, () -> {
            jdbcTemplate.update(
                    "update public.profiles set display_name = ? where id = ?",
                    "Direct client update",
                    profileId);
            return null;
        })).isInstanceOf(DataAccessException.class);
    }

    @Test
    void onlyAdminCanReadAuditLogThroughAuthenticatedRole() {
        UUID playerAuthUserId = UUID.randomUUID();
        UUID adminAuthUserId = UUID.randomUUID();
        upsertProfile(playerAuthUserId, "player");
        upsertProfile(adminAuthUserId, "admin");
        UUID auditLogId = asServiceRole(() -> jdbcTemplate.queryForObject(
                """
                insert into public.audit_log (table_name, record_id, action, new_row)
                values ('public.teams', ?, 'insert'::public.dotaops_audit_action, '{}'::jsonb)
                returning id
                """,
                UUID.class,
                UUID.randomUUID()));

        Integer playerVisibleRows = asAuthenticated(playerAuthUserId, () -> jdbcTemplate.queryForObject(
                "select count(*) from public.audit_log where id = ?",
                Integer.class,
                auditLogId));
        Integer adminVisibleRows = asAuthenticated(adminAuthUserId, () -> jdbcTemplate.queryForObject(
                "select count(*) from public.audit_log where id = ?",
                Integer.class,
                auditLogId));

        assertThat(playerVisibleRows).isZero();
        assertThat(adminVisibleRows).isOne();
        assertThatThrownBy(() -> asRole("anon", null, () -> jdbcTemplate.queryForObject(
                "select count(*) from public.audit_log where id = ?",
                Integer.class,
                auditLogId)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void storagePathConstraintsAcceptUploadPathsOfTheirOwnKindOnly() {
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");
        UUID teamId = insertTeam(profileId);
        String upload = UUID.randomUUID().toString();

        assertThat(setAvatarPath(profileId, "profiles/" + profileId + "/avatar-" + upload + ".png")).isOne();
        assertThat(setAvatarPath(profileId, "profiles/" + profileId + "/avatar.webp"))
                .as("the fixed name of uploads before 41 stays valid")
                .isOne();
        assertThat(setTeamPaths(teamId, "teams/" + teamId + "/logo-" + upload + ".jpg",
                "teams/" + teamId + "/banner-" + upload + ".jpeg")).isOne();

        for (String invalid : List.of(
                "profiles/" + profileId + "/avatar-" + upload + ".svg",
                "profiles/" + profileId + "/avatar-not-a-uuid.png",
                "profiles/" + profileId + "/logo-" + upload + ".png",
                "teams/" + teamId + "/avatar-" + upload + ".png",
                "profiles/" + profileId + "/nested/avatar-" + upload + ".png")) {
            assertThatThrownBy(() -> inRolledBackTransaction(() -> setAvatarPath(profileId, invalid)))
                    .as(invalid)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> inRolledBackTransaction(() -> setTeamPaths(teamId,
                "teams/" + teamId + "/banner-" + upload + ".png", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void storageOwnershipHelpersAreGoneWithTheClientWritePolicies() {
        List<String> helpers = jdbcTemplate.queryForList(
                """
                select p.proname
                from pg_proc p
                join pg_namespace n on n.oid = p.pronamespace
                where n.nspname = 'private'
                  and p.proname in ('storage_profile_avatar_owner', 'storage_team_asset_owner')
                """,
                String.class);

        assertThat(helpers).isEmpty();
    }

    @Test
    void serviceRoleSteamHelperLinksPrimarySteamToAutoCreatedAuthProfile() {
        UUID authUserId = UUID.randomUUID();
        seedAuthUser(authUserId);
        UUID existingProfileId = jdbcTemplate.queryForObject(
                "select id from public.profiles where auth_user_id = ?",
                UUID.class,
                authUserId);
        String steamId64 = uniqueSteamId64();
        String suffix = uniqueSuffix();

        Map<String, Object> result = asServiceRole(() -> jdbcTemplate.queryForMap(
                """
                select
                  out_profile_id,
                  out_external_account_id,
                  out_is_new_profile,
                  out_is_new_external_account
                from private.upsert_steam_profile(
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?::jsonb,
                  true
                )
                """,
                steamId64,
                authUserId,
                "steam_" + suffix,
                "Steam " + suffix,
                "https://cdn.example.test/avatar/" + suffix + ".png",
                "https://steamcommunity.com/profiles/" + steamId64 + "/",
                "{\"source\":\"integration-test\"}"));

        UUID profileId = (UUID) result.get("out_profile_id");
        UUID externalAccountId = (UUID) result.get("out_external_account_id");

        assertThat(result.get("out_is_new_profile")).isEqualTo(Boolean.FALSE);
        assertThat(result.get("out_is_new_external_account")).isEqualTo(Boolean.TRUE);
        assertThat(profileId).isEqualTo(existingProfileId);
        assertThat(externalAccountId).isNotNull();

        Map<String, Object> persisted = jdbcTemplate.queryForMap(
                """
                select
                  p.steam_id,
                  pea.provider_account_id,
                  pea.is_primary,
                  pea.is_login_identity
                from public.profiles p
                join public.profile_external_accounts pea
                  on pea.profile_id = p.id
                where p.id = ?
                  and pea.id = ?
                """,
                profileId,
                externalAccountId);

        assertThat(persisted.get("steam_id")).isEqualTo(steamId64);
        assertThat(persisted.get("provider_account_id")).isEqualTo(steamId64);
        assertThat(persisted.get("is_primary")).isEqualTo(Boolean.TRUE);
        assertThat(persisted.get("is_login_identity")).isEqualTo(Boolean.TRUE);
    }

    @Test
    void serviceRoleSteamHelperCreatesPrimarySteamOnlyProfile() {
        String steamId64 = uniqueSteamId64();
        String suffix = uniqueSuffix();

        Map<String, Object> result = asServiceRole(() -> jdbcTemplate.queryForMap(
                """
                select
                  out_profile_id,
                  out_external_account_id,
                  out_is_new_profile,
                  out_is_new_external_account
                from private.upsert_steam_profile(
                  ?,
                  null,
                  ?,
                  ?,
                  ?,
                  ?,
                  ?::jsonb,
                  true
                )
                """,
                steamId64,
                "steam_only_" + suffix,
                "Steam Only " + suffix,
                "https://cdn.example.test/avatar/" + suffix + ".png",
                "https://steamcommunity.com/profiles/" + steamId64 + "/",
                "{\"source\":\"integration-test\"}"));

        UUID profileId = (UUID) result.get("out_profile_id");
        UUID externalAccountId = (UUID) result.get("out_external_account_id");

        assertThat(result.get("out_is_new_profile")).isEqualTo(Boolean.TRUE);
        assertThat(result.get("out_is_new_external_account")).isEqualTo(Boolean.TRUE);
        assertThat(profileId).isNotNull();
        assertThat(externalAccountId).isNotNull();

        Map<String, Object> persisted = jdbcTemplate.queryForMap(
                """
                select
                  p.auth_user_id,
                  p.steam_id,
                  pea.provider_account_id,
                  pea.is_primary,
                  pea.is_login_identity
                from public.profiles p
                join public.profile_external_accounts pea
                  on pea.profile_id = p.id
                where p.id = ?
                  and pea.id = ?
                """,
                profileId,
                externalAccountId);

        assertThat(persisted.get("auth_user_id")).isNull();
        assertThat(persisted.get("steam_id")).isEqualTo(steamId64);
        assertThat(persisted.get("provider_account_id")).isEqualTo(steamId64);
        assertThat(persisted.get("is_primary")).isEqualTo(Boolean.TRUE);
        assertThat(persisted.get("is_login_identity")).isEqualTo(Boolean.TRUE);
    }

    /**
     * #145 inventory: the functions in public and private that PUBLIC, anon or authenticated can execute. Each one is
     * an RLS policy helper documented in V50; anything else is a new grant to review.
     */
    @Test
    void browserRolesExecuteOnlyTheDocumentedPolicyHelpers() {
        List<String> executable = jdbcTemplate.queryForList(
                """
                with functions as (
                  select p.oid, n.nspname || '.' || p.proname as name, p.proacl, p.proowner
                  from pg_proc p
                  join pg_namespace n on n.oid = p.pronamespace
                  where n.nspname in ('public', 'private')
                    and not exists (
                      select 1 from pg_depend d
                      where d.classid = 'pg_proc'::regclass and d.objid = p.oid and d.deptype = 'e'
                    )
                )
                select 'PUBLIC:' || name
                from functions
                cross join lateral aclexplode(coalesce(proacl, acldefault('f', proowner))) privilege
                where privilege.grantee = 0 and privilege.privilege_type = 'EXECUTE'
                union
                select role_name || ':' || name
                from functions
                cross join (values ('anon'), ('authenticated')) roles(role_name)
                where has_function_privilege(role_name, oid, 'EXECUTE')
                order by 1
                """,
                String.class);

        List<String> anonHelpers = List.of(
                "can_manage_tournament", "can_read_match", "can_read_match_game", "can_read_registration",
                "can_read_tournament", "current_profile_id", "is_active_team_member", "is_team_captain");
        List<String> signedInHelpers = List.of(
                "can_officiate_match", "can_officiate_match_game", "can_officiate_tournament", "is_admin",
                "is_organizer");
        List<String> expected = new ArrayList<>();
        anonHelpers.forEach(name -> {
            expected.add("anon:private." + name);
            expected.add("authenticated:private." + name);
        });
        signedInHelpers.forEach(name -> expected.add("authenticated:private." + name));

        assertThat(executable).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void securityDefinerFunctionsHaveAFixedSearchPath() {
        List<String> unpinned = jdbcTemplate.queryForList(
                """
                select n.nspname || '.' || p.proname
                from pg_proc p
                join pg_namespace n on n.oid = p.pronamespace
                where n.nspname in ('public', 'private')
                  and p.prosecdef
                  and not exists (
                    select 1 from unnest(coalesce(p.proconfig, array[]::text[])) setting
                    where setting like 'search_path=%'
                  )
                order by 1
                """,
                String.class);

        assertThat(unpinned).as("SECURITY DEFINER functions without search_path").isEmpty();
    }

    /** The default privileges from V50: a function a later migration creates is not executable by browser roles. */
    @Test
    void aNewFunctionIsNotExecutableByBrowserRoles() {
        List<Boolean> executable = inRolledBackTransaction(() -> {
            jdbcTemplate.execute("create function public.v50_probe() returns integer language sql as 'select 1'");
            jdbcTemplate.execute("create function private.v50_probe() returns integer language sql as 'select 1'");
            return jdbcTemplate.queryForList(
                    """
                    select has_function_privilege(role_name, function_name, 'EXECUTE')
                    from (values ('anon'), ('authenticated')) roles(role_name)
                    cross join (values ('public.v50_probe()'), ('private.v50_probe()')) functions(function_name)
                    """,
                    Boolean.class);
        });

        assertThat(executable).hasSize(4).containsOnly(false);
    }

    @Test
    void browserRolesCannotCallPrivateFunctions() {
        UUID authUserId = UUID.randomUUID();
        upsertProfile(authUserId, "admin");

        assertThatThrownBy(() -> asRole("anon", null, () -> jdbcTemplate.queryForObject(
                "select private.can_read_tournament(?)", Boolean.class, UUID.randomUUID())))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> asAuthenticated(authUserId, () -> jdbcTemplate.queryForObject(
                "select private.is_admin()", Boolean.class)))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> asAuthenticated(authUserId, () -> {
            jdbcTemplate.execute("select private.refresh_dotaops_analytics()");
            return null;
        })).isInstanceOf(DataAccessException.class);
        assertThat(jdbcTemplate.queryForObject(
                "select has_function_privilege('authenticated', 'private.refresh_dotaops_analytics()', 'EXECUTE')",
                Boolean.class)).isFalse();
    }

    /** TRUNCATE ignores RLS, and browsers never need REFERENCES or TRIGGER. */
    @Test
    void browserRolesHaveNoTruncateReferencesOrTriggerOnPublicTables() {
        List<String> unexpected = jdbcTemplate.queryForList(
                """
                select role_name || ':' || c.relname || ':' || privilege_name
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                cross join (values ('anon'), ('authenticated')) roles(role_name)
                cross join (values ('TRUNCATE'), ('REFERENCES'), ('TRIGGER')) privileges(privilege_name)
                where n.nspname = 'public'
                  and c.relkind in ('r', 'p', 'v', 'm')
                  and (has_table_privilege(role_name, c.oid, privilege_name)
                       or (privilege_name = 'REFERENCES' and has_any_column_privilege(role_name, c.oid, privilege_name)))
                order by 1
                """,
                String.class);

        assertThat(unexpected).isEmpty();
    }

    /**
     * #145 inventory: the tables anon can read at all, and the columns it must not read. A new table or column grant to
     * anon fails here until it is documented in V50 or a later migration.
     */
    @Test
    void anonReadsOnlyTheDocumentedTablesAndColumns() {
        List<String> readable = jdbcTemplate.queryForList(
                """
                select n.nspname || '.' || c.relname
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname in ('public', 'private')
                  and c.relkind in ('r', 'p', 'v', 'm')
                  and has_any_column_privilege('anon', c.oid, 'SELECT')
                order by 1
                """,
                String.class);

        assertThat(readable).containsExactlyInAnyOrder(
                "public.abilities", "public.heroes", "public.items", "public.patches",
                "public.match_game_draft", "public.match_game_kills", "public.match_game_objectives",
                "public.match_game_teamfights", "public.match_player_timelines",
                "public.match_games", "public.match_imports", "public.match_players", "public.match_slots",
                "public.matches", "public.profiles", "public.team_manual_players", "public.team_members", "public.teams",
                "public.tournament_group_teams", "public.tournament_groups", "public.tournament_registration_members",
                "public.tournament_registrations", "public.tournament_staff", "public.tournaments");

        Map<String, List<String>> hidden = Map.of(
                "profiles", List.of("auth_user_id", "role", "steam_id", "opendota_account_id",
                        "steam_profile_synced_at", "opendota_profile_synced_at", "opendota_last_failure_at"),
                "teams", List.of("created_by"),
                "team_manual_players", List.of("note"),
                "tournament_registration_members", List.of("manual_note"),
                "tournament_groups", List.of("settings"),
                "match_imports", List.of("requested_by", "error_message", "raw_response", "normalized_payload",
                        "metadata"),
                "match_games", List.of("raw_summary"),
                "match_players", List.of("raw_player"));
        hidden.forEach((table, columns) -> columns.forEach(column -> assertThat(jdbcTemplate.queryForObject(
                "select has_column_privilege('anon', ?, ?, 'SELECT')", Boolean.class, "public." + table, column))
                .as("anon reads public.%s.%s", table, column)
                .isFalse()));
    }

    /** Run as anon: the public columns and rows stay readable; private columns and soft-deleted teams do not. */
    @Test
    void anonReadsPublicTeamRowsButNotTheirPrivateColumns() {
        UUID captainAuthUserId = UUID.randomUUID();
        UUID captainProfileId = upsertProfile(captainAuthUserId, "player");
        UUID formerAuthUserId = UUID.randomUUID();
        UUID formerProfileId = upsertProfile(formerAuthUserId, "player");
        UUID activeTeamId = insertTeam(captainProfileId);
        UUID disbandedTeamId = insertTeam(null);
        jdbcTemplate.update("update public.teams set disbanded_at = now() where id = ?", disbandedTeamId);
        jdbcTemplate.update(
                "insert into public.team_members (team_id, profile_id, is_active, left_at) values (?, ?, false, now())",
                activeTeamId,
                formerProfileId);
        jdbcTemplate.update(
                "insert into public.team_manual_players (team_id, display_name, note) values (?, 'Stand-in', 'private')",
                activeTeamId);

        Map<String, Object> visible = asRole("anon", null, () -> Map.of(
                "profile", jdbcTemplate.queryForObject(
                        "select nickname from public.profiles where id = ?", String.class, captainProfileId),
                "teams", jdbcTemplate.queryForObject(
                        "select count(*) from public.teams where id in (?, ?)", Integer.class, activeTeamId,
                        disbandedTeamId),
                "formerMember", jdbcTemplate.queryForObject(
                        "select count(*) from public.team_members where team_id = ? and not is_active", Integer.class,
                        activeTeamId),
                "manualPlayer", jdbcTemplate.queryForObject(
                        "select display_name from public.team_manual_players where team_id = ?", String.class,
                        activeTeamId)));

        assertThat(visible.get("profile")).isNotNull();
        assertThat(visible.get("teams")).isEqualTo(1);
        assertThat(visible.get("formerMember")).as("former players are public on team pages").isEqualTo(1);
        assertThat(visible.get("manualPlayer")).isEqualTo("Stand-in");

        for (String refused : List.of(
                "select auth_user_id from public.profiles limit 1",
                "select steam_id from public.profiles limit 1",
                "select opendota_account_id from public.profiles limit 1",
                "select created_by from public.teams limit 1",
                "select note from public.team_manual_players limit 1",
                "select contact_email from public.tournament_registrations limit 1",
                "select count(*) from public.notification_outbox",
                "select count(*) from public.profile_external_accounts",
                "select count(*) from public.team_invitations",
                "select count(*) from public.audit_log")) {
            assertThatThrownBy(() -> asRole("anon", null, () -> jdbcTemplate.queryForList(refused)))
                    .as(refused)
                    .isInstanceOf(DataAccessException.class);
        }
    }

    private UUID insertTeam(UUID captainProfileId) {
        String suffix = uniqueSuffix();

        return jdbcTemplate.queryForObject(
                """
                insert into public.teams (name, slug, captain_profile_id)
                values (?, ?, ?)
                returning id
                """,
                UUID.class,
                "Storage Policy Team " + suffix,
                "storage-policy-team-" + suffix,
                captainProfileId);
    }

    private int setAvatarPath(UUID profileId, String path) {
        return jdbcTemplate.update("update public.profiles set avatar_path = ? where id = ?", path, profileId);
    }

    private int setTeamPaths(UUID teamId, String logoPath, String bannerPath) {
        return jdbcTemplate.update(
                "update public.teams set logo_path = ?, banner_path = ? where id = ?", logoPath, bannerPath, teamId);
    }
}
