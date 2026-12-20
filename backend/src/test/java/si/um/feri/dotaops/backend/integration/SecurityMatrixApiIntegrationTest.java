package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #149: the API half of the security matrix in {@code docs/reference/security-and-role-model.md} §20. Every row is one role
 * calling one endpoint on a fresh fixture, with the status the matrix allows. Organizers and captains get the same
 * endpoint on their own object and on someone else's, so a lost ownership check fails here.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class SecurityMatrixApiIntegrationTest extends PostgresIntegrationTestSupport {

    enum Role { ANON, PLAYER, CAPTAIN, ORGANIZER, OTHER_ORGANIZER, ADMIN }

    @Autowired
    private MockMvc mockMvc;

    private final Map<Role, UUID> authUsers = new EnumMap<>(Role.class);
    private Map<String, String> ids;

    /**
     * ORGANIZER owns tournament {ownTournament}; OTHER_ORGANIZER owns {otherTournament}, where CAPTAIN's team {team}
     * has the pending registration {registration} and a live tournament with match {match}. CAPTAIN requested the import
     * {import} of that match. PLAYER has no team.
     */
    @BeforeEach
    void seedFixture() {
        authUsers.clear();
        Map<Role, UUID> profiles = new EnumMap<>(Role.class);
        for (Role role : Role.values()) {
            if (role == Role.ANON) {
                continue;
            }
            UUID authUserId = UUID.randomUUID();
            String platformRole = switch (role) {
                case ORGANIZER, OTHER_ORGANIZER -> "organizer";
                case ADMIN -> "admin";
                default -> "player";
            };
            authUsers.put(role, authUserId);
            profiles.put(role, upsertProfile(authUserId, platformRole));
        }
        String suffix = uniqueSuffix();
        UUID ownTournament = insertTournament(profiles.get(Role.ORGANIZER), "own-" + suffix);
        UUID otherTournament = insertTournament(profiles.get(Role.OTHER_ORGANIZER), "other-" + suffix);
        UUID team = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id",
                UUID.class,
                "Matrix Team " + suffix,
                "matrix-team-" + suffix,
                profiles.get(Role.CAPTAIN));
        jdbcTemplate.update(
                "insert into public.team_members (team_id, profile_id) values (?, ?)", team, profiles.get(Role.CAPTAIN));
        UUID registration = jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, captain_profile_id, status)
                values (?, ?, ?, 'pending'::public.dotaops_registration_status)
                returning id
                """,
                UUID.class,
                otherTournament,
                team,
                profiles.get(Role.CAPTAIN));
        UUID liveTournament = insertTournament(profiles.get(Role.OTHER_ORGANIZER), "matches-" + suffix);
        jdbcTemplate.update("update public.tournaments set status = 'live' where id = ?", liveTournament);
        UUID match = jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, bracket_position)
                values (?, 'Final', 1, 1)
                returning id
                """,
                UUID.class,
                liveTournament);
        // A finished (failed) import, so no worker in another test claims it.
        UUID matchImport = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, dota_match_id, requested_by, status, error_code)
                values (?, ?, ?, 'error'::public.dotaops_import_status, 'MATCH_NOT_FOUND')
                returning id
                """,
                UUID.class,
                match,
                Long.toString(7_000_000_000L + Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 1_000_000_000L)),
                profiles.get(Role.CAPTAIN));
        ids = Map.of(
                "{ownTournament}", ownTournament.toString(),
                "{otherTournament}", otherTournament.toString(),
                "{team}", team.toString(),
                "{registration}", registration.toString(),
                "{match}", match.toString(),
                "{import}", matchImport.toString());
    }

    static Stream<Arguments> matrix() {
        String resetBracket = "/api/organizer/tournaments/{otherTournament}/bracket/reset";
        String draw = "{\"expectedMatchIds\":[\"00000000-0000-0000-0000-000000000001\"]}";
        return Stream.of(
                // Public reads need no sign-in; everything under /api/me, /api/organizer and /api/admin does.
                row(Role.ANON, "GET", "/api/public/tournaments", null, 200),
                row(Role.ANON, "GET", "/api/me/profile", null, 401),
                row(Role.ANON, "POST", "/api/teams", "{\"name\": \"Anon Team\", \"slug\": \"anon-team\"}", 401),
                row(Role.ANON, "GET", "/api/organizer/tournaments", null, 401),
                row(Role.ANON, "POST", resetBracket, draw, 401),
                row(Role.ANON, "GET", "/api/admin/audit-logs", null, 401),
                row(Role.ANON, "GET", "/api/me/notifications", null, 401),
                row(Role.ANON, "GET", "/api/match-imports/{import}", null, 401),

                // A player without a team has their own data and nothing else.
                row(Role.PLAYER, "GET", "/api/me/profile", null, 200),
                row(Role.PLAYER, "GET", "/api/me/notifications", null, 200),
                row(Role.PLAYER, "GET", "/api/organizer/tournaments", null, 403),
                row(Role.PLAYER, "PATCH", "/api/teams/{team}", "{\"description\": \"taken over\"}", 403),
                row(Role.PLAYER, "GET", "/api/teams/{team}/invitations", null, 403),
                row(Role.PLAYER, "POST", approve(), null, 403),
                row(Role.PLAYER, "POST", resetBracket, draw, 403),
                row(Role.PLAYER, "GET", "/api/admin/audit-logs", null, 403),
                row(Role.PLAYER, "POST", "/api/admin/analytics/refresh", null, 403),
                // Someone else's import does not exist for them (44. Razširi backend security, concurrency in recovery
                // teste): not found rather than forbidden, so an id never confirms that an import exists.
                row(Role.PLAYER, "GET", "/api/match-imports/{import}", null, 404),
                row(Role.PLAYER, "GET", "/api/match-imports/{import}/events", null, 404),

                // Captain is a capability on the own team, not a role: it opens the team and nothing of the tournament.
                row(Role.CAPTAIN, "PATCH", "/api/teams/{team}", "{\"description\": \"captain edit\"}", 200),
                row(Role.CAPTAIN, "GET", "/api/teams/{team}/invitations", null, 200),
                row(Role.CAPTAIN, "POST", approve(), null, 403),
                row(Role.CAPTAIN, "POST", resetBracket, draw, 403),
                row(Role.CAPTAIN, "GET", "/api/organizer/tournaments/{otherTournament}", null, 403),
                row(Role.CAPTAIN, "PATCH", "/api/organizer/matches/{match}/schedule", schedule(), 403),
                row(Role.CAPTAIN, "PATCH", "/api/organizer/matches/{match}/format", "{\"bestOf\":3}", 403),
                row(Role.CAPTAIN, "GET", "/api/match-imports/{import}", null, 200),
                row(Role.CAPTAIN, "GET", "/api/match-imports/{import}/events", null, 200),
                row(Role.CAPTAIN, "POST", "/api/match-imports/{import}/retry", null, 403),

                // An organizer manages their own tournaments only.
                row(Role.ORGANIZER, "GET", "/api/organizer/tournaments/{ownTournament}", null, 200),
                row(Role.ORGANIZER, "GET", "/api/organizer/tournaments/{otherTournament}", null, 403),
                row(Role.ORGANIZER, "PATCH", "/api/organizer/tournaments/{otherTournament}", "{\"title\": \"Taken\"}", 403),
                row(Role.ORGANIZER, "GET", "/api/organizer/tournaments/{otherTournament}/registrations", null, 403),
                row(Role.ORGANIZER, "POST", approve(), null, 403),
                row(Role.ORGANIZER, "POST", resetBracket, draw, 403),
                row(Role.ORGANIZER, "PATCH", "/api/organizer/matches/{match}/schedule", schedule(), 403),
                row(Role.ORGANIZER, "PATCH", "/api/organizer/matches/{match}/format", "{\"bestOf\":3}", 403),
                row(Role.ORGANIZER, "GET", "/api/organizer/tournaments/{otherTournament}/staff", null, 403),
                row(Role.ORGANIZER, "PATCH", "/api/teams/{team}", "{\"description\": \"organizer edit\"}", 403),
                row(Role.ORGANIZER, "GET", "/api/admin/audit-logs", null, 403),
                row(Role.ORGANIZER, "GET", "/api/match-imports/{import}", null, 404),
                row(Role.ORGANIZER, "POST", "/api/match-imports/{import}/retry", null, 404),
                row(Role.OTHER_ORGANIZER, "POST", approve(), null, 200),
                row(Role.OTHER_ORGANIZER, "PATCH", "/api/organizer/matches/{match}/schedule", schedule(), 200),
                row(Role.OTHER_ORGANIZER, "GET", "/api/match-imports/{import}", null, 200),

                // An admin is global.
                row(Role.ADMIN, "GET", "/api/organizer/tournaments/{otherTournament}", null, 200),
                row(Role.ADMIN, "GET", "/api/admin/audit-logs", null, 200),
                row(Role.ADMIN, "POST", approve(), null, 200),
                row(Role.ADMIN, "GET", "/api/match-imports/{import}/events", null, 200));
    }

    @ParameterizedTest(name = "{0} {1} {2} -> {4}")
    @MethodSource("matrix")
    void eachRoleGetsTheStatusTheMatrixAllows(Role role, String method, String path, String body, int expected)
            throws Exception {
        String resolved = path;
        for (Map.Entry<String, String> id : ids.entrySet()) {
            resolved = resolved.replace(id.getKey(), id.getValue());
        }
        MockHttpServletRequestBuilder call = request(HttpMethod.valueOf(method), resolved);
        if (body != null) {
            call.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (role != Role.ANON) {
            call.header("Authorization", bearer(role));
        }

        int actual = mockMvc.perform(call).andReturn().getResponse().getStatus();

        assertThat(actual).as("%s %s %s", role, method, path).isEqualTo(expected);
    }

    /** A profile update ignores fields the player may not set: the platform role and the Steam identity. */
    @Test
    void aProfileUpdateCannotRaiseTheRoleOrSetTheSteamId() throws Exception {
        mockMvc.perform(patch("/api/me/profile")
                        .header("Authorization", bearer(Role.PLAYER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName": "Renamed", "role": "admin", "steamId": "76561198000000001",
                                 "opendotaAccountId": 1, "authUserId": "%s"}
                                """.formatted(UUID.randomUUID())))
                .andExpect(status().isOk());

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "select display_name, role::text as role, steam_id, opendota_account_id, auth_user_id "
                        + "from public.profiles where auth_user_id = ?",
                authUsers.get(Role.PLAYER));
        assertThat(stored.get("display_name")).isEqualTo("Renamed");
        assertThat(stored.get("role")).isEqualTo("player");
        assertThat(stored.get("steam_id")).isNull();
        assertThat(stored.get("opendota_account_id")).isNull();
        assertThat(stored.get("auth_user_id")).isEqualTo(authUsers.get(Role.PLAYER));
    }

    private static Arguments row(Role role, String method, String path, String body, int expected) {
        return Arguments.of(role, method, path, body, expected);
    }

    private static String approve() {
        return "/api/organizer/tournaments/{otherTournament}/registrations/{registration}/approve";
    }

    private static String schedule() {
        return "{\"scheduledAt\": \"2030-01-01T18:00:00Z\"}";
    }

    private UUID insertTournament(UUID organizerProfileId, String slug) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug, title, status, format, organizer_profile_id, starts_at, registration_closes_at, is_public,
                  max_teams
                )
                values (
                  ?, ?, 'published'::public.dotaops_tournament_status,
                  'single_elimination'::public.dotaops_tournament_format, ?, now() + interval '14 days',
                  now() + interval '7 days', true, 8
                )
                returning id
                """,
                UUID.class,
                "matrix-" + slug,
                "Matrix " + slug,
                organizerProfileId);
    }

    private String bearer(Role role) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUsers.get(role), Instant.now());
    }
}
