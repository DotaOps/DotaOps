package si.um.feri.dotaops.backend.integration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

/**
 * Tournament Analytics V1 {@code GET /api/public/tournaments/{id}/analytics} ({@code docs/reference/public-analytics-api.md}
 * section 22, 32. Implementiraj Tournament Analytics V1) on a real database, without a login. Each test seeds one
 * public, live tournament in a rolled-back transaction that the requests join:
 *
 * <ul>
 *   <li>Groups, group "Group A": S1 A–B best of 3, 2–0 (g1 A on Radiant wins, 1800 s, parsed with a draft that bans
 *   two of C's heroes; g2 A on Dire wins, 2400 s), S2 B–C best of 1, C wins (g3 C on Radiant, 2100 s).</li>
 *   <li>Playoffs: S3 A–C best of 3, live at 1–1 (g4 won by A, import queued; g5 won by C, no import), S4 B–C
 *   scheduled with a future game row, S5 A–B cancelled with an imported game.</li>
 *   <li>Outside: a standalone game of A's carry and an imported A–B game of another public tournament.</li>
 * </ul>
 * Every player row has 5 kills.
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
class PublicTournamentAnalyticsIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String GROUPS = "Groups";
    private static final String PLAYOFFS = "Playoffs";
    private static final OffsetDateTime NOW = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);

    @Autowired
    private MockMvc mockMvc;

    @Test
    void wholeTournamentCountsOnlyItsOwnSeriesAndGames() {
        rolledBack(() -> {
            Fixture f = seed();

            mockMvc.perform(analytics(f.tournament))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.tournament.id").value(f.tournament.toString()))
                    .andExpect(jsonPath("$.data.filters.stage").value(nullValue()))
                    .andExpect(jsonPath("$.data.options.stages", contains(GROUPS, PLAYOFFS)))
                    .andExpect(jsonPath("$.data.options.groups", hasSize(1)))
                    .andExpect(jsonPath("$.data.options.groups[0].name").value("Group A"))
                    .andExpect(jsonPath("$.data.options.teams", hasSize(3)))
                    .andExpect(jsonPath("$.data.options.heroes", hasSize(15)))
                    // Series: S1 and S2 finished, S3 live, S4 scheduled, S5 cancelled.
                    .andExpect(jsonPath("$.data.series.total").value(5))
                    .andExpect(jsonPath("$.data.series.finished").value(2))
                    .andExpect(jsonPath("$.data.series.live").value(1))
                    .andExpect(jsonPath("$.data.series.scheduled").value(1))
                    .andExpect(jsonPath("$.data.series.cancelled").value(1))
                    // Played g1–g5; imported g1–g3; g4 pending, g5 not imported; the future game is not played.
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(5))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(3))
                    .andExpect(jsonPath("$.data.coverage.gamesParsed").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesWithDraft").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesPending").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesFailed").value(0))
                    .andExpect(jsonPath("$.data.coverage.gamesNotImported").value(1))
                    .andExpect(jsonPath("$.data.coverage.importedPercent").value(60.0))
                    .andExpect(jsonPath("$.data.coverage.partial").value(true))
                    // The sample: g1–g3, 50 kills each; neither the cancelled, standalone nor foreign game counts.
                    .andExpect(jsonPath("$.data.overview.games").value(3))
                    .andExpect(jsonPath("$.data.overview.avgDurationSeconds").value(2100))
                    .andExpect(jsonPath("$.data.overview.shortest.durationSeconds").value(1800))
                    .andExpect(jsonPath("$.data.overview.shortest.matchId").value(f.s1.toString()))
                    .andExpect(jsonPath("$.data.overview.longest.durationSeconds").value(2400))
                    .andExpect(jsonPath("$.data.overview.longest.winnerSide").value("DIRE"))
                    .andExpect(jsonPath("$.data.overview.totalKills").value(150))
                    .andExpect(jsonPath("$.data.overview.avgKillsPerGame").value(50.0))
                    .andExpect(jsonPath("$.data.sides.games").value(3))
                    .andExpect(jsonPath("$.data.sides.radiantWins").value(2))
                    .andExpect(jsonPath("$.data.sides.direWins").value(1))
                    .andExpect(jsonPath("$.data.sides.radiantWinRate").value(66.67))
                    // Teams from the records: A 1–0 in series and 3–1 in games, C 1–0 and 2–1, B 0–2 and 0–3.
                    .andExpect(jsonPath("$.data.teams[*].team.id").value(contains(
                            f.a.toString(), f.c.toString(), f.b.toString())))
                    .andExpect(jsonPath("$.data.teams[0].series").value(2))
                    .andExpect(jsonPath("$.data.teams[0].seriesWins").value(1))
                    .andExpect(jsonPath("$.data.teams[0].seriesLosses").value(0))
                    .andExpect(jsonPath("$.data.teams[0].games").value(4))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(3))
                    .andExpect(jsonPath("$.data.teams[0].winRate").value(75.0))
                    .andExpect(jsonPath("$.data.teams[0].importedGames").value(2))
                    .andExpect(jsonPath("$.data.teams[0].avgDurationSeconds").value(2100))
                    .andExpect(jsonPath("$.data.teams[1].series").value(3))
                    .andExpect(jsonPath("$.data.teams[1].wins").value(2))
                    .andExpect(jsonPath("$.data.teams[1].losses").value(1))
                    .andExpect(jsonPath("$.data.teams[2].seriesLosses").value(2))
                    .andExpect(jsonPath("$.data.teams[2].winRate").value(0.0))
                    .andExpect(jsonPath("$.data.teams[2].importedGames").value(3))
                    // Heroes: B's five in three games first; C's first hero picked once and banned once.
                    .andExpect(jsonPath("$.data.heroes", hasSize(15)))
                    .andExpect(jsonPath("$.data.heroes[0].picks").value(3))
                    .andExpect(jsonPath("$.data.heroes[0].pickRate").value(100.0))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.cHeroes.get(0) + "')].picks").value(contains(1)))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.cHeroes.get(0) + "')].bans").value(contains(1)))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.cHeroes.get(0) + "')].banRate").value(contains(100.0)))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.cHeroes.get(0) + "')].contestRate").value(contains(100.0)))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.aHeroes.get(0) + "')].wins").value(contains(2)))
                    .andExpect(jsonPath("$.data.heroes[?(@.hero.id == '" + f.aHeroes.get(0) + "')].banRate").value(contains(0.0)))
                    // Stages: the group, then the playoffs without the cancelled series.
                    .andExpect(jsonPath("$.data.stages", hasSize(2)))
                    .andExpect(jsonPath("$.data.stages[0].stage").value(GROUPS))
                    .andExpect(jsonPath("$.data.stages[0].groupName").value("Group A"))
                    .andExpect(jsonPath("$.data.stages[0].series").value(2))
                    .andExpect(jsonPath("$.data.stages[0].gamesImported").value(3))
                    .andExpect(jsonPath("$.data.stages[0].radiantWins").value(2))
                    .andExpect(jsonPath("$.data.stages[0].avgDurationSeconds").value(2100))
                    .andExpect(jsonPath("$.data.stages[1].stage").value(PLAYOFFS))
                    .andExpect(jsonPath("$.data.stages[1].groupId").value(nullValue()))
                    .andExpect(jsonPath("$.data.stages[1].series").value(2))
                    .andExpect(jsonPath("$.data.stages[1].gamesPlayed").value(2))
                    .andExpect(jsonPath("$.data.stages[1].gamesImported").value(0))
                    .andExpect(jsonPath("$.data.stages[1].avgDurationSeconds").value(nullValue()));
        });
    }

    @Test
    void filtersNarrowTheSeriesAndGames() {
        rolledBack(() -> {
            Fixture f = seed();

            // The playoffs have no imported game: the numbers are unavailable, not zero.
            mockMvc.perform(analytics(f.tournament).param("stage", PLAYOFFS))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.filters.stage").value(PLAYOFFS))
                    .andExpect(jsonPath("$.data.options.stages", hasSize(2)))
                    .andExpect(jsonPath("$.data.series.total").value(3))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(2))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(0))
                    .andExpect(jsonPath("$.data.coverage.importedPercent").value(0.0))
                    .andExpect(jsonPath("$.data.overview.games").value(0))
                    .andExpect(jsonPath("$.data.overview.avgDurationSeconds").value(nullValue()))
                    .andExpect(jsonPath("$.data.overview.totalKills").value(nullValue()))
                    .andExpect(jsonPath("$.data.sides.radiantWinRate").value(nullValue()))
                    .andExpect(jsonPath("$.data.heroes", hasSize(0)));

            mockMvc.perform(analytics(f.tournament).param("groupId", f.group.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.total").value(2))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(3))
                    .andExpect(jsonPath("$.data.coverage.partial").value(false))
                    .andExpect(jsonPath("$.data.stages", hasSize(1)));

            // Team B: S1, S2, S4 and the cancelled S5; its played games are g1–g3.
            mockMvc.perform(analytics(f.tournament).param("teamId", f.b.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.total").value(4))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(3))
                    .andExpect(jsonPath("$.data.teams", hasSize(3)));

            // C's first hero was picked only in g3.
            mockMvc.perform(analytics(f.tournament).param("heroId", f.cHeroes.get(0).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.total").value(5))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(1))
                    .andExpect(jsonPath("$.data.overview.games").value(1))
                    .andExpect(jsonPath("$.data.overview.avgDurationSeconds").value(2100));

            // The last two days: S3 and S4 (the cancelled S5 has no time); the played games g4 and g5.
            mockMvc.perform(analytics(f.tournament).param("from", NOW.minusDays(2).toString())
                            .param("to", NOW.plusDays(3).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.total").value(2))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(2));

            mockMvc.perform(analytics(f.tournament).param("from", NOW.toString()).param("to", NOW.minusDays(1).toString()))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(analytics(f.tournament).param("stage", "x".repeat(81)))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(analytics(f.tournament).param("teamId", "not-a-uuid"))
                    .andExpect(status().isBadRequest());
        });
    }

    @Test
    void tournamentThatIsNotPublicIsNotFound() {
        rolledBack(() -> {
            UUID privateTournament = insertTournament("live", false);
            UUID draftTournament = insertTournament("draft", true);

            mockMvc.perform(analytics(privateTournament)).andExpect(status().isNotFound());
            mockMvc.perform(analytics(draftTournament)).andExpect(status().isNotFound());
            mockMvc.perform(analytics(UUID.randomUUID())).andExpect(status().isNotFound());
            mockMvc.perform(get("/api/public/tournaments/not-a-uuid/analytics")).andExpect(status().isBadRequest());
        });
    }

    @Test
    void tournamentWithoutSeriesIsEmpty() {
        rolledBack(() -> {
            UUID tournament = insertTournament("live", true);

            mockMvc.perform(analytics(tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.total").value(0))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(0))
                    .andExpect(jsonPath("$.data.coverage.importedPercent").value(nullValue()))
                    .andExpect(jsonPath("$.data.coverage.partial").value(false))
                    .andExpect(jsonPath("$.data.overview.shortest").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams", hasSize(0)))
                    .andExpect(jsonPath("$.data.stages", hasSize(0)))
                    .andExpect(jsonPath("$.data.options.stages", hasSize(0)));
        });
    }

    // --- fixture ---------------------------------------------------------------------------------------------------

    private record Fixture(
            UUID tournament,
            UUID group,
            UUID a,
            UUID b,
            UUID c,
            UUID s1,
            List<UUID> aHeroes,
            List<UUID> cHeroes
    ) {
    }

    private record Side(UUID team, List<UUID> players, List<UUID> heroes) {
    }

    private Fixture seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        Side a = side("TA Alpha", "ta-alpha-" + suffix, suffix, 0);
        Side b = side("TA Bravo", "ta-bravo-" + suffix, suffix, 5);
        Side c = side("TA Charlie", "ta-charlie-" + suffix, suffix, 10);

        UUID tournament = insertTournament("live", true);
        UUID group = jdbcTemplate.queryForObject(
                "insert into public.tournament_groups (tournament_id, name, sort_order) values (?, 'Group A', 1) returning id",
                UUID.class, tournament);

        UUID s1 = insertSeries(tournament, GROUPS, group, a, b, 3, 2, 0, a.team(), "finished", NOW.minusDays(5));
        UUID g1 = insertGame(s1, 1, a, b, a.team(), 1800, NOW.minusDays(5), true);
        insertRows(s1, g1, a, b);
        jdbcTemplate.update("update public.match_games set opendota_parse_version = 21 where id = ?", g1);
        ban(g1, 0, c.heroes().get(0));
        ban(g1, 1, c.heroes().get(1));
        UUID g2 = insertGame(s1, 2, b, a, a.team(), 2400, NOW.minusDays(5), true);
        insertRows(s1, g2, b, a);

        UUID s2 = insertSeries(tournament, GROUPS, group, b, c, 1, 0, 1, c.team(), "finished", NOW.minusDays(4));
        UUID g3 = insertGame(s2, 1, c, b, c.team(), 2100, NOW.minusDays(4), true);
        insertRows(s2, g3, c, b);

        UUID s3 = insertSeries(tournament, PLAYOFFS, null, a, c, 3, 1, 1, null, "live", NOW.minusDays(1));
        UUID g4 = insertGame(s3, 1, a, c, a.team(), null, NOW.minusDays(1), true);
        insertImport(s3, g4, "queued");
        insertGame(s3, 2, c, a, c.team(), null, NOW.minusDays(1), false);

        UUID s4 = insertSeries(tournament, PLAYOFFS, null, b, c, 3, 0, 0, null, "scheduled", null);
        jdbcTemplate.update("update public.matches set scheduled_at = ? where id = ?", NOW.plusDays(2), s4);
        insertGame(s4, 1, b, c, null, null, null, false);

        UUID s5 = insertSeries(tournament, PLAYOFFS, null, a, b, 1, 0, 0, null, "cancelled", null);
        UUID cancelled = insertGame(s5, 1, a, b, a.team(), 1000, NOW.minusDays(2), true);
        insertRows(s5, cancelled, a, b);

        // Outside the tournament: a standalone game and a game of another public tournament.
        insertStandaloneGame(a.players().get(0), a.heroes().get(0));
        UUID other = insertTournament("live", true);
        UUID otherSeries = insertSeries(other, GROUPS, null, a, b, 1, 1, 0, a.team(), "finished", NOW.minusDays(3));
        UUID otherGame = insertGame(otherSeries, 1, a, b, a.team(), 600, NOW.minusDays(3), true);
        insertRows(otherSeries, otherGame, a, b);

        return new Fixture(tournament, group, a.team(), b.team(), c.team(), s1, a.heroes(), c.heroes());
    }

    private Side side(String name, String slug, String suffix, int heroOffset) {
        UUID team = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'TA') returning id",
                UUID.class, name + " " + suffix, slug);
        List<UUID> players = new ArrayList<>();
        List<UUID> heroes = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            players.add(upsertProfile(UUID.randomUUID(), "player"));
            heroes.add(insertHero(suffix, heroOffset + index));
        }
        return new Side(team, players, heroes);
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
                "npc_dota_hero_ta_" + suffix + "_" + index,
                "TA Hero %s %02d".formatted(suffix, index),
                "ta-hero-%s-%02d".formatted(suffix, index));
    }

    private UUID insertTournament(String status, boolean isPublic) {
        String slug = "ta-" + UUID.randomUUID();
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '6 days', ?, 8)
                returning id
                """,
                UUID.class, slug, "TA " + slug, status, isPublic);
    }

    private UUID insertSeries(UUID tournament, String stage, UUID group, Side teamA, Side teamB, int bestOf, int scoreA,
            int scoreB, UUID winner, String status, OffsetDateTime startedAt) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, stage_name, group_id, round_name, round_number, status, best_of, team_a_id, team_b_id,
                   score_a, score_b, winner_team_id, started_at)
                values (?, ?, ?, 'Round', 1, ?::public.dotaops_match_status, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class, tournament, stage, group, status, bestOf, teamA.team(), teamB.team(), scoreA, scoreB, winner,
                startedAt);
    }

    /** A game with {@code radiant} on Radiant; {@code withDotaId} gives it a Dota match id. */
    private UUID insertGame(UUID series, int number, Side radiant, Side dire, UUID winner, Integer duration,
            OffsetDateTime startedAt, boolean withDotaId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class, series, number, winner == null ? "scheduled" : "finished",
                withDotaId ? randomDotaMatchId() : null, radiant.team(), dire.team(), winner, duration, startedAt);
    }

    private UUID insertImport(UUID series, UUID game, String status) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, ?::public.dotaops_import_status from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class, series, status, game);
    }

    /** Radiant's five rows, then Dire's; every row has 5 kills. */
    private void insertRows(UUID series, UUID game, Side radiant, Side dire) {
        UUID importId = insertImport(series, game, "ready");
        for (int index = 0; index < 10; index++) {
            boolean isRadiant = index < 5;
            Side side = isRadiant ? radiant : dire;
            int slotIndex = isRadiant ? index : index - 5;
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                       kills, deaths, assists)
                    values (?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 7)
                    """,
                    importId, series, game, side.team(), side.players().get(slotIndex), side.heroes().get(slotIndex),
                    isRadiant ? slotIndex : 128 + slotIndex, isRadiant);
        }
    }

    private void ban(UUID game, int order, UUID hero) {
        jdbcTemplate.update(
                """
                insert into public.match_game_draft (match_game_id, draft_order, is_pick, team_side, dota_hero_id, hero_id)
                select ?, ?, false, 'DIRE', h.dota_hero_id, h.id from public.heroes h where h.id = ?
                """,
                game, order, hero);
    }

    private void insertStandaloneGame(UUID profileId, UUID heroId) {
        UUID game = jdbcTemplate.queryForObject(
                """
                insert into public.match_games (game_number, status, dota_match_id, duration_seconds, started_at)
                values (1, 'finished', ?, 900, now() - interval '1 hour')
                returning id
                """,
                UUID.class, randomDotaMatchId());
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_game_id, dota_match_id, status)
                select mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class, game);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_game_id, profile_id, hero_id, player_slot, is_radiant, is_winner, kills)
                values (?, ?, ?, ?, 0, true, true, 30)
                """,
                importId, game, profileId, heroId);
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static MockHttpServletRequestBuilder analytics(UUID tournamentId) {
        return get("/api/public/tournaments/{id}/analytics", tournamentId);
    }

    private void rolledBack(ThrowingBody body) {
        inRolledBackTransaction(() -> {
            try {
                body.run();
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
        void run() throws Exception;
    }
}
