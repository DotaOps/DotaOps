package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.MatchParseState;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.PlayerMatchHistory;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClientException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Import my recent matches" (plan section 3.2) on a real database, with OpenDota stubbed out. */
@SpringBootTest(classes = si.um.feri.dotaops.backend.BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class OwnMatchImportIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchImportRepository matchImportRepository;

    @MockitoBean
    private OpenDotaClient openDotaClient;

    private UUID authUserId;
    private UUID profileId;
    private long accountId;

    @BeforeEach
    void seed() {
        // A fresh player per test keeps the per-player rate limit out of the way.
        authUserId = UUID.randomUUID();
        profileId = upsertProfile(authUserId, "player");
        accountId = ThreadLocalRandom.current().nextLong(1_000_000L, 4_000_000_000L);
        jdbcTemplate.update("update public.profiles set opendota_account_id = ? where id = ?", accountId, profileId);
    }

    @Test
    void recentGamesAreQueuedFailedOnesRequeuedAndKnownOnesLeftAlone() throws Exception {
        String fresh = randomDotaMatchId();
        String failed = randomDotaMatchId();
        String known = randomDotaMatchId();
        MatchImport failedImport = matchImportRepository.createQueued(failed, profileId);
        matchImportRepository.markError(failedImport.id(), OpenDotaErrorCode.MATCH_NOT_FOUND, "Stubbed failure.");
        matchImportRepository.createQueued(known, profileId);
        when(openDotaClient.fetchRecentMatchIds(accountId, 50))
                .thenReturn(List.of(Long.parseLong(fresh), Long.parseLong(failed), Long.parseLong(known)));

        mockMvc.perform(post("/api/me/match-imports/recent").header("Authorization", bearer(authUserId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.found").value(3))
                .andExpect(jsonPath("$.data.queued").value(1))
                .andExpect(jsonPath("$.data.requeued").value(1))
                .andExpect(jsonPath("$.data.alreadyImported").value(1));

        assertThat(matchImportRepository.findByDotaMatchId(fresh).orElseThrow().status())
                .isEqualTo(MatchImportStatus.QUEUED);
        assertThat(matchImportRepository.findByDotaMatchId(failed).orElseThrow().status())
                .isEqualTo(MatchImportStatus.QUEUED);
        mockMvc.perform(get("/api/me/match-imports").header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.dotaMatchId == '" + fresh + "')].status").value("queued"));
    }

    @Test
    void fullHistoryFeedsInsightsAcrossBatchesWithoutDoubleCountingOrPublicAccess() throws Exception {
        int hero = ThreadLocalRandom.current().nextInt(10_000_000, 20_000_000);
        UUID heroId = historyHero(hero);
        historyHero(hero + 1);
        long start = Long.parseLong(randomDotaMatchId());
        var games = IntStream.range(0, 1200)
                .mapToObj(i -> new PlayerMatchHistory.Game(
                        start + i, 1_700_000_000L + i * 3600L, i < 600 ? hero : hero + 1,
                        true, i < 600, 4, 2, 6, 510, 610, null, null, null, 18000, null, null, 19, i < 600 ? 2400 : 2399))
                .toList();
        when(openDotaClient.fetchPlayerHistory(accountId)).thenReturn(new PlayerMatchHistory(games, 2));
        String auth = bearer(authUserId);
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/me/match-imports/history").header("Authorization", auth))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.imported").value(1200))
                    .andExpect(jsonPath("$.data.skipped").value(2));
        }
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.personal_match_history where profile_id = ?", Integer.class, profileId))
                .isEqualTo(1200);
        assertThat(jdbcTemplate.queryForObject(
                "select has_table_privilege('authenticated', 'public.personal_match_history', 'select')",
                Boolean.class)).isFalse();
        assertHistoryPagesAndInsights(auth, start);
        assertHistoryFiltersAndPrivacy(auth, heroId);
        assertDetailedGameTakesPrecedence(auth, start);
    }

    private void assertHistoryPagesAndInsights(String auth, long start) throws Exception {
        mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.population.games").value(1200))
                .andExpect(jsonPath("$.data.population.standaloneGames").value(1200))
                .andExpect(jsonPath("$.data.personalStats.heroesPlayed").value(2))
                .andExpect(jsonPath("$.data.personalStats.heroComparisons.length()").value(2))
                .andExpect(jsonPath("$.data.personalStats.heroComparisons[0].games").value(600))
                .andExpect(jsonPath("$.data.personalStats.heroComparisons[0].otherGames").value(600))
                .andExpect(jsonPath("$.data.personalStats.heroComparisons[0].avgKda").isNumber())
                .andExpect(jsonPath("$.data.personalStats.progress.groups.length()").value(12))
                .andExpect(jsonPath("$.data.personalStats.progress.groups[0].wins").value(100))
                .andExpect(jsonPath("$.data.personalStats.progress.groups[11].wins").value(0))
                .andExpect(jsonPath("$.data.personalStats.progress.groups[0].lastHitsPerMinute.games").value(0))
                .andExpect(jsonPath("$.data.personalStats.mostPlayed[0].progress.groups[0].games").value(50))
                .andExpect(jsonPath("$.data.personalStats.longGames.wins").value(600))
                .andExpect(jsonPath("$.data.personalStats.shortGames.wins").value(0))
                .andExpect(jsonPath("$.data.insights[*].rule.id", hasItem("personal.duration-split")))
                .andExpect(jsonPath("$.data.insights[*].rule.id", hasItem("personal.hero-vs-rest")));
        mockMvc.perform(get("/api/me/analytics/history").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1200))
                .andExpect(jsonPath("$.data.withDetails").value(0))
                .andExpect(jsonPath("$.data.games.length()").value(20))
                .andExpect(jsonPath("$.data.games[0].dotaMatchId").value(Long.toString(start + 1199)));
        mockMvc.perform(get("/api/me/analytics/history?page=59").header("Authorization", auth))
                .andExpect(jsonPath("$.data.games[19].dotaMatchId").value(Long.toString(start)));
        mockMvc.perform(get("/api/me/analytics/history?page=60").header("Authorization", auth))
                .andExpect(status().isBadRequest());
    }

    private void assertHistoryFiltersAndPrivacy(String auth, UUID heroId) throws Exception {
        mockMvc.perform(get("/api/me/analytics/insights/v2").param("teamId", UUID.randomUUID().toString())
                        .header("Authorization", auth))
                .andExpect(jsonPath("$.data.population.games").value(0))
                .andExpect(jsonPath("$.data.personalStats.heroesPlayed").value(0))
                .andExpect(jsonPath("$.data.personalStats.heroComparisons").isEmpty())
                .andExpect(jsonPath("$.data.personalStats.progress.groups").isEmpty())
                .andExpect(jsonPath("$.data.personalStats.recent").doesNotExist());
        mockMvc.perform(get("/api/me/analytics/insights/v2").param("from", "2023-11-15T00:00:00Z")
                        .header("Authorization", auth))
                .andExpect(jsonPath("$.data.population.games").value(1198))
                .andExpect(jsonPath("$.data.personalStats.datedGames").value(1198));
        mockMvc.perform(get("/api/me/analytics/snapshot").param("heroId", heroId.toString())
                        .header("Authorization", auth))
                .andExpect(jsonPath("$.data.summary.games").value(600))
                .andExpect(jsonPath("$.data.summary.wins").value(600));
        mockMvc.perform(get("/api/me/analytics/heroes/v2").header("Authorization", auth))
                .andExpect(jsonPath("$.data.baseline.games").value(1200))
                .andExpect(jsonPath("$.data.heroes.length()").value(2));
        UUID other = UUID.randomUUID();
        upsertProfile(other, "player");
        mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", bearer(other)))
                .andExpect(jsonPath("$.data.population.games").value(0));
        mockMvc.perform(get("/api/me/analytics/history").header("Authorization", bearer(other)))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    private void assertDetailedGameTakesPrecedence(String auth, long start) throws Exception {
        // A detailed import of the first win replaces it with a loss, keeping the total unchanged.
        MatchImport detailed = matchImportRepository.createQueued(Long.toString(start), profileId);
        jdbcTemplate.update("""
                insert into public.match_players (match_import_id, match_game_id, profile_id, player_slot, is_winner)
                values (?, ?, ?, 0, false)
                """, detailed.id(), detailed.matchGameId(), profileId);
        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", auth))
                .andExpect(jsonPath("$.data.summary.games").value(1200))
                .andExpect(jsonPath("$.data.summary.wins").value(599));
        mockMvc.perform(get("/api/me/analytics/history").header("Authorization", auth))
                .andExpect(jsonPath("$.data.total").value(1200))
                .andExpect(jsonPath("$.data.withDetails").value(1));
        jdbcTemplate.update("update public.profiles set opendota_account_id = null, steam_id = null where id = ?", profileId);
        mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", auth))
                .andExpect(jsonPath("$.data.population.games").value(1));
        mockMvc.perform(get("/api/me/analytics/history").header("Authorization", auth))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    private UUID historyHero(int id) {
        return jdbcTemplate.queryForObject("""
                insert into public.heroes (dota_hero_id, name, localized_name, slug, is_active)
                values (?, ?, ?, ?, true) returning id
                """, UUID.class, id, "npc_dota_hero_history_" + id, "History " + id, "history-" + id);
    }

    @Test
    void historyUsesTheVerifiedSteamLinkWhileAccountBootstrapIsPending() throws Exception {
        jdbcTemplate.update("update public.profiles set steam_id = ?, opendota_account_id = null where id = ?",
                Long.toString(76561197960265728L + accountId), profileId);
        var game = new PlayerMatchHistory.Game(Long.parseLong(randomDotaMatchId()), 1700000000L, null,
                false, true, 1, 0, 3, null, null, null, null, null, null, null, null, null, null);
        when(openDotaClient.fetchPlayerHistory(accountId)).thenReturn(new PlayerMatchHistory(List.of(game), 0));
        String auth = bearer(authUserId);
        mockMvc.perform(post("/api/me/match-imports/history").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(1));
        mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.population.games").value(1));
    }

    @Test
    void historyRequiresALinkedPlayerAndReportsPrivateHistorySeparatelyFromOutages() throws Exception {
        String auth = bearer(authUserId);
        when(openDotaClient.fetchPlayerHistory(accountId))
                .thenReturn(new PlayerMatchHistory(List.of(), 0))
                .thenThrow(new OpenDotaClientException(OpenDotaErrorCode.PROVIDER_UNAVAILABLE, "down"));
        mockMvc.perform(post("/api/me/match-imports/history")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/analytics/history")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/analytics/history?page=-1").header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/me/match-imports/history").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imported").value(0));
        mockMvc.perform(post("/api/me/match-imports/history").header("Authorization", auth))
                .andExpect(status().isServiceUnavailable());
        jdbcTemplate.update("update public.profiles set opendota_account_id = null, steam_id = null where id = ?", profileId);
        mockMvc.perform(post("/api/me/match-imports/history").header("Authorization", auth))
                .andExpect(status().isConflict());
    }

    @Test
    void anotherPlayersImportsAreNotListed() throws Exception {
        matchImportRepository.createQueued(randomDotaMatchId(), profileId);
        UUID otherAuthUserId = UUID.randomUUID();
        upsertProfile(otherAuthUserId, "player");

        mockMvc.perform(get("/api/me/match-imports").header("Authorization", bearer(otherAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void playerWithoutALinkedSteamAccountIsToldToLinkIt() throws Exception {
        jdbcTemplate.update("update public.profiles set opendota_account_id = null, steam_id = null where id = ?", profileId);

        mockMvc.perform(post("/api/me/match-imports/recent").header("Authorization", bearer(authUserId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Link your Steam account to import your matches."));
    }

    @Test
    void openDotaOutageIsReportedAsUnavailable() throws Exception {
        when(openDotaClient.fetchRecentMatchIds(anyLong(), anyInt()))
                .thenThrow(new OpenDotaClientException(OpenDotaErrorCode.PROVIDER_UNAVAILABLE, "down"));

        mockMvc.perform(post("/api/me/match-imports/recent").header("Authorization", bearer(authUserId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PROVIDER_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("OpenDota is temporarily unavailable. Try again later."));
    }

    @Test
    void signedOutVisitorsCannotImport() throws Exception {
        mockMvc.perform(post("/api/me/match-imports/recent")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/match-imports")).andExpect(status().isUnauthorized());
    }

    @Test
    void waitingForAParseKeepsTheAttemptBudgetAndShowsAsWaiting() throws Exception {
        String dotaMatchId = randomDotaMatchId();
        MatchImport queued = matchImportRepository.createQueued(dotaMatchId, profileId);
        UUID token = UUID.randomUUID();
        jdbcTemplate.update(
                """
                update public.match_imports
                set status = 'processing', claim_token = ?, attempt_count = attempt_count + 1,
                    lease_expires_at = now() + interval '5 minutes'
                where id = ?
                """,
                token,
                queued.id());

        assertThat(matchImportRepository.waitForParse(queued.id(), token, Duration.ofMinutes(1), 0, "Waiting."))
                .get()
                .extracting(MatchImport::status)
                .isEqualTo(MatchImportStatus.QUEUED);
        assertThat(matchImportRepository.waitForParse(queued.id(), token, Duration.ofMinutes(1), 1, "Again."))
                .as("the claim was released, so the old token no longer holds the import")
                .isEmpty();

        MatchParseState state = matchImportRepository.parseState(queued.id());
        assertThat(state.waiting()).isTrue();
        assertThat(state.checks()).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select attempt_count from public.match_imports where id = ?", Integer.class, queued.id()))
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select next_attempt_at > now() + interval '50 seconds' from public.match_imports where id = ?",
                Boolean.class,
                queued.id()))
                .isTrue();

        mockMvc.perform(get("/api/me/match-imports").header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].detail").value("waiting_for_parse"));
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}
