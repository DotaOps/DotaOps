package si.um.feri.dotaops.backend.integration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

import si.um.feri.dotaops.backend.analytics.service.WinProbabilityModel;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The public games list and game page ({@code docs/reference/public-analytics-api.md} sections 10-14) on a real database,
 * without a login. A public, finished tournament P holds one series of team A against team B (A won the series):
 * <ul>
 *   <li>G1, ten hours ago: A on Radiant won; parsed with the V42 data (timelines, kills, teamfights, lanes, items);</li>
 *   <li>G2, five hours ago: A on Dire lost; patch 61; unparsed, with a draft;</li>
 *   <li>G3, three hours ago: A on Radiant won; nine player rows (B's fifth player missing);</li>
 *   <li>G4: cancelled with a winner; G5: no winner yet.</li>
 * </ul>
 * The same teams also play in a private tournament and in a public tournament still in draft, and A's first player
 * has a standalone game; none of these may be listed or open. That player's own game page
 * ({@code docs/reference/own-game-api.md}) opens all of them except the cancelled one. Everything runs in a rolled-back
 * transaction that the requests join.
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
class PublicGamesIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WinProbabilityModel winProbabilityModel;

    @Test
    void listShowsPublicGamesNewestFirstWithBothSides() {
        rolledBack(f -> {
            perform(get("/api/public/games").param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(header().string("Cache-Control", containsString("public")))
                    .andExpect(jsonPath("$.data.page.totalElements").value(3))
                    .andExpect(jsonPath("$.data.page.size").value(25))
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g3, f.g2, f.g1)))
                    // G3: nine rows, B (Dire) misses its fifth player.
                    .andExpect(jsonPath("$.data.items[0].radiant.players", hasSize(5)))
                    .andExpect(jsonPath("$.data.items[0].dire.players", hasSize(4)))
                    .andExpect(jsonPath("$.data.items[0].gameNumber").value(3))
                    .andExpect(jsonPath("$.data.items[0].tournament.id").value(f.publicTournament.toString()))
                    .andExpect(jsonPath("$.data.items[0].series.id").value(f.series.toString()))
                    .andExpect(jsonPath("$.data.items[0].series.roundName").value("Final"))
                    .andExpect(jsonPath("$.data.items[0].series.bestOf").value(5))
                    // G2: A on Dire lost; the winner side comes from winner_team_id.
                    .andExpect(jsonPath("$.data.items[1].radiant.team.id").value(f.teamB.toString()))
                    .andExpect(jsonPath("$.data.items[1].dire.team.id").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.items[1].winnerSide").value("RADIANT"))
                    .andExpect(jsonPath("$.data.items[1].parsed").value(false))
                    .andExpect(jsonPath("$.data.items[1].patch.id").value(61))
                    // G1: parsed, stored score and side, slot order, an unlinked player.
                    .andExpect(jsonPath("$.data.items[2].parsed").value(true))
                    .andExpect(jsonPath("$.data.items[2].winnerSide").value("RADIANT"))
                    .andExpect(jsonPath("$.data.items[2].radiant.score").value(20))
                    .andExpect(jsonPath("$.data.items[2].dire.score").value(10))
                    .andExpect(jsonPath("$.data.items[2].radiant.team.name").value(f.teamAName))
                    .andExpect(jsonPath("$.data.items[2].radiant.players[0].slot").value(0))
                    .andExpect(jsonPath("$.data.items[2].radiant.players[0].hero.id").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.items[2].radiant.players[0].player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.items[2].dire.players[0].slot").value(128))
                    .andExpect(jsonPath("$.data.items[2].dire.players[4].player").value(nullValue()))
                    .andExpect(jsonPath("$.data.items[2].dire.players[4].hero.id").value(f.heroes.get(9).toString()));
        });
    }

    @Test
    void listFiltersByTeamPlayerHeroSeriesPatchAndTime() {
        rolledBack(f -> {
            // The team filter alone already leaves out the private, draft and standalone games.
            perform(get("/api/public/games").param("teamId", f.teamA.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g3, f.g2, f.g1)));
            perform(get("/api/public/games").param("profileId", f.aPlayers.get(0).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g3, f.g2, f.g1)));
            // Hero 9 is B's fifth player, missing from G3.
            perform(get("/api/public/games").param("heroId", f.heroes.get(9).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g2, f.g1)));
            perform(get("/api/public/games").param("seriesId", f.series.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.page.totalElements").value(3));
            perform(get("/api/public/games").param("teamId", f.teamA.toString()).param("patchId", "61"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g2)));
            perform(get("/api/public/games")
                    .param("teamId", f.teamA.toString())
                    .param("from", Instant.now().minus(7, ChronoUnit.HOURS).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g3, f.g2)));
            // An id that matches nothing is an empty page, not an error.
            perform(get("/api/public/games").param("teamId", UUID.randomUUID().toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.page.totalElements").value(0))
                    .andExpect(jsonPath("$.data.items", hasSize(0)));
            // Paging: the total is known on every page, also past the end.
            perform(get("/api/public/games").param("teamId", f.teamA.toString()).param("size", "2").param("page", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items[*].dotaMatchId").value(contains(f.g1)))
                    .andExpect(jsonPath("$.data.page.totalPages").value(2))
                    .andExpect(jsonPath("$.data.page.hasPrevious").value(true))
                    .andExpect(jsonPath("$.data.page.hasNext").value(false));
            perform(get("/api/public/games").param("teamId", f.teamA.toString()).param("page", "5"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(0)))
                    .andExpect(jsonPath("$.data.page.totalElements").value(3));
        });
    }

    @Test
    void gamesOutsideTheDatasetAreNotFound() {
        rolledBack(f -> {
            for (String hidden : List.of(f.cancelledGame, f.undecidedGame, f.privateGame, f.draftTournamentGame,
                    f.standaloneGame, "1")) {
                perform(get("/api/public/games/" + hidden))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            }
            perform(get("/api/public/games/" + f.g1)).andExpect(status().isOk());
        });
    }

    @Test
    void invalidParametersAreBadRequests() {
        rolledBack(f -> {
            perform(get("/api/public/games/12ab")).andExpect(status().isBadRequest());
            perform(get("/api/public/games/123456789012345678901")).andExpect(status().isBadRequest());
            perform(get("/api/public/games").param("size", "201")).andExpect(status().isBadRequest());
            perform(get("/api/public/games").param("size", "0")).andExpect(status().isBadRequest());
            perform(get("/api/public/games").param("page", "-1")).andExpect(status().isBadRequest());
            perform(get("/api/public/games").param("patchId", "-1")).andExpect(status().isBadRequest());
            perform(get("/api/public/games").param("teamId", "not-a-uuid")).andExpect(status().isBadRequest());
            perform(get("/api/public/games")
                    .param("from", "2026-09-01T00:00:00Z")
                    .param("to", "2026-08-01T00:00:00Z"))
                    .andExpect(status().isBadRequest());
        });
    }

    @Test
    void unparsedGameIsPartialWithItsSeriesAndDraft() {
        rolledBack(f -> {
            perform(get("/api/public/games/" + f.g2))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                    .andExpect(jsonPath("$.data.parsed").value(false))
                    .andExpect(jsonPath("$.data.timeline").value(nullValue()))
                    .andExpect(jsonPath("$.data.laning").value(nullValue()))
                    .andExpect(jsonPath("$.data.firstBloodSeconds").value(nullValue()))
                    .andExpect(jsonPath("$.data.objectives", hasSize(0)))
                    .andExpect(jsonPath("$.data.radiant.team.id").value(f.teamB.toString()))
                    .andExpect(jsonPath("$.data.radiant.score").value(nullValue()))
                    .andExpect(jsonPath("$.data.winnerSide").value("RADIANT"))
                    .andExpect(jsonPath("$.data.players", hasSize(10)))
                    .andExpect(jsonPath("$.data.players[0].side").value("RADIANT"))
                    .andExpect(jsonPath("$.data.players[0].won").value(true))
                    .andExpect(jsonPath("$.data.players[5].side").value("DIRE"))
                    .andExpect(jsonPath("$.data.players[5].won").value(false))
                    .andExpect(jsonPath("$.data.players[0].build").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].items").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].laning.kills10").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].laning.gold10").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].vision.observersPlaced").value(nullValue()))
                    // The series: G1-G3 with pages, G5 without (no winner), G4 left out (cancelled).
                    .andExpect(jsonPath("$.data.series.id").value(f.series.toString()))
                    .andExpect(jsonPath("$.data.series.games[*].gameNumber").value(contains(1, 2, 3, 5)))
                    .andExpect(jsonPath("$.data.series.games[0].dotaMatchId").value(f.g1))
                    .andExpect(jsonPath("$.data.series.games[1].current").value(true))
                    .andExpect(jsonPath("$.data.series.games[0].current").value(false))
                    .andExpect(jsonPath("$.data.series.games[3].dotaMatchId").value(nullValue()))
                    .andExpect(jsonPath("$.data.series.games[3].winnerSide").value(nullValue()))
                    // Draft: Radiant (B) bans hero 10 first, then both sides pick.
                    .andExpect(jsonPath("$.data.draft", hasSize(11)))
                    .andExpect(jsonPath("$.data.draft[0].order").value(0))
                    .andExpect(jsonPath("$.data.draft[0].isPick").value(false))
                    .andExpect(jsonPath("$.data.draft[0].side").value("RADIANT"))
                    .andExpect(jsonPath("$.data.draft[0].hero.id").value(f.heroes.get(10).toString()))
                    .andExpect(jsonPath("$.data.draft[1].isPick").value(true));
        });
    }

    @Test
    void parsedGameHasTimelineLanesBuildsAndHeroAverages() {
        rolledBack(f -> {
            perform(get("/api/public/games/" + f.g1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("FULL"))
                    .andExpect(jsonPath("$.data.parsed").value(true))
                    .andExpect(jsonPath("$.data.firstBloodSeconds").value(95))
                    .andExpect(jsonPath("$.data.radiant.score").value(20))
                    .andExpect(jsonPath("$.data.winnerSide").value("RADIANT"))
                    .andExpect(jsonPath("$.data.patch.id").value(60))
                    // Objectives: buildings keep their key, others have none.
                    .andExpect(jsonPath("$.data.objectives", hasSize(2)))
                    .andExpect(jsonPath("$.data.objectives[0].objective").value("tower"))
                    .andExpect(jsonPath("$.data.objectives[0].side").value("RADIANT"))
                    .andExpect(jsonPath("$.data.objectives[0].building").value("npc_dota_badguys_tower1_mid"))
                    .andExpect(jsonPath("$.data.objectives[1].objective").value("roshan"))
                    .andExpect(jsonPath("$.data.objectives[1].building").value(nullValue()))
                    // Timeline.
                    .andExpect(jsonPath("$.data.timeline.radiantGoldAdv").value(contains(0, 100, -200)))
                    .andExpect(jsonPath("$.data.timeline.radiantXpAdv").value(contains(0, 50, 80)))
                    .andExpect(jsonPath("$.data.timeline.kills", hasSize(4)))
                    .andExpect(jsonPath("$.data.timeline.kills[0].timeSeconds").value(100))
                    .andExpect(jsonPath("$.data.timeline.kills[3].victimSlot").value(nullValue()))
                    .andExpect(jsonPath("$.data.timeline.teamfights", hasSize(1)))
                    .andExpect(jsonPath("$.data.timeline.teamfights[0].radiantGoldDelta").value(1200))
                    .andExpect(jsonPath("$.data.timeline.teamfights[0].direXpDelta").value(nullValue()))
                    // Win probability: one value per minute, scored from the stored arrays (objectives come later).
                    .andExpect(jsonPath("$.data.timeline.winProbability.modelVersion")
                            .value(WinProbabilityModel.MODEL_VERSION))
                    .andExpect(jsonPath("$.data.timeline.winProbability.radiant").value(contains(
                            winProbabilityModel.score(List.of(0, 100, -200), List.of(0, 50, 80), List.of())
                                    .radiant().stream().map(BigDecimal::doubleValue).toArray())))
                    // Slot 0: kills before 10:00 count (599 does, 600 does not).
                    .andExpect(jsonPath("$.data.players[0].laning.kills10").value(2))
                    .andExpect(jsonPath("$.data.players[0].laning.deaths10").value(0))
                    .andExpect(jsonPath("$.data.players[5].laning.kills10").value(0))
                    .andExpect(jsonPath("$.data.players[5].laning.deaths10").value(1))
                    .andExpect(jsonPath("$.data.players[6].laning.kills10").value(1))
                    .andExpect(jsonPath("$.data.players[6].laning.deaths10").value(1))
                    .andExpect(jsonPath("$.data.players[0].laning.gold5").value(1500))
                    .andExpect(jsonPath("$.data.players[1].laning.gold5").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].laning.gold10").value(4000))
                    // Hero 0's mean over counted rows: 4000 (G1) and 3001 (G3); the private game's 9999 is left out.
                    .andExpect(jsonPath("$.data.players[0].laning.heroAvgGold10").value(3500.5))
                    .andExpect(jsonPath("$.data.players[0].laning.gold10VsHeroAvg").value(499.5))
                    .andExpect(jsonPath("$.data.players[0].laning.heroAvgLastHits10").value(70.0))
                    .andExpect(jsonPath("$.data.players[0].laning.lastHits10VsHeroAvg").value(0.0))
                    .andExpect(jsonPath("$.data.players[0].laning.laneEfficiencyPct").value(88))
                    .andExpect(jsonPath("$.data.players[0].vision.observersPlaced").value(3))
                    .andExpect(jsonPath("$.data.players[0].vision.stunSeconds").value(12.5))
                    .andExpect(jsonPath("$.data.players[0].isRoaming").value(false))
                    .andExpect(jsonPath("$.data.players[0].positionConfidence").value("high"))
                    // Items: known, empty and unknown slots.
                    .andExpect(jsonPath("$.data.players[0].items.main", hasSize(6)))
                    .andExpect(jsonPath("$.data.players[0].items.main[0].key").value(f.itemKey))
                    .andExpect(jsonPath("$.data.players[0].items.main[0].name").value("Test Blade"))
                    .andExpect(jsonPath("$.data.players[0].items.main[1]").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].items.main[2].id").value(f.unknownItemId))
                    .andExpect(jsonPath("$.data.players[0].items.main[2].name").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].items.backpack", hasSize(3)))
                    .andExpect(jsonPath("$.data.players[0].items.backpack[0]").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].items.neutral.id").value(f.itemId))
                    // Build: purchases in order (unknown key kept) and the skill order from level 1.
                    .andExpect(jsonPath("$.data.players[0].build.purchases[*].timeSeconds").value(contains(-90, 300)))
                    .andExpect(jsonPath("$.data.players[0].build.purchases[0].item.id").value(f.itemId))
                    .andExpect(jsonPath("$.data.players[0].build.purchases[1].item.key").value("zz_not_an_item"))
                    .andExpect(jsonPath("$.data.players[0].build.purchases[1].item.id").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].build.skillOrder[0].level").value(1))
                    .andExpect(jsonPath("$.data.players[0].build.skillOrder[0].ability.name").value("Test Strike"))
                    .andExpect(jsonPath("$.data.players[0].build.skillOrder[0].ability.isTalent").value(false))
                    .andExpect(jsonPath("$.data.players[0].build.skillOrder[1].ability.id").value(f.unknownAbilityId))
                    .andExpect(jsonPath("$.data.players[0].build.skillOrder[1].ability.name").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[1].build.purchases", hasSize(0)))
                    .andExpect(jsonPath("$.data.players[1].build.skillOrder", hasSize(0)))
                    .andExpect(jsonPath("$.data.players[2].build").value(nullValue()))
                    // Lanes: top 2v2 even, mid 1v1 even, bot 1v1 won by Radiant; a roamer and a jungler apart.
                    .andExpect(jsonPath("$.data.laning.lanes[*].lane").value(contains("TOP", "MID", "BOT")))
                    .andExpect(jsonPath("$.data.laning.lanes[0].radiantSlots").value(contains(2, 3)))
                    .andExpect(jsonPath("$.data.laning.lanes[0].direSlots").value(contains(130, 131)))
                    .andExpect(jsonPath("$.data.laning.lanes[0].radiantGold10").value(5500))
                    .andExpect(jsonPath("$.data.laning.lanes[0].direGold10").value(5800))
                    .andExpect(jsonPath("$.data.laning.lanes[0].goldDiff10").value(-300))
                    .andExpect(jsonPath("$.data.laning.lanes[0].xpDiff10").value(-200))
                    .andExpect(jsonPath("$.data.laning.lanes[0].verdict").value("EVEN"))
                    .andExpect(jsonPath("$.data.laning.lanes[1].verdict").value("EVEN"))
                    .andExpect(jsonPath("$.data.laning.lanes[2].radiantSlots").value(contains(0)))
                    .andExpect(jsonPath("$.data.laning.lanes[2].goldDiff10").value(1000))
                    .andExpect(jsonPath("$.data.laning.lanes[2].verdict").value("RADIANT"))
                    .andExpect(jsonPath("$.data.laning.unlaned").value(contains(4, 132)))
                    // No account ids or payloads anywhere.
                    .andExpect(jsonPath("$.data.players[0].steamAccountId").doesNotExist())
                    .andExpect(jsonPath("$.data.players[0].dotaAccountId").doesNotExist())
                    .andExpect(jsonPath("$.data.players[0].rawPlayer").doesNotExist())
                    .andExpect(jsonPath("$.data.players[0].benchmarks").doesNotExist())
                    .andExpect(jsonPath("$.data.rawResponse").doesNotExist());
        });
    }

    /** Plan section 9 edge cases on the page itself: nine participants, no draft, an unlinked player, no curves. */
    @Test
    void gamesWithMissingPartsOpenWithWhatTheyHave() {
        rolledBack(f -> {
            // G3: nine player rows (B's fifth player missing) and no draft rows.
            perform(get("/api/public/games/" + f.g3))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                    .andExpect(jsonPath("$.data.players", hasSize(9)))
                    .andExpect(jsonPath("$.data.players[*].slot").value(contains(0, 1, 2, 3, 4, 128, 129, 130, 131)))
                    .andExpect(jsonPath("$.data.draft", hasSize(0)))
                    .andExpect(jsonPath("$.data.timeline").value(nullValue()));

            // G1: the player in slot 132 has no profile; the row keeps its hero and shows no player.
            perform(get("/api/public/games/" + f.g1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.players[9].slot").value(132))
                    .andExpect(jsonPath("$.data.players[9].player").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[9].hero.id").value(f.heroes.get(9).toString()));

            // A full game whose gold curve is empty keeps its timeline but has no win probability line.
            jdbcTemplate.update("update public.match_games set radiant_gold_adv = '{}' where dota_match_id = ?", f.g1);
            perform(get("/api/public/games/" + f.g1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("FULL"))
                    .andExpect(jsonPath("$.data.timeline.radiantGoldAdv", hasSize(0)))
                    .andExpect(jsonPath("$.data.timeline.radiantXpAdv").value(contains(0, 50, 80)))
                    .andExpect(jsonPath("$.data.timeline.winProbability").value(nullValue()));
        });
    }

    /** The own game page (docs/reference/own-game-api.md): a standalone game opens for its player and nobody else. */
    @Test
    void ownGamePageOpensAStandaloneGameForItsPlayerOnly() {
        rolledBack(f -> {
            String path = "/api/me/analytics/games/" + f.standaloneGame;
            perform(get(path).header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.dotaMatchId").value(f.standaloneGame))
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                    .andExpect(jsonPath("$.data.tournament").value(nullValue()))
                    .andExpect(jsonPath("$.data.series").value(nullValue()))
                    .andExpect(jsonPath("$.data.radiant.team").value(nullValue()))
                    .andExpect(jsonPath("$.data.winnerSide").value("RADIANT"))
                    .andExpect(jsonPath("$.data.players", hasSize(1)))
                    // No team: the outcome is the row's own is_winner, as in personal analytics.
                    .andExpect(jsonPath("$.data.players[0].won").value(true))
                    .andExpect(jsonPath("$.data.players[0].kills").value(30))
                    .andExpect(jsonPath("$.data.players[0].player.profileId").value(f.aPlayers.get(0).toString()))
                    .andExpect(jsonPath("$.data.players[0].player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.players[0].hero.id").value(f.heroes.get(0).toString()));

            // Another player gets the same answer as for a missing game; an organizer and a visitor get none.
            UUID stranger = UUID.randomUUID();
            upsertProfile(stranger, "player");
            perform(get(path).header("Authorization", bearer(stranger)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            perform(get("/api/me/analytics/games/1").header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isNotFound());
            UUID organizer = UUID.randomUUID();
            upsertProfile(organizer, "organizer");
            perform(get(path).header("Authorization", bearer(organizer))).andExpect(status().isForbidden());
            perform(get(path)).andExpect(status().isUnauthorized());
            perform(get("/api/me/analytics/games/12ab").header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isBadRequest());
            // The public page still does not show it.
            perform(get("/api/public/games/" + f.standaloneGame)).andExpect(status().isNotFound());
        });
    }

    /** A tournament game on the own game page: only the player is named, and only a public game links anywhere. */
    @Test
    void ownGamePageOfATournamentGameNamesOnlyThePlayer() {
        rolledBack(f -> {
            // A private tournament's game: no tournament, series or team page.
            perform(get("/api/me/analytics/games/" + f.privateGame).header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.tournament").value(nullValue()))
                    .andExpect(jsonPath("$.data.series").value(nullValue()))
                    .andExpect(jsonPath("$.data.radiant.team.name").value(f.teamAName))
                    .andExpect(jsonPath("$.data.radiant.team.slug").value(nullValue()))
                    .andExpect(jsonPath("$.data.dire.team.slug").value(nullValue()))
                    .andExpect(jsonPath("$.data.players", hasSize(10)))
                    .andExpect(jsonPath("$.data.players[0].player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.players[0].won").value(true))
                    .andExpect(jsonPath("$.data.players[1].player").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[5].player").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[5].won").value(false));

            // A public game keeps its tournament, series and team pages, so the page can send the player there.
            perform(get("/api/me/analytics/games/" + f.g1).header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.state").value("FULL"))
                    .andExpect(jsonPath("$.data.tournament.id").value(f.publicTournament.toString()))
                    .andExpect(jsonPath("$.data.series.id").value(f.series.toString()))
                    .andExpect(jsonPath("$.data.radiant.team.slug").value(notNullValue()))
                    .andExpect(jsonPath("$.data.timeline.winProbability.modelVersion")
                            .value(WinProbabilityModel.MODEL_VERSION))
                    .andExpect(jsonPath("$.data.players[0].player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.players[1].player").value(nullValue()));

            // A cancelled game has no page.
            perform(get("/api/me/analytics/games/" + f.cancelledGame).header("Authorization", bearer(f.carryAuthUser)))
                    .andExpect(status().isNotFound());
        });
    }

    private ResultActions perform(RequestBuilder request) throws Exception {
        return mockMvc.perform(request);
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

    // --- fixture ---------------------------------------------------------------------------------------------------

    private Fixture seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        List<UUID> heroes = new ArrayList<>();
        for (int index = 0; index <= 10; index++) {
            heroes.add(insertHero(suffix, index));
        }
        List<UUID> aPlayers = new ArrayList<>();
        List<UUID> bPlayers = new ArrayList<>();
        UUID carryAuthUser = UUID.randomUUID();
        for (int index = 0; index < 5; index++) {
            aPlayers.add(upsertProfile(index == 0 ? carryAuthUser : UUID.randomUUID(), "player"));
            bPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
        }
        String carryName = "Games Carry " + suffix;
        jdbcTemplate.update("update public.profiles set display_name = ? where id = ?", carryName, aPlayers.get(0));

        String teamAName = "Games A " + suffix;
        UUID teamA = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'GA') returning id",
                UUID.class, teamAName, "games-a-" + suffix);
        UUID teamB = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'GB') returning id",
                UUID.class, "Games B " + suffix, "games-b-" + suffix);
        Sides aRadiant = new Sides(teamA, aPlayers, heroes.subList(0, 5), teamB, bPlayers, heroes.subList(5, 10));
        Sides bRadiant = new Sides(teamB, bPlayers, heroes.subList(5, 10), teamA, aPlayers, heroes.subList(0, 5));

        UUID publicTournament = insertTournament("games-p-" + suffix, "finished", true);
        UUID series = insertMatch(publicTournament, teamA, teamB, teamA);

        Game g1 = insertGame(series, 1, "finished", teamA, aRadiant, 10, 60);
        insertRows(series, g1.id(), aRadiant, true, 10);
        insertDraft(g1.id(), aRadiant, heroes.get(10), "RADIANT");

        Game g2 = insertGame(series, 2, "finished", teamB, bRadiant, 5, 61);
        insertRows(series, g2.id(), bRadiant, true, 10);
        insertDraft(g2.id(), bRadiant, heroes.get(10), "RADIANT");

        Game g3 = insertGame(series, 3, "finished", teamA, aRadiant, 3, 60);
        insertRows(series, g3.id(), aRadiant, true, 9);

        Game g4 = insertGame(series, 4, "cancelled", teamA, aRadiant, 2, 60);
        insertRows(series, g4.id(), aRadiant, true, 10);
        Game g5 = insertGame(series, 5, "scheduled", null, aRadiant, 1, 60);
        insertRows(series, g5.id(), aRadiant, null, 10);

        List<String> hiddenGames = new ArrayList<>();
        for (UUID hidden : List.of(
                insertTournament("games-x-" + suffix, "finished", false),
                insertTournament("games-d-" + suffix, "draft", true))) {
            UUID hiddenSeries = insertMatch(hidden, teamA, teamB, teamA);
            Game hiddenGame = insertGame(hiddenSeries, 1, "finished", teamA, aRadiant, 4, 60);
            insertRows(hiddenSeries, hiddenGame.id(), aRadiant, true, 10);
            hiddenGames.add(hiddenGame.dotaMatchId());
            // A huge value in a hidden game must not reach the public hero average.
            jdbcTemplate.update(
                    "update public.match_players set gold_10 = 9999 where match_game_id = ? and player_slot = 0",
                    hiddenGame.id());
        }
        String standaloneGame = insertStandaloneGame(aPlayers.get(0), heroes.get(0));

        // G1 is parsed and has the V42 data; G3 gives hero 0 a second gold value for the hero average.
        jdbcTemplate.update("update public.match_players set profile_id = null where match_game_id = ? and player_slot = 132",
                g1.id());
        jdbcTemplate.update("update public.match_players set gold_10 = 3001 where match_game_id = ? and player_slot = 0",
                g3.id());
        Catalog catalog = insertCatalog(suffix);
        parseGame(g1.id(), catalog);

        return new Fixture(publicTournament, series, teamA, teamAName, teamB, aPlayers, heroes, carryName, carryAuthUser,
                g1.dotaMatchId(), g2.dotaMatchId(), g3.dotaMatchId(), g4.dotaMatchId(), g5.dotaMatchId(),
                hiddenGames.get(0), hiddenGames.get(1), standaloneGame, catalog.itemKey(), catalog.itemId(),
                catalog.unknownItemId(), catalog.unknownAbilityId());
    }

    /** Catalog rows with ids far above OpenDota's, plus an item id and an ability id that are not in the catalog. */
    private Catalog insertCatalog(String suffix) {
        int itemId = 900_000_000 + ThreadLocalRandom.current().nextInt(1_000_000);
        String itemKey = "test_blade_" + suffix;
        jdbcTemplate.update("insert into public.items (dota_item_id, key, name, cost) values (?, ?, 'Test Blade', 500)",
                itemId, itemKey);
        int abilityId = 900_000_000 + ThreadLocalRandom.current().nextInt(1_000_000);
        jdbcTemplate.update(
                "insert into public.abilities (dota_ability_id, key, name) values (?, ?, 'Test Strike')",
                abilityId, "test_strike_" + suffix);
        return new Catalog(itemId, itemKey, itemId + 1, abilityId, abilityId + 1);
    }

    /**
     * Marks G1 as parsed by normalizer 3 and fills what the game page reads: lanes and minute-10 values, vision,
     * items, two timeline rows, kills, a teamfight and two objectives.
     */
    private void parseGame(UUID gameId, Catalog catalog) {
        jdbcTemplate.update(
                """
                update public.match_games
                set opendota_parse_version = 21, analytics_normalizer_version = 3, first_blood_seconds = 95,
                  radiant_score = 20, dire_score = 10, radiant_gold_adv = '{0,100,-200}', radiant_xp_adv = '{0,50,80}'
                where id = ?
                """,
                gameId);
        // slot, lane, roaming, gold at 10, XP at 10
        Object[][] lanes = {
                {0, 1, false, 4000, 4500},
                {1, 2, false, 4500, 5000},
                {2, 3, false, 3500, 4000},
                {3, 3, false, 2000, 2500},
                {4, 1, true, 1500, 2000},
                {128, 1, false, 3000, 3500},
                {129, 2, false, 4400, 4800},
                {130, 3, false, 3700, 4100},
                {131, 3, false, 2100, 2600},
                {132, 4, false, 2500, 3000}};
        for (Object[] lane : lanes) {
            jdbcTemplate.update(
                    """
                    update public.match_players
                    set lane = ?, is_roaming = ?, gold_10 = ?, xp_10 = ?
                    where match_game_id = ? and player_slot = ?
                    """,
                    lane[1], lane[2], lane[3], lane[4], gameId, lane[0]);
        }
        jdbcTemplate.update(
                """
                update public.match_players
                set position = 1, position_confidence = 'high', last_hits_10 = 70, lane_efficiency_pct = 88,
                  observers_placed = 3, stun_seconds = 12.5,
                  items = jsonb_build_object('item_0', ?, 'item_1', 0, 'item_2', ?, 'backpack_0', 0,
                    'item_neutral', ?)
                where match_game_id = ? and player_slot = 0
                """,
                catalog.itemId(), catalog.unknownItemId(), catalog.itemId(), gameId);

        jdbcTemplate.update(
                """
                insert into public.match_player_timelines
                  (match_player_id, match_game_id, player_slot, gold_t, purchase_times, purchase_item_keys,
                   ability_upgrade_ids)
                select mp.id, mp.match_game_id, mp.player_slot, '{0,100,200,300,400,1500,1800}', '{-90,300}',
                  array[?, 'zz_not_an_item'], array[?, ?]
                from public.match_players mp
                where mp.match_game_id = ? and mp.player_slot = 0
                """,
                catalog.itemKey(), catalog.abilityId(), catalog.unknownAbilityId(), gameId);
        jdbcTemplate.update(
                """
                insert into public.match_player_timelines (match_player_id, match_game_id, player_slot, gold_t)
                select mp.id, mp.match_game_id, mp.player_slot, '{0,100,200}'
                from public.match_players mp
                where mp.match_game_id = ? and mp.player_slot = 1
                """,
                gameId);

        int[][] kills = {{100, 0, 128}, {599, 0, 129}, {600, 128, 0}, {300, 129, -1}};
        for (int seq = 0; seq < kills.length; seq++) {
            jdbcTemplate.update(
                    """
                    insert into public.match_game_kills (match_game_id, seq, time_seconds, killer_slot, victim_slot)
                    values (?, ?, ?, ?, ?)
                    """,
                    gameId, seq, kills[seq][0], kills[seq][1], kills[seq][2] < 0 ? null : kills[seq][2]);
        }
        jdbcTemplate.update(
                """
                insert into public.match_game_teamfights
                  (match_game_id, seq, start_seconds, end_seconds, last_death_seconds, deaths,
                   radiant_gold_delta, dire_gold_delta, radiant_xp_delta, dire_xp_delta)
                values (?, 0, 700, 760, 750, 3, 1200, -400, 900, null)
                """,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_game_objectives
                  (match_game_id, seq, time_seconds, objective, team_side, player_slot, detail)
                values (?, 0, 772, 'tower', 'RADIANT', 2, 'npc_dota_badguys_tower1_mid'),
                       (?, 1, 1500, 'roshan', 'DIRE', null, null)
                """,
                gameId, gameId);
    }

    private UUID insertHero(String suffix, int index) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.heroes (dota_hero_id, name, localized_name, slug, roles)
                values (?, ?, ?, ?, '{}')
                returning id
                """,
                UUID.class,
                ThreadLocalRandom.current().nextInt(100_000, 1_000_000_000),
                "npc_dota_hero_games_" + suffix + "_" + index,
                "Games Hero %s %02d".formatted(suffix, index),
                "games-hero-%s-%02d".formatted(suffix, index));
    }

    private UUID insertTournament(String slug, String status, boolean isPublic) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '2 days', ?, 8)
                returning id
                """,
                UUID.class,
                slug,
                "Games " + slug,
                status,
                isPublic);
    }

    private UUID insertMatch(UUID tournamentId, UUID teamA, UUID teamB, UUID winner) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id)
                values (?, 'Final', 1, 'finished', 5, ?, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamA,
                teamB,
                winner);
    }

    private Game insertGame(UUID matchId, int number, String status, UUID winner, Sides sides, int hoursAgo,
            int patchId) {
        String dotaMatchId = randomDotaMatchId();
        UUID id = jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at, patch_id)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, 2000, now() - make_interval(hours => ?), ?)
                returning id
                """,
                UUID.class,
                matchId,
                number,
                status,
                dotaMatchId,
                sides.radiantTeam(),
                sides.direTeam(),
                winner,
                hoursAgo,
                patchId);
        return new Game(id, dotaMatchId);
    }

    /** The import and the rows: Radiant's five, then Dire's, cut to {@code rows}. */
    private void insertRows(UUID matchId, UUID gameId, Sides sides, Boolean radiantWon, int rows) {
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class,
                matchId,
                gameId);
        for (int index = 0; index < rows; index++) {
            boolean radiant = index < 5;
            int slotIndex = radiant ? index : index - 5;
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                       is_winner, kills, deaths, assists, gold_per_min, xp_per_min)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 7, 500, 450)
                    """,
                    importId,
                    matchId,
                    gameId,
                    radiant ? sides.radiantTeam() : sides.direTeam(),
                    (radiant ? sides.radiantPlayers() : sides.direPlayers()).get(slotIndex),
                    (radiant ? sides.radiantHeroes() : sides.direHeroes()).get(slotIndex),
                    radiant ? slotIndex : 128 + slotIndex,
                    radiant,
                    radiantWon == null ? null : radiantWon == radiant);
        }
    }

    /** {@code banSide} bans {@code bannedHero}, then both sides pick their five heroes. */
    private void insertDraft(UUID gameId, Sides sides, UUID bannedHero, String banSide) {
        int order = 0;
        insertDraftRow(gameId, order++, false, banSide, bannedHero);
        for (int index = 0; index < 5; index++) {
            insertDraftRow(gameId, order++, true, "RADIANT", sides.radiantHeroes().get(index));
            insertDraftRow(gameId, order++, true, "DIRE", sides.direHeroes().get(index));
        }
    }

    private void insertDraftRow(UUID gameId, int order, boolean isPick, String side, UUID heroId) {
        jdbcTemplate.update(
                """
                insert into public.match_game_draft (match_game_id, draft_order, is_pick, team_side, dota_hero_id, hero_id)
                select ?, ?, ?, ?, h.dota_hero_id, h.id from public.heroes h where h.id = ?
                """,
                gameId,
                order,
                isPick,
                side,
                heroId);
    }

    /** A decided standalone game ("Import my recent matches"): no match, no team. Returns its Dota match id. */
    private String insertStandaloneGame(UUID profileId, UUID heroId) {
        String dotaMatchId = randomDotaMatchId();
        UUID gameId = jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (game_number, status, dota_match_id, duration_seconds, started_at, winner_side)
                values (1, 'finished', ?, 2000, now() - interval '1 hour', 'RADIANT')
                returning id
                """,
                UUID.class,
                dotaMatchId);
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_game_id, dota_match_id, status)
                select mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class,
                gameId);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_game_id, profile_id, hero_id, player_slot, is_radiant, is_winner,
                   kills, deaths, assists)
                values (?, ?, ?, ?, 0, true, true, 30, 0, 30)
                """,
                importId,
                gameId,
                profileId,
                heroId);
        return dotaMatchId;
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run(Fixture fixture) throws Exception;
    }

    private record Game(UUID id, String dotaMatchId) {
    }

    private record Catalog(int itemId, String itemKey, int unknownItemId, int abilityId, int unknownAbilityId) {
    }

    private record Sides(
            UUID radiantTeam,
            List<UUID> radiantPlayers,
            List<UUID> radiantHeroes,
            UUID direTeam,
            List<UUID> direPlayers,
            List<UUID> direHeroes
    ) {
    }

    private record Fixture(
            UUID publicTournament,
            UUID series,
            UUID teamA,
            String teamAName,
            UUID teamB,
            List<UUID> aPlayers,
            List<UUID> heroes,
            String carryName,
            UUID carryAuthUser,
            String g1,
            String g2,
            String g3,
            String cancelledGame,
            String undecidedGame,
            String privateGame,
            String draftTournamentGame,
            String standaloneGame,
            String itemKey,
            int itemId,
            int unknownItemId,
            int unknownAbilityId
    ) {
    }
}
