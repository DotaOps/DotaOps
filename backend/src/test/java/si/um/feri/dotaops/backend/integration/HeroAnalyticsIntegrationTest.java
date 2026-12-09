package si.um.feri.dotaops.backend.integration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

/**
 * Hero Analytics V2 {@code GET /api/me/analytics/heroes/v2} ({@code docs/reference/hero-analytics-v2.md}) on a real database.
 * Each test seeds, in a rolled-back transaction that the requests join, the player's games:
 *
 * <ul>
 *   <li>Hero 1 (active): five finished tournament games, three won, GPM 500, 550, 600, 650 and 700, tower damage in
 *   three of them (1000, 2000, 3000); a sixth game without a winner and a seventh, cancelled one.</li>
 *   <li>Hero 2 (no longer active): one standalone game, won, GPM 400.</li>
 *   <li>A tournament game whose hero is not in the catalog (Dota hero id 999123), lost, GPM 300.</li>
 *   <li>Hero 3 (active) is never played.</li>
 * </ul>
 * Another player is in the same games on hero 1 with GPM 900; none of it may count.
 */
@SpringBootTest(classes = si.um.feri.dotaops.backend.BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class HeroAnalyticsIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String PATH = "/api/me/analytics/heroes/v2";
    private static final int UNKNOWN_DOTA_HERO = 999_123;

    @Autowired
    private MockMvc mockMvc;

    private record Fixture(UUID authUserId, UUID profileId, UUID heroOne, UUID heroTwo, UUID heroThree, UUID tournament) {
    }

    @Test
    void theTableBaselineAndDetailMatchTheStoredGames() {
        rolledBack(fixture -> mockMvc.perform(request(fixture).param("selectedHeroId", fixture.heroOne().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                .andExpect(jsonPath("$.data.minimumSample").value(5))
                .andExpect(jsonPath("$.data.coverage.games").value(7))
                .andExpect(jsonPath("$.data.coverage.applicationLinkedGames").value(6))
                .andExpect(jsonPath("$.data.coverage.standaloneGames").value(1))
                .andExpect(jsonPath("$.data.coverage.unknownHeroGames").value(1))
                .andExpect(jsonPath("$.data.coverage.unknownOutcomeGames").value(1))
                .andExpect(jsonPath("$.data.baseline.games").value(7))
                // (500 + 550 + 600 + 650 + 700 + 400 + 300) / 7
                .andExpect(jsonPath("$.data.baseline.metrics[?(@.key == 'gpm')].value").value(528.57))
                .andExpect(jsonPath("$.data.heroes.length()").value(2))
                .andExpect(jsonPath("$.data.heroes[0].hero.id").value(fixture.heroOne().toString()))
                .andExpect(jsonPath("$.data.heroes[0].hero.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.heroes[0].games").value(5))
                .andExpect(jsonPath("$.data.heroes[0].wins").value(3))
                .andExpect(jsonPath("$.data.heroes[0].sufficient").value(true))
                .andExpect(jsonPath("$.data.heroes[0].usagePct").value(71.43))
                .andExpect(jsonPath("$.data.heroes[0].metrics[?(@.key == 'gpm')].value").value(600.0))
                .andExpect(jsonPath("$.data.heroes[1].hero.id").value(fixture.heroTwo().toString()))
                .andExpect(jsonPath("$.data.heroes[1].hero.status").value("INACTIVE"))
                .andExpect(jsonPath("$.data.heroes[1].sufficient").value(false))
                .andExpect(jsonPath("$.data.unknownHeroes[0].dotaHeroId").value(UNKNOWN_DOTA_HERO))
                .andExpect(jsonPath("$.data.unknownHeroes[0].games").value(1))
                .andExpect(jsonPath("$.data.selected.state").value("OK"))
                .andExpect(jsonPath("$.data.selected.games").value(5))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'winRate')].hero.value").value(60.0))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'towerDamage')].hero.value").value(2000.0))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'towerDamage')].hero.games").value(3))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'towerDamage')].hero.coveragePct").value(60.0))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'towerDamage')].hero.sufficient").value(false))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'gpm')].baseline.value").value(528.57))
                .andExpect(jsonPath("$.data.selected.recentForm.current.games").value(5))
                .andExpect(jsonPath("$.data.selected.recentForm.comparable").value(false))
                .andExpect(jsonPath("$.data.selected.recentForm.games.length()").value(5))
                .andExpect(jsonPath("$.data.selected.mastery.verdict").exists()));
    }

    @Test
    void aNeverPlayedHeroIsEmptyWithoutAVerdictAndChangesNothingElse() {
        rolledBack(fixture -> mockMvc.perform(request(fixture).param("selectedHeroId", fixture.heroThree().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.selectedHeroId").value(fixture.heroThree().toString()))
                .andExpect(jsonPath("$.data.scope.heroFilterId").isEmpty())
                .andExpect(jsonPath("$.data.coverage.games").value(7))
                .andExpect(jsonPath("$.data.heroes.length()").value(2))
                .andExpect(jsonPath("$.data.selected.hero.name").value("Integration Hero Three"))
                .andExpect(jsonPath("$.data.selected.hero.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.selected.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.selected.games").value(0))
                .andExpect(jsonPath("$.data.selected.metrics[?(@.key == 'gpm')].hero.value").value(contains(nullValue())))
                .andExpect(jsonPath("$.data.selected.mastery").isEmpty()));

        rolledBack(fixture -> mockMvc.perform(request(fixture).param("selectedHeroId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selected.hero.status").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.selected.state").value("EMPTY")));
    }

    @Test
    void theHeroFilterNarrowsTheDataAndTheSelectionStaysASelection() {
        rolledBack(fixture -> {
            mockMvc.perform(request(fixture)
                            .param("heroFilterId", fixture.heroTwo().toString())
                            .param("selectedHeroId", fixture.heroOne().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.heroFilterId").value(fixture.heroTwo().toString()))
                    .andExpect(jsonPath("$.data.coverage.games").value(1))
                    .andExpect(jsonPath("$.data.coverage.unknownOutcomeGames").value(0))
                    .andExpect(jsonPath("$.data.heroes.length()").value(1))
                    .andExpect(jsonPath("$.data.baseline.games").value(7))
                    .andExpect(jsonPath("$.data.selected.outsideHeroFilter").value(true))
                    .andExpect(jsonPath("$.data.selected.state").value("EMPTY"));

            mockMvc.perform(request(fixture).param("hero_id", fixture.heroTwo().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.heroFilterId").value(fixture.heroTwo().toString()));
            mockMvc.perform(request(fixture)
                            .param("heroFilterId", fixture.heroTwo().toString())
                            .param("heroId", fixture.heroOne().toString()))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(request(fixture).param("tournamentId", fixture.tournament().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.coverage.games").value(6))
                    .andExpect(jsonPath("$.data.coverage.standaloneGames").value(0))
                    .andExpect(jsonPath("$.data.baseline.games").value(6));
        });
    }

    @Test
    void onlyThePlayerThemselvesCanReadIt() {
        rolledBack(fixture -> {
            mockMvc.perform(request(fixture).param("profileId", UUID.randomUUID().toString()))
                    .andExpect(status().isForbidden());

            UUID organizer = UUID.randomUUID();
            upsertProfile(organizer, "organizer");
            mockMvc.perform(get(PATH).header("Authorization", bearer(organizer))).andExpect(status().isForbidden());
            mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());

            UUID stranger = UUID.randomUUID();
            upsertProfile(stranger, "player");
            mockMvc.perform(get(PATH).header("Authorization", bearer(stranger)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("EMPTY"))
                    .andExpect(jsonPath("$.data.heroes.length()").value(0))
                    .andExpect(jsonPath("$.data.baseline.metrics[?(@.key == 'gpm')].value").value(contains(nullValue())));
        });
    }

    // --- fixture ---------------------------------------------------------------------------------------------------

    private Fixture seed() {
        String suffix = uniqueSuffix();
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");
        UUID otherProfile = upsertProfile(UUID.randomUUID(), "player");
        UUID heroOne = insertHero("Integration Hero One", true);
        UUID heroTwo = insertHero("Integration Hero Two", false);
        UUID heroThree = insertHero("Integration Hero Three", true);
        UUID teamA = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class,
                "Hero V2 A " + suffix, "hero-v2-a-" + suffix);
        UUID teamB = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class,
                "Hero V2 B " + suffix, "hero-v2-b-" + suffix);
        UUID tournament = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '30 days', false, 8)
                returning id
                """,
                UUID.class, "hero-v2-" + suffix, "Hero V2 Cup " + suffix);
        UUID match = jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id)
                values (?, 'Final', 1, 'finished', 9, ?, ?)
                returning id
                """,
                UUID.class, tournament, teamA, teamB);

        int[] gpm = {500, 550, 600, 650, 700};
        Integer[] towerDamage = {1000, null, 2000, null, 3000};
        for (int index = 0; index < 5; index++) {
            boolean won = index < 3;
            UUID game = insertGame(match, index + 1, "finished", teamA, teamB, won ? teamA : teamB, 10 + index);
            insertPlayer(game, match, teamA, profileId, heroOne, null, true, gpm[index], towerDamage[index]);
            insertPlayer(game, match, teamB, otherProfile, heroOne, null, false, 900, 9000);
        }
        UUID undecided = insertGame(match, 6, "live", teamA, teamB, null, 5);
        insertPlayer(undecided, match, teamA, profileId, heroOne, null, true, 800, null);
        UUID cancelled = insertGame(match, 7, "cancelled", teamA, teamB, teamA, 4);
        insertPlayer(cancelled, match, teamA, profileId, heroOne, null, true, 800, null);
        UUID unknownHero = insertGame(match, 8, "finished", teamA, teamB, teamB, 3);
        insertPlayer(unknownHero, match, teamA, profileId, null, UNKNOWN_DOTA_HERO, true, 300, null);

        UUID standalone = insertGame(null, 1, "finished", null, null, null, 2);
        insertPlayer(standalone, null, null, profileId, heroTwo, null, true, 400, null);
        jdbcTemplate.update("update public.match_players set is_winner = true where match_game_id = ?", standalone);

        return new Fixture(authUserId, profileId, heroOne, heroTwo, heroThree, tournament);
    }

    private UUID insertHero(String name, boolean active) {
        int dotaHeroId = ThreadLocalRandom.current().nextInt(700_000, 799_999);
        return jdbcTemplate.queryForObject(
                """
                insert into public.heroes (dota_hero_id, name, localized_name, slug, is_active)
                values (?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class, dotaHeroId, "npc_dota_hero_v2_" + dotaHeroId, name, "hero-v2-" + dotaHeroId, active);
    }

    /** A game played {@code hoursAgo} hours ago. */
    private UUID insertGame(UUID matchId, int number, String status, UUID radiant, UUID dire, UUID winner, int hoursAgo) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, 2000, now() - make_interval(hours => ?))
                returning id
                """,
                UUID.class, matchId, number, status, randomDotaMatchId(), radiant, dire, winner, hoursAgo);
    }

    private void insertPlayer(
            UUID gameId,
            UUID matchId,
            UUID teamId,
            UUID profileId,
            UUID heroId,
            Integer dotaHeroId,
            boolean radiant,
            int goldPerMinute,
            Integer towerDamage
    ) {
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                on conflict (dota_match_id) do update set status = excluded.status
                returning id
                """,
                UUID.class, matchId, gameId);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, dota_hero_id, player_slot,
                   is_radiant, team_side, kills, deaths, assists, gold_per_min, xp_per_min, hero_damage, tower_damage)
                values (?, ?, ?, ?, ?, ?, coalesce(?, (select h.dota_hero_id from public.heroes h where h.id = ?)), ?,
                        ?, ?, 4, 2, 6, ?, 600, 20000, ?)
                """,
                importId, matchId, gameId, teamId, profileId, heroId, dotaHeroId, heroId, radiant ? 0 : 128, radiant,
                radiant ? "RADIANT" : "DIRE", goldPerMinute, towerDamage);
    }

    private MockHttpServletRequestBuilder request(Fixture fixture) throws Exception {
        return get(PATH).header("Authorization", bearer(fixture.authUserId()));
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    private void rolledBack(ThrowingBody body) {
        inRolledBackTransaction(() -> {
            try {
                body.run(seed());
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run(Fixture fixture) throws Exception;
    }
}
