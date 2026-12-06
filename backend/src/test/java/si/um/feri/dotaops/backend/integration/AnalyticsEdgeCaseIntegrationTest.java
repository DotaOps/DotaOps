package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The edge-case fixture from the analytics plan (section 7) against the analytics endpoints on a real database. One
 * series of team T against team O holds one game per case:
 * <ul>
 *   <li>G1: a normal, parsed game T won;</li>
 *   <li>G2: a stand-in game: a player of team U plays for T, and T won;</li>
 *   <li>G3: a normal game O won;</li>
 *   <li>G4: no start time anywhere, T won;</li>
 *   <li>G5: T's actor played a hero the catalog does not know (provider id kept), O won;</li>
 *   <li>G6: a cancelled game with a winner (T);</li>
 *   <li>G7: no winner yet.</li>
 * </ul>
 * A second series of T against O was cancelled after a game T won. Every game but G1 is unparsed. "Nine
 * participants" (#170) has its own test below. "Unknown winner"
 * is also covered by {@link AnalyticsOutcomeIntegrationTest}, "mid-season transfer" by
 * {@link TeamAnalyticsIntegrationTest} and "standalone, then linked" by {@link LinkedMatchImportIntegrationTest}.
 * Everything runs in a rolled-back transaction that the requests join.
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
class AnalyticsEdgeCaseIntegrationTest extends PostgresIntegrationTestSupport {

    private static final int UNKNOWN_DOTA_HERO_ID = 9_999;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void teamAnalyticsCountsOnlyCompleteDecidedLiveGamesAndCreditsTheStandIn() {
        rolledBack(f -> {
            perform(get("/api/teams/{teamId}/analytics", f.teamT).header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    // G1, G2, G4 won and G3, G5 lost; G6, G7 and the cancelled series left out.
                    .andExpect(jsonPath("$.data.summary.games").value(5))
                    .andExpect(jsonPath("$.data.summary.wins").value(3))
                    .andExpect(jsonPath("$.data.summary.losses").value(2))
                    .andExpect(jsonPath("$.data.coverage.unknownOutcome").value(1))
                    .andExpect(jsonPath("$.data.coverage.missingPlayedAt").value(1))
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                    // Form orders only games with a played-at time: G5, G3, G2, G1.
                    .andExpect(jsonPath("$.data.form.results", hasSize(4)))
                    .andExpect(jsonPath("$.data.form.results[0]").value("L"))
                    .andExpect(jsonPath("$.data.players[?(@.profileId == '%s')].games".formatted(f.standIn)).value(1))
                    .andExpect(jsonPath("$.data.players[?(@.profileId == '%s')].currentMember".formatted(f.standIn))
                            .value(false))
                    .andExpect(jsonPath("$.data.players[?(@.profileId == '%s')].games".formatted(f.self)).value(5))
                    .andExpect(jsonPath("$.data.players[?(@.profileId == '%s')].games".formatted(f.benched)).value(4))
                    .andExpect(jsonPath("$.data.heroPool[*].heroId", not(hasItem(nullValue()))));

            // A time range drops G4, which has no start time.
            perform(get("/api/teams/{teamId}/analytics", f.teamT)
                    .param("from", Instant.now().minus(11, ChronoUnit.HOURS).toString())
                    .header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.games").value(4))
                    .andExpect(jsonPath("$.data.summary.wins").value(2));
        });
    }

    @Test
    void publicAnalyticsLeaveOutCancelledAndUntimedGames() {
        rolledBack(f -> {
            perform(get("/api/public/analytics/teams").param("tournamentId", f.tournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].gamesPlayed".formatted(f.teamT)).value(5))
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].wins".formatted(f.teamT)).value(3))
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].losses".formatted(f.teamT)).value(2))
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].gamesPlayed".formatted(f.teamO)).value(5))
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].wins".formatted(f.teamO)).value(2));

            // A time range places games by their start time only: G4 is out, not placed by its creation time.
            perform(get("/api/public/analytics/teams")
                    .param("tournamentId", f.tournament.toString())
                    .param("from", Instant.now().minus(11, ChronoUnit.HOURS).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].gamesPlayed".formatted(f.teamT)).value(4));

            // The stand-in's game is credited to T, the team they played for.
            perform(get("/api/public/analytics/players")
                    .param("tournamentId", f.tournament.toString())
                    .param("profileId", f.standIn.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].teamId").value(f.teamT.toString()))
                    .andExpect(jsonPath("$.data[0].gamesPlayed").value(1))
                    .andExpect(jsonPath("$.data[0].wins").value(1));

            // The unknown hero is not a hero row.
            perform(get("/api/public/analytics/heroes")
                    .param("tournamentId", f.tournament.toString())
                    .param("limit", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].heroId", not(hasItem(nullValue()))));
        });
    }

    @Test
    void personalSnapshotKeepsTheOwnRowAndReportsWhatItLeftOut() {
        rolledBack(f -> {
            perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    // G1-G5; G6, the cancelled series and G7 are out.
                    .andExpect(jsonPath("$.data.coverage.eligibleGames").value(5))
                    .andExpect(jsonPath("$.data.coverage.parsedGames").value(1))
                    .andExpect(jsonPath("$.data.coverage.unparsedGames").value(4))
                    .andExpect(jsonPath("$.data.coverage.excluded.unknownOutcome").value(1))
                    .andExpect(jsonPath("$.data.coverage.excluded.missingPlayedAt").value(1))
                    .andExpect(jsonPath("$.data.coverage.excluded.missingHero").value(1))
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"))
                    .andExpect(jsonPath("$.data.summary.games").value(5))
                    .andExpect(jsonPath("$.data.summary.wins").value(3))
                    // Unparsed games carry no GPM here: the mean is over G1 only, not pulled down by zeros.
                    .andExpect(jsonPath("$.data.summary.avgGpm").value(600.0))
                    .andExpect(jsonPath("$.data.recentMatches", hasSize(4)))
                    .andExpect(jsonPath("$.data.heroes[*].heroId", not(hasItem(nullValue()))));

            perform(get("/api/me/analytics/form").header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalGames").value(5))
                    .andExpect(jsonPath("$.data.windows[0].current.games").value(4));

            perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(f.standInAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.coverage.eligibleGames").value(1))
                    .andExpect(jsonPath("$.data.recentMatches[0].teamName").value(f.teamTName));
        });
    }

    @Test
    void teamCompareUsesTheSamePopulationAsTeamMetrics() {
        rolledBack(f -> {
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamT.toString())
                    .param("teamBId", f.teamO.toString())
                    .param("tournamentId", f.tournament.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(5))
                    .andExpect(jsonPath("$.data.summary.sideA.unknownOutcomeGames").value(1))
                    .andExpect(jsonPath("$.data.summary.sideA.missingHeroRows").value(1))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(5))
                    .andExpect(jsonPath("$.data.teamAHeroes[*].teamGames", everyItemIs(5)))
                    .andExpect(jsonPath("$.data.teamBHeroes[*].teamGames", everyItemIs(5)));
        });
    }

    /**
     * "Nine participants" (#170): a decided game with only nine player rows is partial. Team metrics, public team
     * metrics and team compare leave it out, and the team view reports it as incomplete; the personal snapshot still
     * counts it for a player whose own row is there.
     */
    @Test
    void gameWithNineParticipantsIsLeftOutOfTeamMetrics() {
        rolledBack(f -> {
            UUID series = insertMatch(f.tournament, f.teamT, f.teamO, "finished");
            UUID partial = insertGame(series, 1, "finished", f.teamT, f.teamT, f.teamO, 3);
            List<UUID> heroes = jdbcTemplate.queryForList(
                    "select id from public.heroes order by dota_hero_id limit 10", UUID.class);
            List<UUID> tPlayers = jdbcTemplate.queryForList(
                    "select profile_id from public.team_members where team_id = ? order by profile_id",
                    UUID.class, f.teamT);
            List<UUID> oPlayers = jdbcTemplate.queryForList(
                    "select profile_id from public.team_members where team_id = ? order by profile_id",
                    UUID.class, f.teamO);
            insertLineup(series, partial, new Lineup(f.teamT, f.teamO, tPlayers, oPlayers, heroes), f.teamT, 9, null);

            perform(get("/api/teams/{teamId}/analytics", f.teamT).header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.games").value(5))
                    .andExpect(jsonPath("$.data.summary.wins").value(3))
                    .andExpect(jsonPath("$.data.coverage.incompleteGames").value(1))
                    .andExpect(jsonPath("$.data.players[?(@.profileId == '%s')].games".formatted(f.self)).value(5))
                    .andExpect(jsonPath("$.data.state").value("PARTIAL"));
            perform(get("/api/public/analytics/teams").param("tournamentId", f.tournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].gamesPlayed".formatted(f.teamT)).value(5))
                    .andExpect(jsonPath("$.data[?(@.teamId == '%s')].gamesPlayed".formatted(f.teamO)).value(5));
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamT.toString())
                    .param("teamBId", f.teamO.toString())
                    .param("tournamentId", f.tournament.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(5))
                    .andExpect(jsonPath("$.data.teamAHeroes[*].teamGames", everyItemIs(5)));

            // The own row of the partial game is complete, so the personal snapshot counts it: G1-G5 and this one.
            perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(f.selfAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.coverage.eligibleGames").value(6));
        });
    }

    /**
     * The public rule (contract sections 12 and 16.3, #171): a game is public only in a public tournament with a
     * public status (registration, published, live, finished). T and O also played one decided game each in a draft,
     * an archived and a private finished tournament, team D played only in the draft one, and the actor has a
     * standalone game. None of it reaches a public response. Tournament metrics also leave out the undecided G7.
     */
    @Test
    void publicResponsesLeaveOutNonPublicTournamentsAndStandaloneGames() {
        rolledBack(f -> {
            String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
            List<UUID> heroes = jdbcTemplate.queryForList(
                    "select id from public.heroes order by dota_hero_id limit 10", UUID.class);
            List<UUID> oPlayers = members(f.teamO);
            Lineup lineup = new Lineup(f.teamT, f.teamO, members(f.teamT), oPlayers, heroes);
            UUID draft = insertTournament("draft", true, "draft-" + suffix);
            UUID archived = insertTournament("archived", true, "archived-" + suffix);
            UUID hidden = insertTournament("finished", false, "hidden-" + suffix);
            for (UUID tournament : List.of(draft, archived, hidden)) {
                UUID series = insertMatch(tournament, f.teamT, f.teamO, "finished");
                UUID game = insertGame(series, 1, "finished", f.teamT, f.teamT, f.teamO, 2);
                insertLineup(series, game, lineup, f.teamT, 10, null);
            }
            String teamDName = "Edge D " + suffix;
            UUID teamD = insertTeam(teamDName, "edge-d-" + suffix);
            List<UUID> dPlayers = List.of(player(), player(), player(), player(), player());
            dPlayers.forEach(profile -> insertMember(teamD, profile));
            UUID draftSeries = insertMatch(draft, teamD, f.teamO, "finished");
            UUID draftGame = insertGame(draftSeries, 2, "finished", teamD, teamD, f.teamO, 2);
            insertLineup(draftSeries, draftGame, new Lineup(teamD, f.teamO, dPlayers, oPlayers, heroes), teamD, 10,
                    null);
            insertStandaloneGame(f.self, heroes.get(0));

            for (UUID tournament : List.of(draft, archived, hidden)) {
                perform(get("/api/public/analytics/tournaments/{tournamentId}", tournament))
                        .andExpect(status().isNotFound());
                perform(get("/api/public/analytics/tournaments").param("tournamentId", tournament.toString()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data", hasSize(0)));
            }

            // G1-G5: the cancelled G6, the undecided G7 and the cancelled series are not counted.
            perform(get("/api/public/analytics/tournaments/{tournamentId}", f.tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.gamesPlayed").value(5))
                    .andExpect(jsonPath("$.data.mostPickedHeroes[0].picks").value(5));

            // Without a tournament filter every row still comes from the public tournament only.
            perform(get("/api/public/analytics/players").param("profileId", f.self.toString()).param("limit", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].tournamentId").value(f.tournament.toString()))
                    .andExpect(jsonPath("$.data[0].gamesPlayed").value(5));
            perform(get("/api/public/analytics/teams").param("teamId", f.teamO.toString()).param("limit", "100"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].tournamentId").value(f.tournament.toString()))
                    .andExpect(jsonPath("$.data[0].gamesPlayed").value(5));
            perform(get("/api/public/analytics/teams").param("teamId", teamD.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(0)));
            perform(get("/api/public/analytics/heroes").param("teamId", f.teamT.toString()).param("limit", "100"))
                    .andExpect(status().isOk())
                    // T's five heroes; the actor's unknown hero in G5 is not a hero row.
                    .andExpect(jsonPath("$.data", hasSize(5)))
                    .andExpect(jsonPath("$.data[*].tournamentId", everyItemIsText(f.tournament.toString())));
            perform(get("/api/public/analytics/heroes").param("teamId", teamD.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(0)));

            // A player comparing two players outside their own team sees the public scope only.
            perform(get("/api/analytics/compare/players")
                    .param("profileAId", f.self.toString())
                    .param("profileBId", f.benched.toString())
                    .header("Authorization", bearer(f.standInAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("PUBLIC"))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(5))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(4));

            // Team D's players played only in the draft tournament, so the public search does not find them.
            perform(get("/api/analytics/compare/players/candidates")
                    .param("query", teamDName)
                    .header("Authorization", bearer(f.standInAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.candidates", hasSize(0)));
            perform(get("/api/analytics/compare/players/candidates")
                    .param("query", "Edge O " + suffixOf(f.teamTName))
                    .header("Authorization", bearer(f.standInAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.candidates", hasSize(5)));
        });
    }

    private static org.hamcrest.Matcher<Iterable<? extends Object>> everyItemIs(int value) {
        return org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is((Object) value));
    }

    private static org.hamcrest.Matcher<Iterable<? extends Object>> everyItemIsText(String value) {
        return org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is((Object) value));
    }

    private static String suffixOf(String teamName) {
        return teamName.substring(teamName.lastIndexOf(' ') + 1);
    }

    // --- fixture ---------------------------------------------------------------------------------------------------

    private Fixture seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        UUID selfAuth = UUID.randomUUID();
        UUID standInAuth = UUID.randomUUID();
        UUID adminAuth = UUID.randomUUID();
        UUID self = upsertProfile(selfAuth, "player");
        UUID standIn = upsertProfile(standInAuth, "player");
        upsertProfile(adminAuth, "admin");
        List<UUID> tPlayers = List.of(self, player(), player(), player(), player());
        List<UUID> oPlayers = List.of(player(), player(), player(), player(), player());
        UUID benched = tPlayers.get(4);
        List<UUID> heroes = jdbcTemplate.queryForList(
                "select id from public.heroes order by dota_hero_id limit 10", UUID.class);

        String teamTName = "Edge T " + suffix;
        UUID teamT = insertTeam(teamTName, "edge-t-" + suffix);
        UUID teamO = insertTeam("Edge O " + suffix, "edge-o-" + suffix);
        UUID teamU = insertTeam("Edge U " + suffix, "edge-u-" + suffix);
        tPlayers.forEach(profile -> insertMember(teamT, profile));
        oPlayers.forEach(profile -> insertMember(teamO, profile));
        insertMember(teamU, standIn);

        UUID tournament = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '2 days', true, 8)
                returning id
                """,
                UUID.class,
                "edge-" + suffix,
                "Edge Cup " + suffix);
        UUID series = insertMatch(tournament, teamT, teamO, "finished");
        Lineup lineup = new Lineup(teamT, teamO, tPlayers, oPlayers, heroes);

        UUID g1 = insertGame(series, 1, "finished", teamT, teamT, teamO, 10);
        jdbcTemplate.update("update public.match_games set opendota_parse_version = 22 where id = ?", g1);
        insertLineup(series, g1, lineup, teamT, 10, 600);

        UUID g2 = insertGame(series, 2, "finished", teamT, teamT, teamO, 9);
        insertLineup(series, g2, lineup.withTSlot(4, standIn), teamT, 10, null);

        UUID g3 = insertGame(series, 3, "finished", teamO, teamT, teamO, 8);
        insertLineup(series, g3, lineup, teamO, 10, null);

        UUID g4 = insertGame(series, 4, "finished", teamT, teamT, teamO, null);
        insertLineup(series, g4, lineup, teamT, 10, null);

        UUID g5 = insertGame(series, 5, "finished", teamO, teamT, teamO, 7);
        insertLineup(series, g5, lineup, teamO, 10, null);
        jdbcTemplate.update(
                "update public.match_players set hero_id = null, dota_hero_id = ? where match_game_id = ? and profile_id = ?",
                UNKNOWN_DOTA_HERO_ID,
                g5,
                self);

        UUID g6 = insertGame(series, 6, "cancelled", teamT, teamT, teamO, 6);
        insertLineup(series, g6, lineup, teamT, 10, null);

        UUID g7 = insertGame(series, 7, "scheduled", null, teamT, teamO, 5);
        insertLineup(series, g7, lineup, null, 10, null);

        UUID cancelledSeries = insertMatch(tournament, teamT, teamO, "cancelled");
        UUID cancelledGame = insertGame(cancelledSeries, 1, "finished", teamT, teamT, teamO, 4);
        insertLineup(cancelledSeries, cancelledGame, lineup, teamT, 10, null);

        return new Fixture(selfAuth, standInAuth, adminAuth, self, standIn, benched, teamT, teamTName, teamO,
                tournament);
    }

    private UUID player() {
        return upsertProfile(UUID.randomUUID(), "player");
    }

    private List<UUID> members(UUID teamId) {
        return jdbcTemplate.queryForList(
                "select profile_id from public.team_members where team_id = ? order by profile_id", UUID.class, teamId);
    }

    private UUID insertTournament(String status, boolean isPublic, String slug) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '2 days', ?, 8)
                returning id
                """,
                UUID.class,
                slug,
                "Edge " + slug,
                status,
                isPublic);
    }

    /** A decided standalone game ("Import my recent matches"): no match, no team, won on Radiant. */
    private void insertStandaloneGame(UUID profileId, UUID heroId) {
        UUID gameId = insertGame(null, 1, "finished", null, null, null, 1);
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
                  (match_import_id, match_game_id, profile_id, hero_id, player_slot, is_radiant, is_winner, team_side,
                   kills, deaths, assists)
                values (?, ?, ?, ?, 0, true, true, 'RADIANT', 5, 3, 9)
                """,
                importId,
                gameId,
                profileId,
                heroId);
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    private void insertMember(UUID teamId, UUID profileId) {
        jdbcTemplate.update("insert into public.team_members (team_id, profile_id) values (?, ?)", teamId, profileId);
    }

    private UUID insertMatch(UUID tournamentId, UUID teamA, UUID teamB, String status) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id)
                values (?, 'Final', 1, ?::public.dotaops_match_status, 7, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                status,
                teamA,
                teamB);
    }

    /** A game with T on Radiant. {@code hoursAgo} null leaves the start time empty. */
    private UUID insertGame(UUID matchId, int number, String status, UUID winner, UUID radiant, UUID dire,
            Integer hoursAgo) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, 2000,
                        case when ?::integer is null then null else now() - make_interval(hours => ?::integer) end)
                returning id
                """,
                UUID.class,
                matchId,
                number,
                status,
                randomDotaMatchId(),
                radiant,
                dire,
                winner,
                hoursAgo,
                hoursAgo);
    }

    /** The import and the player rows: T's five on Radiant, then O's, cut to {@code rows}. */
    private void insertLineup(UUID matchId, UUID gameId, Lineup lineup, UUID winner, int rows, Integer gpm) {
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
            UUID team = radiant ? lineup.teamT() : lineup.teamO();
            UUID profile = radiant ? lineup.tPlayers().get(index) : lineup.oPlayers().get(index - 5);
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                       is_winner, kills, deaths, assists, gold_per_min, xp_per_min)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 9, ?, ?)
                    """,
                    importId,
                    matchId,
                    gameId,
                    team,
                    profile,
                    lineup.heroes().get(index),
                    radiant ? index : 128 + index - 5,
                    radiant,
                    winner == null ? null : winner.equals(team),
                    gpm,
                    gpm);
        }
    }

    private ResultActions perform(RequestBuilder request) throws Exception {
        return mockMvc.perform(request);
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

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run(Fixture fixture) throws Exception;
    }

    private record Lineup(UUID teamT, UUID teamO, List<UUID> tPlayers, List<UUID> oPlayers, List<UUID> heroes) {

        Lineup withTSlot(int slot, UUID profile) {
            List<UUID> replaced = new java.util.ArrayList<>(tPlayers);
            replaced.set(slot, profile);
            return new Lineup(teamT, teamO, List.copyOf(replaced), oPlayers, heroes);
        }
    }

    private record Fixture(
            UUID selfAuth,
            UUID standInAuth,
            UUID adminAuth,
            UUID self,
            UUID standIn,
            UUID benched,
            UUID teamT,
            String teamTName,
            UUID teamO,
            UUID tournament
    ) {
    }
}
