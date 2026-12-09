package si.um.feri.dotaops.backend.integration;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.ResultActions;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

/**
 * The series panel {@code GET /api/public/matches/{matchId}/analytics} ({@code docs/reference/public-analytics-api.md} section
 * 21, 34. Implementiraj Match Analytics V1) on a real database, without a login. Each test seeds its own series in a
 * public, finished tournament between team A and team B, inside a rolled-back transaction that the request joins.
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
class PublicSeriesAnalyticsIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String RADIANT = "RADIANT";
    private static final String DIRE = "DIRE";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void bestOfThreeShowsEveryGameTheResultAndTotals() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID tournament = insertTournament("finished", true);
            UUID series = insertSeries(tournament, teams, 3, 2, 1, teams.a(), "finished");

            UUID g1 = insertGame(series, 1, "finished", teams.a(), teams.aOnRadiant());
            insertRows(series, g1, teams.aOnRadiant(), 10);
            parse(g1);
            UUID g2 = insertGame(series, 2, "finished", teams.b(), teams.bOnRadiant());
            insertRows(series, g2, teams.bOnRadiant(), 10);
            UUID g3 = insertGame(series, 3, "finished", teams.a(), teams.aOnRadiant());
            insertRows(series, g3, teams.aOnRadiant(), 10);

            analytics(series)
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.series.id").value(series.toString()))
                    .andExpect(jsonPath("$.data.series.bestOf").value(3))
                    .andExpect(jsonPath("$.data.series.scoreA").value(2))
                    .andExpect(jsonPath("$.data.series.scoreB").value(1))
                    .andExpect(jsonPath("$.data.series.winnerTeamId").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.series.teamA.id").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.tournament.id").value(tournament.toString()))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(3))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(3))
                    .andExpect(jsonPath("$.data.coverage.gamesParsed").value(1))
                    .andExpect(jsonPath("$.data.games", hasSize(3)))
                    .andExpect(jsonPath("$.data.games[*].gameNumber").value(org.hamcrest.Matchers.contains(1, 2, 3)))
                    .andExpect(jsonPath("$.data.games[0].state").value("IMPORTED"))
                    .andExpect(jsonPath("$.data.games[0].parsed").value(true))
                    .andExpect(jsonPath("$.data.games[0].complete").value(true))
                    .andExpect(jsonPath("$.data.games[0].winnerSide").value(RADIANT))
                    .andExpect(jsonPath("$.data.games[0].radiantTeam.id").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.games[0].radiantHeroes", hasSize(5)))
                    .andExpect(jsonPath("$.data.games[0].radiantHeroes[0].id").value(teams.aHeroes().get(0).toString()))
                    .andExpect(jsonPath("$.data.games[1].winnerTeamId").value(teams.b().toString()))
                    .andExpect(jsonPath("$.data.games[1].radiantTeam.id").value(teams.b().toString()))
                    .andExpect(jsonPath("$.data.games[1].dotaMatchId").isString())
                    // Teams: A won games 1 and 3. Every row has 5/3/7 and 500 GPM.
                    .andExpect(jsonPath("$.data.teams", hasSize(2)))
                    .andExpect(jsonPath("$.data.teams[0].team.id").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.teams[0].games").value(3))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(2))
                    .andExpect(jsonPath("$.data.teams[1].wins").value(1))
                    .andExpect(jsonPath("$.data.teams[0].kills").value(75))
                    .andExpect(jsonPath("$.data.teams[0].deaths").value(45))
                    .andExpect(jsonPath("$.data.teams[0].avgGpm").value(500.0))
                    .andExpect(jsonPath("$.data.teams[0].parsedGames").value(1))
                    // Advanced values come from the parsed game only: A's carry placed 3 observers there.
                    .andExpect(jsonPath("$.data.teams[0].observersPlaced").value(3))
                    .andExpect(jsonPath("$.data.teams[0].towerKills").value(1))
                    .andExpect(jsonPath("$.data.teams[0].heroes", hasSize(5)))
                    .andExpect(jsonPath("$.data.teams[0].heroes[0].games").value(3))
                    .andExpect(jsonPath("$.data.teams[0].heroes[0].wins").value(2))
                    // Players: ten, A's first; each played all three games.
                    .andExpect(jsonPath("$.data.players", hasSize(10)))
                    .andExpect(jsonPath("$.data.players[0].player.profileId").value(teams.aPlayers().get(0).toString()))
                    .andExpect(jsonPath("$.data.players[0].teamId").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.players[0].games").value(3))
                    .andExpect(jsonPath("$.data.players[0].wins").value(2))
                    .andExpect(jsonPath("$.data.players[0].kills").value(15))
                    .andExpect(jsonPath("$.data.players[0].kda").value(4.0))
                    .andExpect(jsonPath("$.data.players[0].parsedGames").value(1))
                    .andExpect(jsonPath("$.data.players[0].observersPlaced").value(3))
                    .andExpect(jsonPath("$.data.players[0].stunSeconds").value(12.5))
                    .andExpect(jsonPath("$.data.players[1].observersPlaced").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[5].teamId").value(teams.b().toString()))
                    .andExpect(content().string(not(containsString("steam"))));
        });
    }

    @Test
    void partialBestOfFiveCountsOnlyImportedGamesAndShowsTheRest() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID tournament = insertTournament("finished", true);
            UUID series = insertSeries(tournament, teams, 5, 3, 1, teams.a(), "finished");

            UUID g1 = insertGame(series, 1, "finished", teams.a(), teams.aOnRadiant());
            insertRows(series, g1, teams.aOnRadiant(), 10);
            UUID g2 = insertGame(series, 2, "finished", teams.b(), teams.bOnRadiant());
            insertRows(series, g2, teams.bOnRadiant(), 9);
            UUID g3 = insertGame(series, 3, "finished", teams.a(), teams.aOnRadiant());
            insertImport(series, g3, "queued");
            UUID g4 = insertGame(series, 4, "finished", teams.a(), teams.bOnRadiant());
            insertImport(series, g4, "error");
            UUID cancelled = insertGame(series, 5, "cancelled", teams.a(), teams.aOnRadiant());
            insertRows(series, cancelled, teams.aOnRadiant(), 10);
            // A standalone game of A's carry must not reach the series.
            insertStandaloneGame(teams.aPlayers().get(0), teams.aHeroes().get(0));

            analytics(series)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.coverage.bestOf").value(5))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(4))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(2))
                    .andExpect(jsonPath("$.data.coverage.gamesParsed").value(0))
                    .andExpect(jsonPath("$.data.coverage.gamesPending").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesFailed").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesNotImported").value(0))
                    .andExpect(jsonPath("$.data.games", hasSize(4)))
                    .andExpect(jsonPath("$.data.games[1].complete").value(false))
                    .andExpect(jsonPath("$.data.games[2].state").value("PENDING"))
                    .andExpect(jsonPath("$.data.games[2].dotaMatchId").value(nullValue()))
                    .andExpect(jsonPath("$.data.games[2].radiantHeroes", hasSize(0)))
                    .andExpect(jsonPath("$.data.games[2].winnerTeamId").value(teams.a().toString()))
                    .andExpect(jsonPath("$.data.games[3].state").value("FAILED"))
                    .andExpect(jsonPath("$.data.teams[0].games").value(2))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(1))
                    // A's fifth player is missing from game 2.
                    .andExpect(jsonPath("$.data.teams[0].kills").value(45))
                    .andExpect(jsonPath("$.data.teams[1].kills").value(50))
                    // No parsed game: advanced values are unavailable, not zero.
                    .andExpect(jsonPath("$.data.teams[0].parsedGames").value(0))
                    .andExpect(jsonPath("$.data.teams[0].observersPlaced").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams[0].stunSeconds").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[0].games").value(2))
                    .andExpect(jsonPath("$.data.players[0].kills").value(10))
                    .andExpect(jsonPath("$.data.players[0].avgTeamfightParticipation").value(nullValue()));
        });
    }

    @Test
    void singleGameSeries() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID tournament = insertTournament("live", true);
            UUID series = insertSeries(tournament, teams, 1, 0, 1, teams.b(), "finished");
            UUID game = insertGame(series, 1, "finished", teams.b(), teams.aOnRadiant());
            insertRows(series, game, teams.aOnRadiant(), 10);

            analytics(series)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(1))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(1))
                    .andExpect(jsonPath("$.data.games", hasSize(1)))
                    .andExpect(jsonPath("$.data.games[0].winnerSide").value(DIRE))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(0))
                    .andExpect(jsonPath("$.data.teams[1].wins").value(1))
                    .andExpect(jsonPath("$.data.players[0].wins").value(0))
                    .andExpect(jsonPath("$.data.players[5].wins").value(1));
        });
    }

    @Test
    void seriesWithoutGamesIsEmptyNotZero() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID tournament = insertTournament("live", true);
            UUID series = insertSeries(tournament, teams, 3, 0, 0, null, "scheduled");

            analytics(series)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.status").value("scheduled"))
                    .andExpect(jsonPath("$.data.coverage.gamesPlayed").value(0))
                    .andExpect(jsonPath("$.data.coverage.gamesImported").value(0))
                    .andExpect(jsonPath("$.data.games", hasSize(0)))
                    .andExpect(jsonPath("$.data.players", hasSize(0)))
                    .andExpect(jsonPath("$.data.teams", hasSize(2)))
                    .andExpect(jsonPath("$.data.teams[0].games").value(0))
                    .andExpect(jsonPath("$.data.teams[0].kills").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams[0].avgGpm").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams[0].heroes", hasSize(0)));
        });
    }

    @Test
    void unlinkedPlayerKeepsHisGamesTogetherWithoutHisAccountId() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID tournament = insertTournament("finished", true);
            UUID series = insertSeries(tournament, teams, 3, 2, 0, teams.a(), "finished");
            UUID g1 = insertGame(series, 1, "finished", teams.a(), teams.aOnRadiant());
            insertRows(series, g1, teams.aOnRadiant(), 10);
            UUID g2 = insertGame(series, 2, "finished", teams.a(), teams.bOnRadiant());
            insertRows(series, g2, teams.bOnRadiant(), 10);
            String account = Long.toString(ThreadLocalRandom.current().nextLong(100_000_000L, 999_999_999L));
            jdbcTemplate.update(
                    """
                    update public.match_players set profile_id = null, steam_account_id = ?
                    where match_game_id in (?, ?) and profile_id = ?
                    """,
                    account, g1, g2, teams.bPlayers().get(4));

            analytics(series)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.players", hasSize(10)))
                    .andExpect(jsonPath("$.data.players[9].player").value(nullValue()))
                    .andExpect(jsonPath("$.data.players[9].teamId").value(teams.b().toString()))
                    .andExpect(jsonPath("$.data.players[9].games").value(2))
                    .andExpect(content().string(not(containsString(account))));
        });
    }

    @Test
    void seriesOutsideAPublicTournamentIsNotFound() {
        rolledBack(() -> {
            Teams teams = seedTeams();
            UUID privateSeries = insertSeries(insertTournament("finished", false), teams, 3, 2, 0, teams.a(), "finished");
            UUID draftSeries = insertSeries(insertTournament("draft", true), teams, 3, 2, 0, teams.a(), "finished");
            UUID privateGame = insertGame(privateSeries, 1, "finished", teams.a(), teams.aOnRadiant());
            insertRows(privateSeries, privateGame, teams.aOnRadiant(), 10);

            analytics(privateSeries).andExpect(status().isNotFound());
            analytics(draftSeries).andExpect(status().isNotFound());
            analytics(UUID.randomUUID()).andExpect(status().isNotFound());
            mockMvc.perform(get("/api/public/matches/not-a-uuid/analytics")).andExpect(status().isBadRequest());
        });
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private ResultActions analytics(UUID matchId) throws Exception {
        return mockMvc.perform(get("/api/public/matches/{matchId}/analytics", matchId));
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

    private Teams seedTeams() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        List<UUID> aPlayers = new ArrayList<>();
        List<UUID> bPlayers = new ArrayList<>();
        List<UUID> aHeroes = new ArrayList<>();
        List<UUID> bHeroes = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            aPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
            bPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
            aHeroes.add(insertHero(suffix, index));
            bHeroes.add(insertHero(suffix, index + 5));
        }
        UUID teamA = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'SA') returning id",
                UUID.class, "Series A " + suffix, "series-a-" + suffix);
        UUID teamB = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'SB') returning id",
                UUID.class, "Series B " + suffix, "series-b-" + suffix);
        return new Teams(teamA, teamB, aPlayers, bPlayers, aHeroes, bHeroes);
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
                "npc_dota_hero_series_" + suffix + "_" + index,
                "Series Hero %s %02d".formatted(suffix, index),
                "series-hero-%s-%02d".formatted(suffix, index));
    }

    private UUID insertTournament(String status, boolean isPublic) {
        String slug = "series-" + UUID.randomUUID();
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '2 days', ?, 8)
                returning id
                """,
                UUID.class, slug, "Series " + slug, status, isPublic);
    }

    private UUID insertSeries(UUID tournament, Teams teams, int bestOf, int scoreA, int scoreB, UUID winner,
            String status) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, score_a, score_b,
                   winner_team_id)
                values (?, 'Final', 1, ?::public.dotaops_match_status, ?, ?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class, tournament, status, bestOf, teams.a(), teams.b(), scoreA, scoreB, winner);
    }

    private UUID insertGame(UUID series, int number, String status, UUID winner, Sides sides) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, 2000, now() - make_interval(hours => ?))
                returning id
                """,
                UUID.class, series, number, status, randomDotaMatchId(), sides.radiantTeam(), sides.direTeam(), winner,
                10 - number);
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

    /** Radiant's five rows, then Dire's, cut to {@code rows}; every row has 5/3/7, 500 GPM and 450 XPM. */
    private void insertRows(UUID series, UUID game, Sides sides, int rows) {
        UUID importId = insertImport(series, game, "ready");
        for (int index = 0; index < rows; index++) {
            boolean radiant = index < 5;
            int slotIndex = radiant ? index : index - 5;
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                       kills, deaths, assists, gold_per_min, xp_per_min)
                    values (?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 7, 500, 450)
                    """,
                    importId, series, game,
                    radiant ? sides.radiantTeam() : sides.direTeam(),
                    (radiant ? sides.radiantPlayers() : sides.direPlayers()).get(slotIndex),
                    (radiant ? sides.radiantHeroes() : sides.direHeroes()).get(slotIndex),
                    radiant ? slotIndex : 128 + slotIndex,
                    radiant);
        }
    }

    /** Marks the game parsed; slot 0 placed 3 observers, stunned 12.5 s and killed a tower. */
    private void parse(UUID game) {
        jdbcTemplate.update("update public.match_games set opendota_parse_version = 21 where id = ?", game);
        jdbcTemplate.update(
                """
                update public.match_players
                set observers_placed = 3, stun_seconds = 12.5, tower_kills = 1, teamfight_participation = 0.5
                where match_game_id = ? and player_slot = 0
                """,
                game);
    }

    private void insertStandaloneGame(UUID profileId, UUID heroId) {
        UUID game = jdbcTemplate.queryForObject(
                """
                insert into public.match_games (game_number, status, dota_match_id, duration_seconds, started_at)
                values (1, 'finished', ?, 2000, now() - interval '1 hour')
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

    @FunctionalInterface
    private interface ThrowingBody {
        void run() throws Exception;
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

    private record Teams(
            UUID a,
            UUID b,
            List<UUID> aPlayers,
            List<UUID> bPlayers,
            List<UUID> aHeroes,
            List<UUID> bHeroes
    ) {

        Sides aOnRadiant() {
            return new Sides(a, aPlayers, aHeroes, b, bPlayers, bHeroes);
        }

        Sides bOnRadiant() {
            return new Sides(b, bPlayers, bHeroes, a, aPlayers, aHeroes);
        }
    }
}
