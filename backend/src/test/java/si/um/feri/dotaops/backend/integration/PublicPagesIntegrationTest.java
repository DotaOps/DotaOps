package si.um.feri.dotaops.backend.integration;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * The public team, player and series pages reached from a tournament (38. Javne strani za ekipe, igralce in tekme):
 * a registered team and its roster players have pages before their first game, rosters are public without private
 * fields, and a disbanded team has no page and no slug anywhere. Each test runs in a rolled-back transaction that the
 * requests join.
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
class PublicPagesIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String CONTACT_EMAIL = "roster-contact@example.test";
    private static final String MANUAL_NOTE = "Plays only on weekends";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void registeredTeamAndRosterPlayerHavePagesBeforeTheirFirstGame() {
        rolledBack(() -> {
            String suffix = suffix();
            UUID tournament = insertTournament("live", true);
            UUID team = insertTeam("Pages Team " + suffix, "pages-team-" + suffix);
            UUID player = upsertProfile(UUID.randomUUID(), "player");
            UUID bench = upsertProfile(UUID.randomUUID(), "player");
            String steamId = "7656119" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L);
            jdbcTemplate.update("update public.profiles set display_name = ?, steam_id = ? where id = ?",
                    "Pages Carry " + suffix, steamId, player);
            UUID manual = jdbcTemplate.queryForObject(
                    """
                    insert into public.team_manual_players (team_id, display_name, nickname, note)
                    values (?, ?, 'guest', ?)
                    returning id
                    """,
                    UUID.class, team, "Guest Player " + suffix, MANUAL_NOTE);
            UUID registration = insertRegistration(tournament, team, "approved", 2);
            insertRosterMember(registration, player, "carry", true);
            insertRosterMember(registration, bench, "support", false);
            jdbcTemplate.update(
                    """
                    insert into public.tournament_registration_members
                      (registration_id, manual_player_id, manual_display_name, manual_nickname, manual_note, is_starter)
                    values (?, ?, ?, 'guest', ?, true)
                    """,
                    registration, manual, "Guest Player " + suffix, MANUAL_NOTE);

            mockMvc.perform(get("/api/public/tournaments/{id}/teams", tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].slug").value("pages-team-" + suffix))
                    .andExpect(jsonPath("$.data[0].roster", hasSize(3)))
                    // Starters first, by role (the account-less starter has none), then the bench.
                    .andExpect(jsonPath("$.data[0].roster[0].profileId").value(player.toString()))
                    .andExpect(jsonPath("$.data[0].roster[0].name").value("Pages Carry " + suffix))
                    .andExpect(jsonPath("$.data[0].roster[0].role").value("carry"))
                    .andExpect(jsonPath("$.data[0].roster[0].starter").value(true))
                    .andExpect(jsonPath("$.data[0].roster[1].profileId").value(nullValue()))
                    .andExpect(jsonPath("$.data[0].roster[1].name").value("Guest Player " + suffix))
                    .andExpect(jsonPath("$.data[0].roster[2].profileId").value(bench.toString()))
                    .andExpect(jsonPath("$.data[0].roster[2].starter").value(false))
                    .andExpect(content().string(not(containsString(steamId))))
                    .andExpect(content().string(not(containsString(CONTACT_EMAIL))))
                    .andExpect(content().string(not(containsString(MANUAL_NOTE))));

            mockMvc.perform(get("/api/public/stats/teams/{slug}", "pages-team-" + suffix))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.team.id").value(team.toString()))
                    .andExpect(jsonPath("$.data.scope.games").value(0))
                    .andExpect(jsonPath("$.data.row").value(nullValue()))
                    .andExpect(jsonPath("$.data.players", hasSize(0)))
                    .andExpect(jsonPath("$.data.tournaments", hasSize(1)))
                    .andExpect(jsonPath("$.data.tournaments[0].id").value(tournament.toString()))
                    .andExpect(jsonPath("$.data.tournaments[0].status").value("live"))
                    .andExpect(jsonPath("$.data.tournaments[0].seedNumber").value(2));

            mockMvc.perform(get("/api/public/stats/players/{id}", player))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.player.name").value("Pages Carry " + suffix))
                    .andExpect(jsonPath("$.data.row").value(nullValue()))
                    .andExpect(jsonPath("$.data.teams", hasSize(0)))
                    .andExpect(jsonPath("$.data.tournaments", hasSize(1)))
                    .andExpect(jsonPath("$.data.tournaments[0].id").value(tournament.toString()))
                    .andExpect(jsonPath("$.data.tournaments[0].team.slug").value("pages-team-" + suffix))
                    .andExpect(jsonPath("$.data.tournaments[0].role").value("carry"))
                    .andExpect(content().string(not(containsString(steamId))));
        });
    }

    @Test
    void pendingAndPrivateRegistrationsGiveNoPage() {
        rolledBack(() -> {
            String suffix = suffix();
            UUID pendingTeam = insertTeam("Pending Team " + suffix, "pending-team-" + suffix);
            UUID privateTeam = insertTeam("Private Team " + suffix, "private-team-" + suffix);
            UUID pendingPlayer = upsertProfile(UUID.randomUUID(), "player");
            UUID privatePlayer = upsertProfile(UUID.randomUUID(), "player");
            UUID draftPlayer = upsertProfile(UUID.randomUUID(), "player");

            UUID pending = insertRegistration(insertTournament("registration", true), pendingTeam, "pending", null);
            insertRosterMember(pending, pendingPlayer, "carry", true);
            UUID privateTournament = insertTournament("live", false);
            UUID hidden = insertRegistration(privateTournament, privateTeam, "approved", 1);
            insertRosterMember(hidden, privatePlayer, "carry", true);
            UUID draft = insertRegistration(insertTournament("draft", true), privateTeam, "approved", 1);
            insertRosterMember(draft, draftPlayer, "mid", true);

            mockMvc.perform(get("/api/public/stats/teams/{slug}", "pending-team-" + suffix))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/public/stats/teams/{slug}", "private-team-" + suffix))
                    .andExpect(status().isNotFound());
            for (UUID player : new UUID[] {pendingPlayer, privatePlayer, draftPlayer}) {
                mockMvc.perform(get("/api/public/stats/players/{id}", player)).andExpect(status().isNotFound());
            }
            mockMvc.perform(get("/api/public/tournaments/{id}/teams", privateTournament))
                    .andExpect(status().isNotFound());
        });
    }

    @Test
    void disbandedTeamHasNoPageAndNoSlug() {
        rolledBack(() -> {
            String suffix = suffix();
            UUID tournament = insertTournament("live", true);
            UUID gone = insertTeam("Gone Team " + suffix, "gone-team-" + suffix);
            UUID active = insertTeam("Active Team " + suffix, "active-team-" + suffix);
            UUID player = upsertProfile(UUID.randomUUID(), "player");
            UUID goneRegistration = insertRegistration(tournament, gone, "approved", 1);
            insertRosterMember(goneRegistration, player, "mid", true);
            insertRegistration(tournament, active, "approved", 2);
            UUID series = jdbcTemplate.queryForObject(
                    """
                    insert into public.matches
                      (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id,
                       score_a, score_b)
                    values (?, 'Final', 1, 'finished', 1, ?, ?, ?, 1, 0)
                    returning id
                    """,
                    UUID.class, tournament, gone, active, gone);
            jdbcTemplate.update("update public.teams set disbanded_at = now() where id = ?", gone);

            mockMvc.perform(get("/api/public/stats/teams/{slug}", "gone-team-" + suffix))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/public/stats/teams/{slug}", "active-team-" + suffix))
                    .andExpect(status().isOk());

            // The disbanded team stays in the tournament by name, without a slug to link.
            mockMvc.perform(get("/api/public/tournaments/{id}/teams", tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].id").value(gone.toString()))
                    .andExpect(jsonPath("$.data[0].name").value("Gone Team " + suffix))
                    .andExpect(jsonPath("$.data[0].slug").value(nullValue()))
                    .andExpect(jsonPath("$.data[1].slug").value("active-team-" + suffix));
            mockMvc.perform(get("/api/public/tournaments/{id}/matches", tournament))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].teamA.name").value("Gone Team " + suffix))
                    .andExpect(jsonPath("$.data[0].teamA.slug").value(nullValue()))
                    .andExpect(jsonPath("$.data[0].winnerTeam.slug").value(nullValue()))
                    .andExpect(jsonPath("$.data[0].teamB.slug").value("active-team-" + suffix));
            mockMvc.perform(get("/api/public/matches/{id}/analytics", series))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.series.teamA.slug").value(nullValue()))
                    .andExpect(jsonPath("$.data.series.teamB.slug").value("active-team-" + suffix));

            // The roster player keeps a page; the team on it has no slug.
            mockMvc.perform(get("/api/public/stats/players/{id}", player))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.tournaments[0].team.name").value("Gone Team " + suffix))
                    .andExpect(jsonPath("$.data.tournaments[0].team.slug").value(nullValue()));
        });
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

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

    private static String suffix() {
        return Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, 'PG') returning id",
                UUID.class, name, slug);
    }

    private UUID insertTournament(String status, boolean isPublic) {
        String slug = "pages-" + UUID.randomUUID();
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, ?::public.dotaops_tournament_status, 'single_elimination', now() - interval '2 days', ?, 8)
                returning id
                """,
                UUID.class, slug, "Pages " + slug, status, isPublic);
    }

    private UUID insertRegistration(UUID tournament, UUID team, String status, Integer seed) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, status, seed_number, contact_email)
                values (?, ?, ?::public.dotaops_registration_status, ?, ?)
                returning id
                """,
                UUID.class, tournament, team, status, seed, CONTACT_EMAIL);
    }

    private void insertRosterMember(UUID registration, UUID profile, String role, boolean starter) {
        jdbcTemplate.update(
                """
                insert into public.tournament_registration_members (registration_id, profile_id, member_role, is_starter)
                values (?, ?, ?::public.dotaops_team_member_role, ?)
                """,
                registration, profile, role, starter);
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run() throws Exception;
    }
}
