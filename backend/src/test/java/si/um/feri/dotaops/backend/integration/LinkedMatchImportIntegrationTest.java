package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.MatchImportProcessor;
import si.um.feri.dotaops.backend.opendota.service.MatchPayloadSource;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClientException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #157 end to end on a real database: link through the API, process with the worker's code, read the result. */
@SpringBootTest(classes = {
        si.um.feri.dotaops.backend.BackendApplication.class,
        LinkedMatchImportIntegrationTest.PayloadStubConfig.class
})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class LinkedMatchImportIntegrationTest extends PostgresIntegrationTestSupport {

    private static final UUID ORGANIZER_AUTH_USER_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-ccccccccccc1");
    private static final UUID OTHER_ORGANIZER_AUTH_USER_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-ccccccccccc2");
    private static final UUID PLAYER_AUTH_USER_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-ccccccccccc3");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchImportRepository matchImportRepository;

    @Autowired
    private MatchImportProcessor processor;

    @Autowired
    private StubPayloadSource payloads;

    // Every test links games as the same organizer within seconds, which passes the per-user import limit.
    // RequestRateLimiterTest covers the limit; this class tests linking.
    @MockitoBean
    private RequestRateLimiter requestRateLimiter;

    private UUID organizerProfileId;
    private UUID teamA;
    private UUID teamB;
    private long teamAOpenDotaId;
    private long teamBOpenDotaId;
    private UUID matchId;

    @BeforeEach
    void seed() {
        organizerProfileId = upsertProfile(ORGANIZER_AUTH_USER_ID, "organizer");
        upsertProfile(OTHER_ORGANIZER_AUTH_USER_ID, "organizer");
        upsertProfile(PLAYER_AUTH_USER_ID, "player");
        String suffix = uniqueSuffix();
        teamAOpenDotaId = randomTeamId();
        teamBOpenDotaId = randomTeamId();
        teamA = insertTeam("Link A " + suffix, "link-a-" + suffix, teamAOpenDotaId);
        teamB = insertTeam("Link B " + suffix, "link-b-" + suffix, teamBOpenDotaId);
        UUID tournamentId = insertTournament(suffix);
        matchId = insertMatch(tournamentId, teamA, teamB);
    }

    @Test
    void organizerCannotLinkGamesBeforeStart() throws Exception {
        jdbcTemplate.update("""
                update public.tournaments set status = 'published'
                where id = (select tournament_id from public.matches where id = ?)
                """, matchId);
        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + randomDotaMatchId() + "\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.match_games where match_id = ?",
                Integer.class, matchId)).isZero();
    }

    @Test
    void linkedGameIsImportedWithSidesFromOpenDotaTeamIds() throws Exception {
        String dotaMatchId = randomDotaMatchId();
        payloads.put(dotaMatchId, payload(dotaMatchId, teamBOpenDotaId, teamAOpenDotaId, true));

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + dotaMatchId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.gameNumber").value(1))
                .andExpect(jsonPath("$.data.matchImport.status").value("queued"));

        process(dotaMatchId);

        mockMvc.perform(get("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].matchImport.status").value("ready"))
                .andExpect(jsonPath("$.data[0].radiantTeamId").value(teamB.toString()))
                .andExpect(jsonPath("$.data[0].direTeamId").value(teamA.toString()))
                .andExpect(jsonPath("$.data[0].winnerTeamId").value(teamB.toString()))
                .andExpect(jsonPath("$.data[0].sideSource").value("opendota_team"));
        assertThat(jdbcTemplate.queryForList(
                """
                select distinct mp.team_id
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                where mg.dota_match_id = ? and mp.is_radiant
                """,
                UUID.class,
                dotaMatchId)).containsExactly(teamB);
    }

    @Test
    void unresolvableSidesAskTheOrganizerAndAPickRequeuesTheImport() throws Exception {
        String dotaMatchId = randomDotaMatchId();
        payloads.put(dotaMatchId, payload(dotaMatchId, null, null, false));

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + dotaMatchId + "\",\"gameNumber\":2}"))
                .andExpect(status().isCreated());
        process(dotaMatchId);

        MatchImport failed = matchImportRepository.findByDotaMatchId(dotaMatchId).orElseThrow();
        assertThat(failed.errorCode()).isEqualTo(OpenDotaErrorCode.SIDE_RESOLUTION_FAILED);

        mockMvc.perform(put("/api/organizer/matches/" + matchId + "/games/2/sides")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"radiantTeamId\":\"" + teamA + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sideSource").value("organizer"))
                .andExpect(jsonPath("$.data.matchImport.status").value("queued"));
        process(dotaMatchId);

        mockMvc.perform(get("/api/match-imports/" + failed.id() + "/events")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[-1:].eventType").value("ready"));
        assertThat(jdbcTemplate.queryForObject(
                "select winner_team_id from public.match_games where dota_match_id = ?",
                UUID.class,
                dotaMatchId)).isEqualTo(teamB);
    }

    @Test
    void managerCanRetryAFailedLinkedImport() throws Exception {
        String dotaMatchId = randomDotaMatchId();
        payloads.fail(dotaMatchId, OpenDotaErrorCode.MATCH_NOT_FOUND);
        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + dotaMatchId + "\"}"))
                .andExpect(status().isCreated());
        process(dotaMatchId);
        UUID importId = matchImportRepository.findByDotaMatchId(dotaMatchId).orElseThrow().id();

        mockMvc.perform(post("/api/match-imports/" + importId + "/retry")
                        .header("Authorization", bearer(OTHER_ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/match-imports/" + importId + "/retry")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("queued"));
    }

    @Test
    void seriesAreNumberedInOrderAndGamesCannotBeLinkedTwice() throws Exception {
        String first = randomDotaMatchId();
        String second = randomDotaMatchId();

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games/series")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchIds\":[\"" + first + "\",\"" + second + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].gameNumber").value(1))
                .andExpect(jsonPath("$.data[1].gameNumber").value(2));

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + first + "\",\"gameNumber\":3}"))
                .andExpect(status().isConflict());

        UUID otherMatch = insertMatch(insertTournament(uniqueSuffix()), teamA, teamB);
        mockMvc.perform(post("/api/organizer/matches/" + otherMatch + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + first + "\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(delete("/api/organizer/matches/" + matchId + "/games/2")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isNoContent());
        assertThat(matchImportRepository.findByDotaMatchId(second)).isEmpty();
    }

    /**
     * Analytics plan, section 7, "The same game imported standalone, then linked": counted once, as the linked game.
     * The player's slot also carries a hero the catalog does not know, which keeps its provider id.
     */
    @Test
    void gameImportedStandaloneThenLinkedIsCountedOnceAsTheLinkedGame() throws Exception {
        UUID playerAuth = UUID.randomUUID();
        UUID player = upsertProfile(playerAuth, "player");
        long accountId = ThreadLocalRandom.current().nextLong(1_000_000L, 4_000_000_000L);
        jdbcTemplate.update("update public.profiles set opendota_account_id = ? where id = ?", accountId, player);
        String dotaMatchId = randomDotaMatchId();
        payloads.put(dotaMatchId, payload(dotaMatchId, teamAOpenDotaId, teamBOpenDotaId, true, accountId, 9_999));

        matchImportRepository.createQueued(dotaMatchId, player);
        process(dotaMatchId);
        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(playerAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverage.eligibleGames").value(1))
                .andExpect(jsonPath("$.data.coverage.standaloneGames").value(1));

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + dotaMatchId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.gameNumber").value(1));
        process(dotaMatchId);

        assertThat(jdbcTemplate.queryForList(
                "select match_id from public.match_games where dota_match_id = ?", UUID.class, dotaMatchId))
                .containsExactly(matchId);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.match_imports where dota_match_id = ?", Integer.class, dotaMatchId))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForList(
                """
                select distinct mp.team_id
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                where mg.dota_match_id = ?
                """,
                UUID.class,
                dotaMatchId)).containsExactlyInAnyOrder(teamA, teamB);
        assertThat(jdbcTemplate.queryForMap(
                """
                select count(*) as rows, count(*) filter (where mp.match_id = ?) as linked_rows,
                       max(mp.dota_hero_id) filter (where mp.profile_id = ?) as provider_hero,
                       count(*) filter (where mp.profile_id = ? and mp.hero_id is null) as without_hero
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                where mg.dota_match_id = ?
                """,
                matchId,
                player,
                player,
                dotaMatchId))
                .containsEntry("rows", 10L)
                .containsEntry("linked_rows", 10L)
                .containsEntry("provider_hero", 9_999)
                .containsEntry("without_hero", 1L);

        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(playerAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverage.eligibleGames").value(1))
                .andExpect(jsonPath("$.data.coverage.applicationLinkedGames").value(1))
                .andExpect(jsonPath("$.data.coverage.standaloneGames").value(0))
                .andExpect(jsonPath("$.data.coverage.excluded.missingHero").value(1))
                .andExpect(jsonPath("$.data.recentMatches[0].context").value("application"))
                .andExpect(jsonPath("$.data.heroes.length()").value(0));
    }

    @Test
    void aStandaloneGameCanBeLinkedOnlyAfterItsCurrentClaimFinishes() throws Exception {
        String dotaMatchId = randomDotaMatchId();
        MatchImport queued = matchImportRepository.createQueued(dotaMatchId, organizerProfileId);
        UUID claimToken = UUID.randomUUID();
        jdbcTemplate.update("""
                update public.match_imports
                set status = 'processing', claim_token = ?, attempt_count = 1,
                    lease_expires_at = now() + interval '5 minutes'
                where id = ?
                """, claimToken, queued.id());
        var link = post("/api/organizer/matches/" + matchId + "/games")
                .header("Authorization", bearer(ORGANIZER_AUTH_USER_ID))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dotaMatchId\":\"0" + dotaMatchId + "\"}");

        mockMvc.perform(link).andExpect(status().isConflict());
        assertThat(matchImportRepository.findById(queued.id()).orElseThrow().matchId()).isNull();

        matchImportRepository.retryClaimLater(queued.id(), claimToken, OpenDotaErrorCode.PROVIDER_TIMEOUT,
                "OpenDota timed out.", Duration.ofMinutes(1)).orElseThrow();
        mockMvc.perform(link)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.dotaMatchId").value(dotaMatchId))
                .andExpect(jsonPath("$.data.matchImport.id").value(queued.id().toString()));
        assertThat(matchImportRepository.findById(queued.id()).orElseThrow().matchId()).isEqualTo(matchId);
    }

    @Test
    void onlyManagersOfTheTournamentCanLinkGames() throws Exception {
        String body = "{\"dotaMatchId\":\"" + randomDotaMatchId() + "\"}";

        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(OTHER_ORGANIZER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(PLAYER_AUTH_USER_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/organizer/matches/" + matchId + "/games")
                        .header("Authorization", bearer(OTHER_ORGANIZER_AUTH_USER_ID)))
                .andExpect(status().isForbidden());
    }

    /** Claims this one import directly, so the test never touches imports created by other tests. */
    private void process(String dotaMatchId) {
        MatchImport matchImport = matchImportRepository.findByDotaMatchId(dotaMatchId).orElseThrow();
        UUID token = UUID.randomUUID();
        jdbcTemplate.update(
                """
                update public.match_imports
                set status = 'processing', claim_token = ?, attempt_count = attempt_count + 1,
                    lease_expires_at = now() + interval '5 minutes'
                where id = ?
                """,
                token,
                matchImport.id());
        processor.process(new ClaimedMatchImport(matchImportRepository.findById(matchImport.id()).orElseThrow(), token, 1));
    }

    private String payload(String dotaMatchId, Long radiantTeamId, Long direTeamId, boolean radiantWin) {
        return payload(dotaMatchId, radiantTeamId, direTeamId, radiantWin, null, null);
    }

    /** {@code firstAccountId} and {@code firstHeroId}, when given, go to the Radiant slot 0. */
    private String payload(
            String dotaMatchId,
            Long radiantTeamId,
            Long direTeamId,
            boolean radiantWin,
            Long firstAccountId,
            Integer firstHeroId
    ) {
        StringBuilder players = new StringBuilder();
        for (int slot = 0; slot < 10; slot++) {
            int playerSlot = slot < 5 ? slot : 128 + slot - 5;
            if (slot > 0) {
                players.append(',');
            }

            long accountId = slot == 0 && firstAccountId != null
                    ? firstAccountId
                    : ThreadLocalRandom.current().nextLong(1_000_000L, 4_000_000_000L);
            int heroId = slot == 0 && firstHeroId != null ? firstHeroId : slot + 1;
            players.append("""
                    {"account_id": %d, "player_slot": %d, "hero_id": %d, "kills": 3, "deaths": 2, "assists": 5}
                    """.formatted(accountId, playerSlot, heroId));
        }

        return """
                {
                  "match_id": %s,
                  "duration": 2100,
                  "start_time": 1780000000,
                  "radiant_win": %s,
                  "radiant_team_id": %s,
                  "dire_team_id": %s,
                  "players": [%s]
                }
                """.formatted(dotaMatchId, radiantWin, radiantTeamId, direTeamId, players);
    }

    private UUID insertTeam(String name, String slug, long opendotaTeamId) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, opendota_team_id) values (?, ?, ?) returning id",
                UUID.class,
                name,
                slug,
                opendotaTeamId);
    }

    private UUID insertTournament(String suffix) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, organizer_profile_id, starts_at, is_public, max_teams)
                values (?, ?, 'live', 'single_elimination', ?, now() + interval '14 days', true, 8)
                returning id
                """,
                UUID.class,
                "linked-import-" + suffix,
                "Linked Import " + suffix,
                organizerProfileId);
    }

    private UUID insertMatch(UUID tournamentId, UUID a, UUID b) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id)
                values (?, 'Final', 1, 'scheduled', 3, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                a,
                b);
    }

    private static long randomTeamId() {
        return ThreadLocalRandom.current().nextLong(100_000_000L, 9_000_000_000L);
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    @TestConfiguration
    static class PayloadStubConfig {

        @Bean
        @Primary
        StubPayloadSource stubPayloadSource(OpenDotaClient openDotaClient) {
            return new StubPayloadSource(openDotaClient);
        }
    }

    /** Serves canned JSON through the real parser, like the replay cache will. */
    static class StubPayloadSource implements MatchPayloadSource {

        private final OpenDotaClient openDotaClient;
        private final Map<String, String> bodies = new ConcurrentHashMap<>();
        private final Map<String, OpenDotaErrorCode> failures = new ConcurrentHashMap<>();

        StubPayloadSource(OpenDotaClient openDotaClient) {
            this.openDotaClient = openDotaClient;
        }

        void put(String dotaMatchId, String body) {
            bodies.put(dotaMatchId, body);
        }

        void fail(String dotaMatchId, OpenDotaErrorCode errorCode) {
            failures.put(dotaMatchId, errorCode);
        }

        @Override
        public FetchedMatchPayload fetch(long dotaMatchId) {
            String key = Long.toString(dotaMatchId);
            if (failures.containsKey(key)) {
                throw new OpenDotaClientException(failures.get(key), "Stubbed provider failure.");
            }

            var match = openDotaClient.parseMatch(dotaMatchId, bodies.get(key));
            return new FetchedMatchPayload(match, PayloadProvenance.live(match));
        }
    }
}
