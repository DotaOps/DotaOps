package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.tournament.domain.MatchSlotName;
import si.um.feri.dotaops.backend.tournament.repository.MatchAdvancementRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #152: bracket generation and advancement stay consistent when requests arrive at the same moment. Two generate
 * requests leave one bracket, and every advancement is written and audited once.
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
class BracketConcurrencyIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String STAGE = "Playoffs";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchAdvancementRepository advancementRepository;

    private UUID organizerAuthUserId;
    private UUID tournamentId;
    private final List<UUID> teams = new ArrayList<>();

    @BeforeEach
    void seedFourApprovedTeams() {
        organizerAuthUserId = UUID.randomUUID();
        UUID organizerProfileId = upsertProfile(organizerAuthUserId, "organizer");
        String suffix = uniqueSuffix();
        tournamentId = jdbcTemplate.queryForObject(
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
                "bracket-race-" + suffix,
                "Bracket Race " + suffix,
                organizerProfileId);
        teams.clear();
        for (int seed = 1; seed <= 4; seed++) {
            UUID teamId = jdbcTemplate.queryForObject(
                    "insert into public.teams (name, slug) values (?, ?) returning id",
                    UUID.class,
                    "Bracket Race %d %s".formatted(seed, suffix),
                    "bracket-race-%d-%s".formatted(seed, suffix));
            jdbcTemplate.update(
                    """
                    insert into public.tournament_registrations (tournament_id, team_id, status, seed_number)
                    values (?, ?, 'approved'::public.dotaops_registration_status, ?)
                    """,
                    tournamentId,
                    teamId,
                    seed);
            teams.add(teamId);
        }
    }

    @RepeatedTest(5)
    void twoGenerateRequestsAtOnceLeaveOneBracket() throws Exception {
        List<MockHttpServletResponse> responses = runAtOnce(List.of(generate(false), generate(false)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        assertThat(matchCount()).isEqualTo(3);
    }

    @Test
    void aRegenerateAfterAMatchWentLiveIsRefusedAndDeletesNothing() throws Exception {
        mockMvc.perform(generate(false)).andExpect(status().isOk());
        UUID semifinal = matchAt(1, 1);
        mockMvc.perform(post("/api/organizer/matches/" + semifinal + "/start").header("Authorization", bearer()))
                .andExpect(status().isOk());
        List<UUID> before = matchIds();

        mockMvc.perform(generate(true)).andExpect(status().isConflict());

        assertThat(matchIds()).containsExactlyInAnyOrderElementsOf(before);
        assertThat(statusOf(semifinal)).isEqualTo("live");
    }

    /** Both semifinals finish at the same moment; the final receives both winners, each audited once. */
    @RepeatedTest(5)
    void twoFeederResultsAtOnceFillBothSlotsOfTheFinal() throws Exception {
        mockMvc.perform(generate(false)).andExpect(status().isOk());
        UUID firstSemifinal = matchAt(1, 1);
        UUID secondSemifinal = matchAt(1, 2);
        UUID firstWinner = teamA(firstSemifinal);
        UUID secondWinner = teamA(secondSemifinal);

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                result(firstSemifinal, firstWinner),
                result(secondSemifinal, secondWinner)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        UUID finalMatch = matchAt(2, 1);
        assertThat(jdbcTemplate.queryForList(
                "select unnest(array[team_a_id, team_b_id]) from public.matches where id = ?", UUID.class, finalMatch))
                .containsExactlyInAnyOrder(firstWinner, secondWinner);
        assertThat(advancementLogs(firstSemifinal)).isOne();
        assertThat(advancementLogs(secondSemifinal)).isOne();
    }

    @RepeatedTest(3)
    void theSameResultTwiceAtOnceAdvancesOnce() throws Exception {
        mockMvc.perform(generate(false)).andExpect(status().isOk());
        UUID semifinal = matchAt(1, 1);
        UUID winner = teamA(semifinal);

        List<MockHttpServletResponse> responses = runAtOnce(List.of(result(semifinal, winner), result(semifinal, winner)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        assertThat(advancementLogs(semifinal)).isOne();
    }

    @Test
    void theDatabaseRefusesASecondMatchAtTheSamePosition() throws Exception {
        mockMvc.perform(generate(false)).andExpect(status().isOk());

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                insert into public.matches (tournament_id, stage_name, round_name, round_number, bracket_position)
                values (?, ?, 'Semifinal', 1, 1)
                """,
                tournamentId,
                STAGE))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("matches_bracket_position_idx");
    }

    /** A slot that changed after advancement read it is not overwritten: the guarded write finds no row. */
    @Test
    void aGuardedAdvancementWriteRefusesASlotThatChanged() throws Exception {
        mockMvc.perform(generate(false)).andExpect(status().isOk());
        UUID finalMatch = matchAt(2, 1);
        UUID slotId = jdbcTemplate.queryForObject(
                "select id from public.match_slots where match_id = ? and slot = 'team_a'", UUID.class, finalMatch);
        jdbcTemplate.update("update public.match_slots set team_id = ? where id = ?", teams.get(3), slotId);

        assertThat(advancementRepository.updateSlotTeam(slotId, null, teams.get(0))).isFalse();
        assertThat(advancementRepository.updateTargetMatchTeam(finalMatch, MatchSlotName.TEAM_A, teams.get(3), teams.get(0)))
                .isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "select team_id from public.match_slots where id = ?", UUID.class, slotId)).isEqualTo(teams.get(3));

        assertThat(advancementRepository.updateSlotTeam(slotId, teams.get(3), teams.get(0))).isTrue();
    }

    private List<MockHttpServletResponse> runAtOnce(List<RequestBuilder> requests) throws Exception {
        CyclicBarrier start = new CyclicBarrier(requests.size());
        ExecutorService executor = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (RequestBuilder request : requests) {
                Callable<MockHttpServletResponse> call = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(request).andReturn().getResponse();
                };
                futures.add(executor.submit(call));
            }
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            executor.shutdownNow();
        }
    }

    private RequestBuilder generate(boolean forceRegenerate) throws Exception {
        return post("/api/organizer/tournaments/" + tournamentId + "/bracket/generate")
                .header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"stageName": "%s", "forceRegenerate": %s}
                        """.formatted(STAGE, forceRegenerate));
    }

    private RequestBuilder result(UUID matchId, UUID winnerTeamId) throws Exception {
        return patch("/api/organizer/matches/" + matchId + "/result")
                .header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"scoreA": 1, "scoreB": 0, "winnerTeamId": "%s"}
                        """.formatted(winnerTeamId));
    }

    private UUID matchAt(int roundNumber, int bracketPosition) {
        return jdbcTemplate.queryForObject(
                """
                select id from public.matches
                where tournament_id = ? and stage_name = ? and round_number = ? and bracket_position = ?
                """,
                UUID.class,
                tournamentId,
                STAGE,
                roundNumber,
                bracketPosition);
    }

    private UUID teamA(UUID matchId) {
        return jdbcTemplate.queryForObject("select team_a_id from public.matches where id = ?", UUID.class, matchId);
    }

    private String statusOf(UUID matchId) {
        return jdbcTemplate.queryForObject("select status::text from public.matches where id = ?", String.class, matchId);
    }

    private int matchCount() {
        return matchIds().size();
    }

    private List<UUID> matchIds() {
        return jdbcTemplate.queryForList(
                "select id from public.matches where tournament_id = ? and stage_name = ?",
                UUID.class,
                tournamentId,
                STAGE);
    }

    private int advancementLogs(UUID sourceMatchId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from public.match_advancement_audit_logs where source_match_id = ?",
                Integer.class,
                sourceMatchId);
    }

    private String bearer() throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(organizerAuthUserId, Instant.now());
    }
}
