package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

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
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClientException;

import static org.assertj.core.api.Assertions.assertThat;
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
