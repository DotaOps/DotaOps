package si.um.feri.dotaops.backend.integration;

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

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The public stats tables ({@code docs/reference/public-analytics-api.md}) on a real database, without a login. A public,
 * finished tournament P holds one series of team A against team B (A won the series):
 * <ul>
 *   <li>G1: A on Radiant won; patch 60; draft with Radiant (A) banning hero 10;</li>
 *   <li>G2: A on Dire lost; patch 61; draft with Radiant (B) banning hero 10;</li>
 *   <li>G3: A on Radiant won; nine player rows (B's fifth player missing), no draft;</li>
 *   <li>G4: cancelled with a winner; G5: no winner yet.</li>
 * </ul>
 * A's players play heroes 0-4 and B's heroes 5-9 in every game. The same teams also play in a private tournament and in
 * a public tournament still in draft, and A's first player has a standalone game; none of these may count. For the
 * detail pages (sections 15-19) there are also heroes 11 (no rows) and 12 (banned only in the private tournament), a team
 * C that played only in the private tournament and a profile with only a standalone game; none of them has a page.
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
class PublicStatsIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void heroesTableCountsPicksBansAndSidesOfPublicGamesOnly() {
        rolledBack(f -> {
            perform(get("/api/public/stats/heroes").param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(header().string("Cache-Control", containsString("public")))
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.scope.gamesWithDraft").value(2))
                    .andExpect(jsonPath("$.data.sort").value("games"))
                    .andExpect(jsonPath("$.data.direction").value("desc"))
                    .andExpect(jsonPath("$.data.page.totalElements").value(11))
                    // Hero 0 (A's first player): G1 Radiant won, G2 Dire lost, G3 Radiant won.
                    .andExpect(hero(f, 0, "games").value(3))
                    .andExpect(hero(f, 0, "wins").value(2))
                    .andExpect(hero(f, 0, "losses").value(1))
                    .andExpect(hero(f, 0, "winRate").value(66.67))
                    .andExpect(hero(f, 0, "radiantGames").value(2))
                    .andExpect(hero(f, 0, "radiantWinRate").value(100.0))
                    .andExpect(hero(f, 0, "direGames").value(1))
                    .andExpect(hero(f, 0, "direWinRate").value(0.0))
                    .andExpect(hero(f, 0, "pickRate").value(100.0))
                    .andExpect(hero(f, 0, "bans").value(0))
                    .andExpect(hero(f, 0, "banRate").value(0.0))
                    .andExpect(hero(f, 0, "contestRate").value(100.0))
                    // Kills 5, 3, 6; deaths 2, 4, 1; assists 10, 6, 7.
                    .andExpect(hero(f, 0, "avgKills").value(4.67))
                    .andExpect(hero(f, 0, "avgDeaths").value(2.33))
                    .andExpect(hero(f, 0, "avgAssists").value(7.67))
                    .andExpect(hero(f, 0, "kda").value(5.29))
                    .andExpect(hero(f, 0, "avgGpm").value(500.0))
                    // Hero 9: B's fifth player is missing from G3.
                    .andExpect(hero(f, 9, "games").value(2))
                    .andExpect(hero(f, 9, "pickRate").value(66.67))
                    // Hero 10 was only banned, once in each drafted game.
                    .andExpect(hero(f, 10, "games").value(0))
                    .andExpect(hero(f, 10, "winRate").value(hasItem(nullValue())))
                    .andExpect(hero(f, 10, "pickRate").value(0.0))
                    .andExpect(hero(f, 10, "bans").value(2))
                    .andExpect(hero(f, 10, "banRate").value(100.0))
                    .andExpect(hero(f, 10, "contestRate").value(100.0))
                    .andExpect(hero(f, 10, "avgKills").value(hasItem(nullValue())))
                    .andExpect(hero(f, 10, "kda").value(hasItem(nullValue())));

            // Team A only: its three games; only bans by A's side (Radiant in G1) count.
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("teamId", f.teamA.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.scope.gamesWithDraft").value(2))
                    .andExpect(jsonPath("$.data.page.totalElements").value(6))
                    .andExpect(hero(f, 10, "bans").value(1))
                    .andExpect(hero(f, 10, "banRate").value(50.0))
                    .andExpect(hero(f, 10, "contestRate").value(50.0))
                    .andExpect(hero(f, 0, "contestRate").value(100.0))
                    .andExpect(jsonPath("$.data.items[*].heroId", not(hasItem(f.heroes.get(5).toString()))));

            // Position 1 at high or medium confidence: hero 0 in G1 and G2 (G3 is low), hero 5 in G1. No ban columns.
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("position", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.items", hasSize(2)))
                    .andExpect(jsonPath("$.data.items[0].heroId").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.items[0].games").value(2))
                    .andExpect(jsonPath("$.data.items[0].bans").doesNotExist())
                    .andExpect(jsonPath("$.data.items[0].banRate").doesNotExist())
                    .andExpect(jsonPath("$.data.items[1].heroId").value(f.heroes.get(5).toString()))
                    .andExpect(jsonPath("$.data.items[1].games").value(1));

            // Patch 61 is G2 only; a time range from seven hours ago holds G2 and G3.
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("patchId", "61"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(1))
                    .andExpect(hero(f, 0, "games").value(1))
                    .andExpect(hero(f, 0, "direGames").value(1));
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("from", Instant.now().minus(7, ChronoUnit.HOURS).toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(2))
                    .andExpect(jsonPath("$.data.scope.gamesWithDraft").value(1))
                    .andExpect(hero(f, 0, "games").value(2));
        });
    }

    @Test
    void playersTableUsesLinkedProfilesTheirTeamAndPosition() {
        rolledBack(f -> {
            perform(get("/api/public/stats/players").param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.page.totalElements").value(10))
                    .andExpect(player(f.aPlayers.get(0), "name").value(f.carryName))
                    .andExpect(player(f.aPlayers.get(0), "teamId").value(f.teamA.toString()))
                    .andExpect(player(f.aPlayers.get(0), "teamName").value(f.teamAName))
                    .andExpect(player(f.aPlayers.get(0), "teamSlug").value(f.teamASlug()))
                    .andExpect(player(f.aPlayers.get(0), "games").value(3))
                    .andExpect(player(f.aPlayers.get(0), "wins").value(2))
                    .andExpect(player(f.aPlayers.get(0), "winRate").value(66.67))
                    .andExpect(player(f.aPlayers.get(0), "mostPlayedPosition").value(1))
                    .andExpect(player(f.aPlayers.get(0), "kda").value(5.29))
                    .andExpect(player(f.bPlayers.get(4), "games").value(2))
                    .andExpect(jsonPath("$.data.items[*].steamId").doesNotExist())
                    .andExpect(jsonPath("$.data.items[*].nickname").doesNotExist());

            // Name search and minimum games act on the rows, not on the scope.
            perform(get("/api/public/stats/players")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("q", "STATS CARRY"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(1)))
                    .andExpect(jsonPath("$.data.items[0].profileId").value(f.aPlayers.get(0).toString()))
                    .andExpect(jsonPath("$.data.scope.games").value(3));
            perform(get("/api/public/stats/players")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("minGames", "3"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.page.totalElements").value(9));

            // Without a tournament filter, A's first player still has only the three public games: the private
            // tournament, the draft tournament and the standalone game are not counted.
            perform(get("/api/public/stats/players")
                    .param("teamId", f.teamA.toString())
                    .param("q", f.carryName))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(1)))
                    .andExpect(jsonPath("$.data.items[0].games").value(3))
                    .andExpect(jsonPath("$.data.scope.games").value(3));
        });
    }

    @Test
    void teamsTableCountsCompleteGamesAndSeries() {
        rolledBack(f -> {
            perform(get("/api/public/stats/teams").param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.page.totalElements").value(2))
                    // G3 has nine rows and is left out; G1 won, G2 lost.
                    .andExpect(team(f.teamA, "games").value(2))
                    .andExpect(team(f.teamA, "wins").value(1))
                    .andExpect(team(f.teamA, "losses").value(1))
                    .andExpect(team(f.teamA, "winRate").value(50.0))
                    .andExpect(team(f.teamA, "series").value(1))
                    .andExpect(team(f.teamA, "seriesWins").value(1))
                    .andExpect(team(f.teamA, "seriesLosses").value(0))
                    .andExpect(team(f.teamA, "tag").value("SA"))
                    .andExpect(team(f.teamA, "slug").value(f.teamASlug()))
                    // Team sums per game: kills 25 and 15, deaths 10 and 20, GPM 2500 in both.
                    .andExpect(team(f.teamA, "avgKills").value(20.0))
                    .andExpect(team(f.teamA, "avgDeaths").value(15.0))
                    .andExpect(team(f.teamA, "avgGpm").value(2500.0))
                    .andExpect(team(f.teamA, "avgDurationSeconds").value(2500.0))
                    .andExpect(team(f.teamA, "avgDurationWinsSeconds").value(2000.0))
                    .andExpect(team(f.teamA, "avgDurationLossesSeconds").value(3000.0))
                    .andExpect(team(f.teamB, "seriesWins").value(0))
                    .andExpect(team(f.teamB, "seriesLosses").value(1));

            // Team filter and tag search; the private and draft tournaments add nothing.
            perform(get("/api/public/stats/teams").param("teamId", f.teamA.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(1)))
                    .andExpect(jsonPath("$.data.items[0].games").value(2))
                    .andExpect(jsonPath("$.data.items[0].series").value(1));
            perform(get("/api/public/stats/teams")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("q", "sb"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(1)))
                    .andExpect(jsonPath("$.data.items[0].teamId").value(f.teamB.toString()));
        });
    }

    @Test
    void nonPublicTournamentsGiveEmptyTablesAndAreNotOffered() {
        rolledBack(f -> {
            for (UUID hidden : List.of(f.privateTournament, f.draftTournament)) {
                for (String table : List.of("heroes", "players", "teams")) {
                    perform(get("/api/public/stats/" + table).param("tournamentId", hidden.toString()))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.data.items", hasSize(0)))
                            .andExpect(jsonPath("$.data.page.totalElements").value(0))
                            .andExpect(jsonPath("$.data.scope.games").value(0));
                }
            }

            perform(get("/api/public/stats/filters"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.tournaments[*].id", hasItem(f.publicTournament.toString())))
                    .andExpect(jsonPath("$.data.tournaments[*].id", not(hasItem(f.privateTournament.toString()))))
                    .andExpect(jsonPath("$.data.tournaments[*].id", not(hasItem(f.draftTournament.toString()))))
                    .andExpect(jsonPath("$.data.teams[*].id", hasItem(f.teamA.toString())))
                    .andExpect(jsonPath("$.data.teams[?(@.id == '%s')].slug".formatted(f.teamA))
                            .value(hasItem(f.teamASlug())))
                    .andExpect(jsonPath("$.data.teams[*].id", not(hasItem(f.teamC.toString()))))
                    .andExpect(jsonPath("$.data.patches[*].id", hasItem(61)))
                    // Heroes with a counted row; hero 10 was only banned, so the games filter does not offer it.
                    .andExpect(jsonPath("$.data.heroes[*].id", hasItem(f.heroes.get(0).toString())))
                    .andExpect(jsonPath("$.data.heroes[*].id", not(hasItem(f.heroes.get(10).toString()))));
        });
    }

    @Test
    void sortingAndPagingAreServerSideWithNullsLast() {
        rolledBack(f -> {
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("sort", "name")
                    .param("direction", "asc")
                    .param("size", "2")
                    .param("page", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(2)))
                    .andExpect(jsonPath("$.data.items[0].heroId").value(f.heroes.get(2).toString()))
                    .andExpect(jsonPath("$.data.items[1].heroId").value(f.heroes.get(3).toString()))
                    .andExpect(jsonPath("$.data.page.totalElements").value(11))
                    .andExpect(jsonPath("$.data.page.totalPages").value(6))
                    .andExpect(jsonPath("$.data.page.hasNext").value(true))
                    .andExpect(jsonPath("$.data.page.hasPrevious").value(true));

            // A page past the end keeps the scope and the row count.
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("size", "50")
                    .param("page", "3"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(0)))
                    .andExpect(jsonPath("$.data.page.totalElements").value(11))
                    .andExpect(jsonPath("$.data.scope.games").value(3));

            // The banned-only hero has no kills average: last in both directions.
            for (String direction : List.of("asc", "desc")) {
                perform(get("/api/public/stats/heroes")
                        .param("tournamentId", f.publicTournament.toString())
                        .param("sort", "avgKills")
                        .param("direction", direction))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.items[10].heroId").value(f.heroes.get(10).toString()));
            }
            perform(get("/api/public/stats/heroes")
                    .param("tournamentId", f.publicTournament.toString())
                    .param("sort", "avgKills")
                    .param("direction", "desc"))
                    .andExpect(jsonPath("$.data.items[0].avgKills").value(4.67));
        });
    }

    @Test
    void heroPageShowsRowPositionsPlayersAndTeams() {
        rolledBack(f -> {
            String tournament = f.publicTournament.toString();
            perform(get("/api/public/stats/heroes/{slug}", f.heroSlug(0)).param("tournamentId", tournament))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.hero.id").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.hero.slug").value(f.heroSlug(0)))
                    .andExpect(jsonPath("$.data.hero.roles", hasSize(0)))
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.scope.gamesWithDraft").value(2))
                    .andExpect(jsonPath("$.data.row.heroId").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.row.games").value(3))
                    .andExpect(jsonPath("$.data.row.kda").value(5.29))
                    // G1 and G2 at high confidence; G3 is low, so it is unassigned. 3 = 2 + 1.
                    .andExpect(jsonPath("$.data.positions", hasSize(1)))
                    .andExpect(jsonPath("$.data.positions[0].position").value(1))
                    .andExpect(jsonPath("$.data.positions[0].games").value(2))
                    .andExpect(jsonPath("$.data.positions[0].wins").value(1))
                    .andExpect(jsonPath("$.data.positions[0].winRate").value(50.0))
                    // Kills 5 + 3, assists 10 + 6, deaths 2 + 4.
                    .andExpect(jsonPath("$.data.positions[0].kda").value(4.0))
                    .andExpect(jsonPath("$.data.positions[0].avgGpm").value(500.0))
                    .andExpect(jsonPath("$.data.unassignedGames").value(1))
                    .andExpect(jsonPath("$.data.players", hasSize(1)))
                    .andExpect(jsonPath("$.data.players[0].player.profileId").value(f.aPlayers.get(0).toString()))
                    .andExpect(jsonPath("$.data.players[0].player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.players[0].team.slug").value(f.teamASlug()))
                    .andExpect(jsonPath("$.data.players[0].games").value(3))
                    .andExpect(jsonPath("$.data.players[0].winRate").value(66.67))
                    .andExpect(jsonPath("$.data.teams", hasSize(1)))
                    .andExpect(jsonPath("$.data.teams[0].team.id").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.teams[0].picks").value(3))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(2))
                    .andExpect(jsonPath("$.data.teams[0].bans").value(0));

            // Hero 10 was only banned: by A's side in G1, by B's side in G2. The private ban adds nothing.
            perform(get("/api/public/stats/heroes/{slug}", f.heroSlug(10)).param("tournamentId", tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.row.games").value(0))
                    .andExpect(jsonPath("$.data.row.bans").value(2))
                    .andExpect(jsonPath("$.data.positions", hasSize(0)))
                    .andExpect(jsonPath("$.data.unassignedGames").value(0))
                    .andExpect(jsonPath("$.data.players", hasSize(0)))
                    .andExpect(jsonPath("$.data.teams", hasSize(2)))
                    .andExpect(jsonPath("$.data.teams[0].team.id").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.teams[0].picks").value(0))
                    .andExpect(jsonPath("$.data.teams[0].winRate").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams[0].bans").value(1))
                    .andExpect(jsonPath("$.data.teams[1].team.id").value(f.teamB.toString()))
                    .andExpect(jsonPath("$.data.teams[1].bans").value(1));

            // Filters that leave nothing: the page still answers, with no row and empty lists.
            perform(get("/api/public/stats/heroes/{slug}", f.heroSlug(0)).param("patchId", "999999"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(0))
                    .andExpect(jsonPath("$.data.row").value(nullValue()))
                    .andExpect(jsonPath("$.data.positions", hasSize(0)))
                    .andExpect(jsonPath("$.data.players", hasSize(0)))
                    .andExpect(jsonPath("$.data.teams", hasSize(0)));

            // No public trace: no rows at all, or a ban only in the private tournament.
            for (int hidden : List.of(11, 12)) {
                perform(get("/api/public/stats/heroes/{slug}", f.heroSlug(hidden)))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            }
        });
    }

    @Test
    void playerPageShowsTeamsHeroesAndPositionsOfPublicGamesOnly() {
        rolledBack(f -> {
            UUID carry = f.aPlayers.get(0);
            jdbcTemplate.update("update public.profiles set bio = ? where id = ?", "  Carry for team A.  ", carry);
            perform(get("/api/public/stats/players/{id}", carry).param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.player.profileId").value(carry.toString()))
                    .andExpect(jsonPath("$.data.bio").value("Carry for team A."))
                    .andExpect(jsonPath("$.data.player.name").value(f.carryName))
                    .andExpect(jsonPath("$.data.player.nickname").doesNotExist())
                    .andExpect(jsonPath("$.data.player.steamId").doesNotExist())
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.row.games").value(3))
                    .andExpect(jsonPath("$.data.row.teamSlug").value(f.teamASlug()))
                    .andExpect(jsonPath("$.data.teams", hasSize(1)))
                    .andExpect(jsonPath("$.data.teams[0].team.id").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.teams[0].team.slug").value(f.teamASlug()))
                    .andExpect(jsonPath("$.data.teams[0].games").value(3))
                    .andExpect(jsonPath("$.data.teams[0].wins").value(2))
                    .andExpect(jsonPath("$.data.teams[0].firstPlayedAt").isNotEmpty())
                    .andExpect(jsonPath("$.data.teams[0].lastPlayedAt").isNotEmpty())
                    .andExpect(jsonPath("$.data.noTeamGames").value(0))
                    .andExpect(jsonPath("$.data.heroes", hasSize(1)))
                    .andExpect(jsonPath("$.data.heroes[0].hero.id").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.heroes[0].games").value(3))
                    .andExpect(jsonPath("$.data.heroes[0].kda").value(5.29))
                    .andExpect(jsonPath("$.data.heroes[0].avgGpm").value(500.0))
                    .andExpect(jsonPath("$.data.positions", hasSize(1)))
                    .andExpect(jsonPath("$.data.positions[0].position").value(1))
                    .andExpect(jsonPath("$.data.positions[0].games").value(2))
                    .andExpect(jsonPath("$.data.positions[0].kda").doesNotExist())
                    .andExpect(jsonPath("$.data.unassignedGames").value(1));

            // Without filters the private, draft and standalone games still do not count. A blank bio is left out.
            jdbcTemplate.update("update public.profiles set bio = ' ' where id = ?", carry);
            perform(get("/api/public/stats/players/{id}", carry))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.bio").doesNotExist())
                    .andExpect(jsonPath("$.data.row.games").value(3))
                    .andExpect(jsonPath("$.data.teams", hasSize(1)))
                    .andExpect(jsonPath("$.data.teams[0].games").value(3));

            // A profile with only a standalone game, or none at all, has no page.
            for (UUID hidden : List.of(f.standaloneOnlyProfile, UUID.randomUUID())) {
                perform(get("/api/public/stats/players/{id}", hidden))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            }
        });
    }

    @Test
    void teamPageCountsCompleteGamesAndMarksEarlierPlayers() {
        rolledBack(f -> {
            // A substitute played A's fifth slot in G1 only; G2 is A's latest complete game.
            UUID substitute = upsertProfile(UUID.randomUUID(), "player");
            jdbcTemplate.update(
                    "update public.match_players set profile_id = ? where match_game_id = ? and profile_id = ?",
                    substitute, f.g1, f.aPlayers.get(4));

            perform(get("/api/public/stats/teams/{slug}", f.teamASlug())
                    .param("tournamentId", f.publicTournament.toString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.team.id").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.team.slug").value(f.teamASlug()))
                    // The scope is A's games (G3 too); the numbers count only the complete G1 and G2.
                    .andExpect(jsonPath("$.data.scope.games").value(3))
                    .andExpect(jsonPath("$.data.scope.gamesWithDraft").value(2))
                    .andExpect(jsonPath("$.data.row.teamId").value(f.teamA.toString()))
                    .andExpect(jsonPath("$.data.row.slug").value(f.teamASlug()))
                    .andExpect(jsonPath("$.data.row.games").value(2))
                    .andExpect(jsonPath("$.data.players", hasSize(6)))
                    .andExpect(jsonPath("$.data.players[0].games").value(2))
                    .andExpect(jsonPath("$.data.players[4].player.profileId").value(f.aPlayers.get(4).toString()))
                    .andExpect(jsonPath("$.data.players[4].games").value(1))
                    .andExpect(jsonPath("$.data.players[4].inLatestLineup").value(true))
                    .andExpect(jsonPath("$.data.players[5].player.profileId").value(substitute.toString()))
                    .andExpect(jsonPath("$.data.players[5].inLatestLineup").value(false))
                    .andExpect(teamPlayer(f.aPlayers.get(0), "wins").value(1))
                    .andExpect(teamPlayer(f.aPlayers.get(0), "winRate").value(50.0))
                    .andExpect(teamPlayer(f.aPlayers.get(0), "kda").value(4.0))
                    .andExpect(teamPlayer(f.aPlayers.get(0), "mostPlayedPosition").value(1))
                    .andExpect(teamPlayer(f.aPlayers.get(1), "mostPlayedPosition").value(hasItem(nullValue())))
                    .andExpect(jsonPath("$.data.heroes", hasSize(5)))
                    .andExpect(jsonPath("$.data.heroes[0].hero.id").value(f.heroes.get(0).toString()))
                    .andExpect(jsonPath("$.data.heroes[0].games").value(2))
                    .andExpect(jsonPath("$.data.heroes[0].wins").value(1))
                    // B's heroes against A; wins and losses are A's.
                    .andExpect(jsonPath("$.data.opponentPicks", hasSize(5)))
                    .andExpect(jsonPath("$.data.opponentPicks[0].hero.id").value(f.heroes.get(5).toString()))
                    .andExpect(jsonPath("$.data.opponentPicks[0].games").value(2))
                    .andExpect(jsonPath("$.data.opponentPicks[0].wins").value(1))
                    .andExpect(jsonPath("$.data.opponentPicks[0].losses").value(1))
                    // Only B's ban in G2 was against A; A's own ban in G1 is not.
                    .andExpect(jsonPath("$.data.opponentBans", hasSize(1)))
                    .andExpect(jsonPath("$.data.opponentBans[0].hero.id").value(f.heroes.get(10).toString()))
                    .andExpect(jsonPath("$.data.opponentBans[0].bans").value(1));

            perform(get("/api/public/stats/teams/{slug}", f.teamASlug()).param("patchId", "999999"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.games").value(0))
                    .andExpect(jsonPath("$.data.row").value(nullValue()))
                    .andExpect(jsonPath("$.data.players", hasSize(0)))
                    .andExpect(jsonPath("$.data.opponentBans", hasSize(0)));

            // Team C played only in the private tournament.
            for (String hidden : List.of("stats-c-" + f.suffix(), "no-such-team-" + f.suffix())) {
                perform(get("/api/public/stats/teams/{slug}", hidden))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            }
        });
    }

    @Test
    void invalidParametersAreBadRequests() throws Exception {
        List<RequestBuilder> invalid = new ArrayList<>(List.of(
                get("/api/public/stats/heroes").param("sort", "steamId"),
                get("/api/public/stats/heroes").param("direction", "up"),
                get("/api/public/stats/heroes").param("size", "201"),
                get("/api/public/stats/heroes").param("size", "0"),
                get("/api/public/stats/heroes").param("page", "-1"),
                get("/api/public/stats/heroes").param("position", "6"),
                get("/api/public/stats/players").param("position", "0"),
                get("/api/public/stats/players").param("minGames", "-1"),
                get("/api/public/stats/players").param("patchId", "-1"),
                get("/api/public/stats/players").param("q", "x".repeat(61)),
                get("/api/public/stats/players").param("sort", "bans"),
                get("/api/public/stats/teams").param("position", "1"),
                get("/api/public/stats/teams").param("sort", "kda"),
                get("/api/public/stats/teams").param("tournamentId", "not-a-uuid"),
                get("/api/public/stats/teams")
                        .param("from", "2026-12-02T00:00:00Z")
                        .param("to", "2026-12-01T00:00:00Z"),
                get("/api/public/stats/heroes/{slug}", "Anti_Mage"),
                get("/api/public/stats/heroes/{slug}", "anti--mage"),
                get("/api/public/stats/heroes/{slug}", "axe").param("patchId", "-1"),
                get("/api/public/stats/teams/{slug}", "a".repeat(81)),
                get("/api/public/stats/teams/{slug}", "team-a").param("tournamentId", "not-a-uuid"),
                get("/api/public/stats/players/{id}", "not-a-uuid"),
                get("/api/public/stats/players/{id}", UUID.randomUUID())
                        .param("from", "2026-12-02T00:00:00Z")
                        .param("to", "2026-12-01T00:00:00Z")));
        for (RequestBuilder request : invalid) {
            perform(request).andExpect(status().isBadRequest());
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers hero(
            Fixture f, int hero, String field) {
        return jsonPath("$.data.items[?(@.heroId == '%s')].%s".formatted(f.heroes.get(hero), field));
    }

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers player(UUID profile,
            String field) {
        return jsonPath("$.data.items[?(@.profileId == '%s')].%s".formatted(profile, field));
    }

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers team(UUID team, String field) {
        return jsonPath("$.data.items[?(@.teamId == '%s')].%s".formatted(team, field));
    }

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers teamPlayer(UUID profile,
            String field) {
        return jsonPath("$.data.players[?(@.player.profileId == '%s')].%s".formatted(profile, field));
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

    // --- fixture ---------------------------------------------------------------------------------------------------

    private Fixture seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        List<UUID> heroes = new ArrayList<>();
        for (int index = 0; index <= 12; index++) {
            heroes.add(insertHero(suffix, index));
        }
        List<UUID> aPlayers = new ArrayList<>();
        List<UUID> bPlayers = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            aPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
            bPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
        }
        String carryName = "Stats Carry " + suffix;
        jdbcTemplate.update("update public.profiles set display_name = ? where id = ?", carryName, aPlayers.get(0));

        String teamAName = "Stats A " + suffix;
        UUID teamA = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'SA') returning id",
                UUID.class, teamAName, "stats-a-" + suffix);
        UUID teamB = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'SB') returning id",
                UUID.class, "Stats B " + suffix, "stats-b-" + suffix);
        UUID teamC = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'SC') returning id",
                UUID.class, "Stats C " + suffix, "stats-c-" + suffix);
        Sides aRadiant = new Sides(teamA, aPlayers, heroes.subList(0, 5), teamB, bPlayers, heroes.subList(5, 10), teamA);
        Sides bRadiant = new Sides(teamB, bPlayers, heroes.subList(5, 10), teamA, aPlayers, heroes.subList(0, 5), teamA);

        UUID publicTournament = insertTournament("stats-p-" + suffix, "finished", true);
        UUID series = insertMatch(publicTournament, teamA, teamB, "finished", teamA);

        UUID g1 = insertGame(series, 1, "finished", teamA, aRadiant, 10, 60, 2000);
        insertRows(series, g1, aRadiant, true, 10, new int[] {5, 2, 10}, new int[] {2, 5, 4});
        insertDraft(g1, aRadiant, heroes.get(10), "RADIANT");
        setPosition(g1, aPlayers.get(0), "high");
        setPosition(g1, bPlayers.get(0), "medium");

        UUID g2 = insertGame(series, 2, "finished", teamB, bRadiant, 5, 61, 3000);
        insertRows(series, g2, bRadiant, true, 10, new int[] {4, 3, 8}, new int[] {3, 4, 6});
        insertDraft(g2, bRadiant, heroes.get(10), "RADIANT");
        setPosition(g2, aPlayers.get(0), "high");

        UUID g3 = insertGame(series, 3, "finished", teamA, aRadiant, 3, 60, 1500);
        insertRows(series, g3, aRadiant, true, 9, new int[] {6, 1, 7}, new int[] {1, 6, 2});
        setPosition(g3, aPlayers.get(0), "low");

        UUID g4 = insertGame(series, 4, "cancelled", teamA, aRadiant, 2, 60, 2000);
        insertRows(series, g4, aRadiant, true, 10, new int[] {9, 9, 9}, new int[] {9, 9, 9});
        UUID g5 = insertGame(series, 5, "scheduled", null, aRadiant, 1, 60, 2000);
        insertRows(series, g5, aRadiant, null, 10, new int[] {9, 9, 9}, new int[] {9, 9, 9});

        UUID privateTournament = insertTournament("stats-x-" + suffix, "finished", false);
        UUID draftTournament = insertTournament("stats-d-" + suffix, "draft", true);
        for (UUID hidden : List.of(privateTournament, draftTournament)) {
            UUID hiddenSeries = insertMatch(hidden, teamA, teamB, "finished", teamA);
            UUID hiddenGame = insertGame(hiddenSeries, 1, "finished", teamA, aRadiant, 4, 60, 2000);
            insertRows(hiddenSeries, hiddenGame, aRadiant, true, 10, new int[] {9, 9, 9}, new int[] {9, 9, 9});
            insertDraft(hiddenGame, aRadiant, heroes.get(10), "DIRE");
            insertDraftRow(hiddenGame, 99, false, "RADIANT", heroes.get(12));
        }
        UUID privateSeries = insertMatch(privateTournament, teamC, teamB, "finished", teamC);
        Sides cRadiant = new Sides(teamC, aPlayers, heroes.subList(0, 5), teamB, bPlayers, heroes.subList(5, 10), teamA);
        UUID privateGame = insertGame(privateSeries, 2, "finished", teamC, cRadiant, 4, 60, 2000);
        insertRows(privateSeries, privateGame, cRadiant, true, 10, new int[] {9, 9, 9}, new int[] {9, 9, 9});
        insertStandaloneGame(aPlayers.get(0), heroes.get(0));
        UUID standaloneOnly = upsertProfile(UUID.randomUUID(), "player");
        insertStandaloneGame(standaloneOnly, heroes.get(0));

        return new Fixture(publicTournament, privateTournament, draftTournament, teamA, teamAName, teamB, teamC,
                aPlayers, bPlayers, heroes, carryName, suffix, standaloneOnly, g1, g2);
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
                "npc_dota_hero_stats_" + suffix + "_" + index,
                "Stats Hero %s %02d".formatted(suffix, index),
                "stats-hero-%s-%02d".formatted(suffix, index));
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
                "Stats " + slug,
                status,
                isPublic);
    }

    private UUID insertMatch(UUID tournamentId, UUID teamA, UUID teamB, String status, UUID winner) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id)
                values (?, 'Final', 1, ?::public.dotaops_match_status, 5, ?, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                status,
                teamA,
                teamB,
                winner);
    }

    private UUID insertGame(UUID matchId, int number, String status, UUID winner, Sides sides, int hoursAgo,
            int patchId, int durationSeconds) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at, patch_id)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, ?, now() - make_interval(hours => ?), ?)
                returning id
                """,
                UUID.class,
                matchId,
                number,
                status,
                randomDotaMatchId(),
                sides.radiantTeam(),
                sides.direTeam(),
                winner,
                durationSeconds,
                hoursAgo,
                patchId);
    }

    /**
     * The import and the rows: Radiant's five, then Dire's, cut to {@code rows}. Every Radiant row has the kills,
     * deaths and assists of {@code radiantKda}, every Dire row those of {@code direKda}. Team A's rows have GPM 500,
     * team B's 400.
     */
    private void insertRows(UUID matchId, UUID gameId, Sides sides, Boolean radiantWon, int rows, int[] radiantKda,
            int[] direKda) {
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
            UUID team = radiant ? sides.radiantTeam() : sides.direTeam();
            int[] kda = radiant ? radiantKda : direKda;
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                       is_winner, kills, deaths, assists, gold_per_min, xp_per_min)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 450)
                    """,
                    importId,
                    matchId,
                    gameId,
                    team,
                    (radiant ? sides.radiantPlayers() : sides.direPlayers()).get(slotIndex),
                    (radiant ? sides.radiantHeroes() : sides.direHeroes()).get(slotIndex),
                    radiant ? slotIndex : 128 + slotIndex,
                    radiant,
                    radiantWon == null ? null : radiantWon == radiant,
                    kda[0],
                    kda[1],
                    kda[2],
                    team.equals(sides.teamA()) ? 500 : 400);
        }
    }

    /** Both sides pick their five heroes; {@code banSide} bans {@code bannedHero}. */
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

    private void setPosition(UUID gameId, UUID profileId, String confidence) {
        jdbcTemplate.update(
                """
                update public.match_players set position = 1, position_confidence = ?
                where match_game_id = ? and profile_id = ?
                """,
                confidence,
                gameId,
                profileId);
    }

    /** A decided standalone game ("Import my recent matches"): no match, no team. */
    private void insertStandaloneGame(UUID profileId, UUID heroId) {
        UUID gameId = jdbcTemplate.queryForObject(
                """
                insert into public.match_games (game_number, status, dota_match_id, duration_seconds, started_at)
                values (1, 'finished', ?, 2000, now() - interval '1 hour')
                returning id
                """,
                UUID.class,
                randomDotaMatchId());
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
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run(Fixture fixture) throws Exception;
    }

    /** The teams, players and heroes on each side of a game; {@code teamA} has GPM 500 in every row, the other 400. */
    private record Sides(
            UUID radiantTeam,
            List<UUID> radiantPlayers,
            List<UUID> radiantHeroes,
            UUID direTeam,
            List<UUID> direPlayers,
            List<UUID> direHeroes,
            UUID teamA
    ) {
    }

    private record Fixture(
            UUID publicTournament,
            UUID privateTournament,
            UUID draftTournament,
            UUID teamA,
            String teamAName,
            UUID teamB,
            UUID teamC,
            List<UUID> aPlayers,
            List<UUID> bPlayers,
            List<UUID> heroes,
            String carryName,
            String suffix,
            UUID standaloneOnlyProfile,
            UUID g1,
            UUID g2
    ) {

        String teamASlug() {
            return "stats-a-" + suffix;
        }

        String heroSlug(int index) {
            return "stats-hero-%s-%02d".formatted(suffix, index);
        }
    }
}
