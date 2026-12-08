package si.um.feri.dotaops.backend.integration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 29. Uvedi analytics query budget in odpravi N+1 (#168): every endpoint in {@code query-budget.json} runs at most its
 * budget of SQL statements, and the same number whether the data is small or ten times larger.
 *
 * <p>The fixture at scale {@code k}: two teams of five, ten heroes, and {@code k} public finished tournaments. Both teams
 * are approved in each. The first tournament has a group with both teams and {@code k} matches; every other tournament
 * has one. Every match has two games with ten player rows, a draft and an import. So the tournament list grows with
 * {@code k}, the first tournament's pages grow with {@code k} matches, and the players', teams' and heroes' statistics
 * grow with {@code 4k - 2} games. Each scale is seeded in its own rolled-back transaction that the requests join.
 *
 * <p>The counts, times and, for an endpoint over budget or growing, its statements are written to
 * {@code target/query-budget-report.json}.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(QueryCounter.Config.class)
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        // The load test: the production pool size, a short wait for a connection so a starved pool fails fast, and
        // no public rate limit, since every request comes from one address.
        "spring.datasource.hikari.maximum-pool-size=10",
        "spring.datasource.hikari.connection-timeout=5000",
        "dotaops.public-api.requests-per-minute=1000000"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QueryBudgetIntegrationTest extends PostgresIntegrationTestSupport {

    private static final int SMALL = 8;
    private static final int LARGE = 80;
    /**
     * Statements that run inside some request but are not its work, so they are not counted: the rate limiter
     * deletes expired counters on every 500th public call ({@code PostgresRateLimitCounterStore}).
     */
    private static final java.util.regex.Pattern HOUSEKEEPING =
            java.util.regex.Pattern.compile("^\\s*delete from private\\.rate_limit_counters where expires_at");
    private static final int LOAD_CLIENTS = 32;
    private static final int LOAD_ROUNDS = 3;
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Autowired
    private MockMvc mockMvc;

    private Map<String, Result> small;
    private Map<String, Result> large;

    @Test
    void everyEndpointStaysWithinItsBudgetAndDoesNotGrowWithTheData() throws IOException {
        List<Budget> budgets = budgets();
        measureBothScales(budgets);

        List<String> problems = new ArrayList<>();
        for (Budget budget : budgets) {
            Result atSmall = small.get(budget.path());
            Result atLarge = large.get(budget.path());
            for (Result result : List.of(atSmall, atLarge)) {
                if (result.status() != 200) {
                    problems.add("%s answered %d at scale %d: %s".formatted(
                            budget.path(), result.status(), result.scale(), result.body()));
                }
                if (result.statements().size() > budget.max()) {
                    problems.add("%s ran %d statements at scale %d; its budget is %d".formatted(
                            budget.path(), result.statements().size(), result.scale(), budget.max()));
                }
            }
            if (budget.grows() == null && atLarge.statements().size() != atSmall.statements().size()) {
                problems.add("%s ran %d statements at scale %d but %d at scale %d (N+1?)".formatted(
                        budget.path(), atSmall.statements().size(), SMALL, atLarge.statements().size(), LARGE));
            }
        }
        writeReport(budgets);

        assertThat(problems).as("query budget, see target/query-budget-report.json").isEmpty();
    }

    @Test
    void theTournamentListRunsTheSameStatementsFor8And80Tournaments() throws IOException {
        measureBothScales(budgets());
        String list = "/api/public/tournaments?size=100";

        assertThat(small.get(list).statements()).hasSameSizeAs(large.get(list).statements());
        assertThat(JSON.readTree(large.get(list).body()).path("data").path("page").path("totalElements").asInt())
                .as("the large fixture's tournaments are all listed")
                .isGreaterThanOrEqualTo(LARGE);
    }

    /**
     * The agreed load test: {@value #LOAD_CLIENTS} clients at once, each calling every endpoint of the budget
     * {@value #LOAD_ROUNDS} times, against a pool of ten connections that gives up after five seconds. A pool
     * timeout would surface as a 500. The fixture at scale 8 is committed here, since other threads cannot see a
     * rolled-back transaction; like the other integration tests' committed rows it stays in the test database.
     */
    @Test
    void concurrentClientsGetNoPoolTimeout() throws Exception {
        List<Budget> budgets = budgets();
        Fixture fixture = asBackend(() -> seed(SMALL));
        java.util.concurrent.ExecutorService clients = java.util.concurrent.Executors.newFixedThreadPool(LOAD_CLIENTS);
        Map<String, Integer> failures = new java.util.concurrent.ConcurrentHashMap<>();
        List<Long> millis = java.util.Collections.synchronizedList(new ArrayList<>());
        long started = System.nanoTime();
        try {
            List<java.util.concurrent.Future<?>> running = new ArrayList<>();
            for (int client = 0; client < LOAD_CLIENTS; client++) {
                int offset = client;
                running.add(clients.submit(() -> {
                    for (int call = 0; call < budgets.size() * LOAD_ROUNDS; call++) {
                        Budget budget = budgets.get((offset + call) % budgets.size());
                        long callStarted = System.nanoTime();
                        int status = perform(budget, fixture).getStatus();
                        millis.add((System.nanoTime() - callStarted) / 1_000_000L);
                        if (status != 200) {
                            failures.merge(budget.path() + " -> " + status, 1, Integer::sum);
                        }
                    }
                    return null;
                }));
            }
            for (java.util.concurrent.Future<?> client : running) {
                client.get(5, java.util.concurrent.TimeUnit.MINUTES);
            }
        } finally {
            clients.shutdownNow();
        }
        long totalMillis = (System.nanoTime() - started) / 1_000_000L;

        List<Long> sorted = millis.stream().sorted().toList();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("clients", LOAD_CLIENTS);
        report.put("requests", sorted.size());
        report.put("totalMillis", totalMillis);
        report.put("p50Millis", sorted.get(sorted.size() / 2));
        report.put("p95Millis", sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1));
        report.put("maxMillis", sorted.get(sorted.size() - 1));
        report.put("failures", failures);
        Path file = Path.of("target", "query-budget-load.json");
        Files.createDirectories(file.getParent());
        JSON.writeValue(file.toFile(), report);

        assertThat(failures).as("non-200 answers under load, see target/query-budget-load.json").isEmpty();
        assertThat(sorted).hasSize(LOAD_CLIENTS * budgets.size() * LOAD_ROUNDS);
    }

    // --- measuring -------------------------------------------------------------------------------------------------

    private void measureBothScales(List<Budget> budgets) {
        if (small == null) {
            small = measureAt(SMALL, budgets);
            large = measureAt(LARGE, budgets);
        }
    }

    private Map<String, Result> measureAt(int scale, List<Budget> budgets) {
        return inRolledBackTransaction(() -> {
            // A plan gone wrong fails the test instead of hanging it.
            jdbcTemplate.execute("set local statement_timeout = '60s'");
            Fixture fixture = seed(scale);
            Map<String, Result> results = new LinkedHashMap<>();
            for (Budget budget : budgets) {
                results.put(budget.path(), call(budget, fixture, scale));
            }
            return results;
        });
    }

    private Result call(Budget budget, Fixture fixture, int scale) {
        QueryCounter.Measured<MockHttpServletResponse> measured = QueryCounter.measure(() -> perform(budget, fixture));
        String body;
        try {
            body = measured.result().getContentAsString();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        String explain = System.getProperty("query-budget.explain");
        if (explain != null && !explain.isBlank() && budget.path().contains(explain)) {
            explain(budget, scale, measured.recording());
        }
        List<String> statements = measured.recording().statements().stream()
                .filter(sql -> !HOUSEKEEPING.matcher(sql).find())
                .toList();
        return new Result(scale, measured.result().getStatus(), body, statements,
                measured.recording().databaseMillis(), measured.elapsedMillis());
    }

    /**
     * With {@code -Dquery-budget.explain=<part of a path>}, runs {@code explain (analyze, buffers)} on every select of
     * the matching endpoints in the same transaction and writes the plans to {@code target/query-budget-explain/}: the
     * before and after of an index or query change (#168).
     */
    private void explain(Budget budget, int scale, QueryCounter.Recording recording) {
        StringBuilder plans = new StringBuilder();
        for (QueryCounter.Executed executed : recording.executed()) {
            String sql = executed.sql().strip();
            String head = sql.toLowerCase(java.util.Locale.ROOT);
            if (!head.startsWith("select") && !head.startsWith("with")) {
                continue;
            }
            plans.append(sql).append("\n\n");
            jdbcTemplate.query("explain (analyze, buffers) " + sql,
                    (java.sql.ResultSet row) -> {
                        plans.append(row.getString(1)).append('\n');
                    },
                    executed.parameters().toArray());
            plans.append("\n----\n\n");
        }
        Path file = Path.of("target", "query-budget-explain",
                scale + "-" + budget.path().replaceAll("[^A-Za-z0-9]+", "_") + ".txt");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, plans);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private MockHttpServletResponse perform(Budget budget, Fixture fixture) {
        MockHttpServletRequestBuilder request = get(fixture.resolve(budget.path()));
        UUID authUser = switch (budget.auth()) {
            case "anonymous" -> null;
            case "player" -> fixture.playerAuth();
            case "admin" -> fixture.adminAuth();
            default -> throw new IllegalArgumentException("Unknown auth in query-budget.json: " + budget.auth());
        };
        if (authUser != null) {
            request.header("Authorization", "Bearer " + token(authUser));
        }
        try {
            return mockMvc.perform(request).andReturn().getResponse();
        } catch (Exception exception) {
            throw new IllegalStateException(budget.path(), exception);
        }
    }

    private static String token(UUID authUser) {
        try {
            return SupabaseJwtTestSupport.token(authUser, Instant.now());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static List<Budget> budgets() throws IOException {
        try (InputStream input = QueryBudgetIntegrationTest.class.getResourceAsStream("/query-budget.json")) {
            JsonNode root = JSON.readTree(input);
            List<Budget> budgets = new ArrayList<>();
            for (JsonNode endpoint : root.path("endpoints")) {
                budgets.add(new Budget(
                        endpoint.path("path").asText(),
                        endpoint.path("auth").asText(),
                        endpoint.path("max").asInt(),
                        endpoint.hasNonNull("grows") ? endpoint.path("grows").asText() : null));
            }
            return budgets;
        }
    }

    private void writeReport(List<Budget> budgets) throws IOException {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Budget budget : budgets) {
            Result atSmall = small.get(budget.path());
            Result atLarge = large.get(budget.path());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("path", budget.path());
            row.put("max", budget.max());
            row.put("statements" + SMALL, atSmall.statements().size());
            row.put("statements" + LARGE, atLarge.statements().size());
            row.put("dbMillis" + SMALL, atSmall.databaseMillis());
            row.put("dbMillis" + LARGE, atLarge.databaseMillis());
            row.put("requestMillis" + LARGE, atLarge.elapsedMillis());
            if (Math.max(atSmall.statements().size(), atLarge.statements().size()) > budget.max()
                    || atLarge.statements().size() != atSmall.statements().size()) {
                row.put("statementsAtSmall", summarize(atSmall.statements()));
                row.put("statementsAtLarge", summarize(atLarge.statements()));
            }
            rows.add(row);
        }
        Path report = Path.of("target", "query-budget-report.json");
        Files.createDirectories(report.getParent());
        JSON.writeValue(report.toFile(), rows);
    }

    /** The distinct statements with how often each ran, most frequent first. */
    private static Map<String, Long> summarize(List<String> statements) {
        return statements.stream()
                .map(sql -> sql.replaceAll("\\s+", " ").trim())
                .map(sql -> sql.length() > 240 ? sql.substring(0, 240) + "..." : sql)
                .collect(Collectors.groupingBy(sql -> sql, LinkedHashMap::new, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    // --- fixture ---------------------------------------------------------------------------------------------------

    private Fixture seed(int scale) {
        String suffix = uniqueSuffix();
        List<UUID> heroes = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            heroes.add(jdbcTemplate.queryForObject(
                    """
                    insert into public.heroes (dota_hero_id, name, localized_name, slug, roles)
                    values (?, ?, ?, ?, '{}')
                    returning id
                    """,
                    UUID.class,
                    ThreadLocalRandom.current().nextInt(100_000, 1_000_000_000),
                    "npc_dota_hero_budget_" + suffix + "_" + index,
                    "Budget Hero " + suffix + " " + index,
                    "budget-hero-" + suffix + "-" + index));
        }

        UUID playerAuth = UUID.randomUUID();
        UUID adminAuth = UUID.randomUUID();
        upsertProfile(adminAuth, "admin");
        List<UUID> players = new ArrayList<>();
        players.add(upsertProfile(playerAuth, "player"));
        for (int index = 1; index < 10; index++) {
            players.add(upsertProfile(UUID.randomUUID(), "player"));
        }

        String teamSlug = "budget-a-" + suffix;
        UUID teamA = insertTeam("Budget A " + suffix, teamSlug, "BA");
        UUID teamB = insertTeam("Budget B " + suffix, "budget-b-" + suffix, "BB");
        for (int index = 0; index < 10; index++) {
            jdbcTemplate.update("insert into public.team_members (team_id, profile_id) values (?, ?)",
                    index < 5 ? teamA : teamB, players.get(index));
        }
        jdbcTemplate.update("update public.teams set captain_profile_id = ? where id = ?", players.get(0), teamA);
        Sides sides = new Sides(teamA, teamB, players, heroes);

        UUID firstTournament = null;
        String firstSlug = null;
        UUID group = null;
        UUID firstMatch = null;
        String dotaMatchId = null;
        for (int index = 0; index < scale; index++) {
            String slug = "budget-" + suffix + "-" + index;
            UUID tournament = insertTournament(slug, "Budget " + suffix + " " + index);
            UUID registrationA = insertRegistration(tournament, teamA, 1);
            UUID registrationB = insertRegistration(tournament, teamB, 2);
            UUID tournamentGroup = null;
            if (index == 0) {
                tournamentGroup = jdbcTemplate.queryForObject(
                        "insert into public.tournament_groups (tournament_id, name, sort_order) values (?, 'Group A', 1) returning id",
                        UUID.class, tournament);
                insertGroupTeam(tournamentGroup, teamA, registrationA, 1);
                insertGroupTeam(tournamentGroup, teamB, registrationB, 2);
                firstTournament = tournament;
                firstSlug = slug;
                group = tournamentGroup;
            }
            int matches = index == 0 ? scale : 1;
            for (int round = 1; round <= matches; round++) {
                UUID match = insertMatch(tournament, tournamentGroup, round, sides);
                String gameId = insertGame(match, 1, sides);
                insertGame(match, 2, sides);
                if (firstMatch == null) {
                    firstMatch = match;
                    dotaMatchId = gameId;
                }
            }
        }

        // Autovacuum never sees uncommitted rows, so without this the planner takes the fixture's tables for nearly
        // empty ones; before #168 the public team page then ran for ten minutes. A database that has run for a while
        // has statistics, so the budget is measured with them.
        jdbcTemplate.execute("analyze public.match_players, public.match_games, public.matches, "
                + "public.tournaments, public.tournament_registrations, public.match_game_draft, public.heroes, "
                + "public.profiles, public.teams, public.team_members, public.match_imports");

        return new Fixture(firstTournament, firstSlug, group, firstMatch, dotaMatchId, teamA, teamSlug, teamB,
                heroes.get(0), "budget-hero-" + suffix + "-0", players.get(0), players.get(5), playerAuth, adminAuth);
    }

    private UUID insertTeam(String name, String slug, String tag) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, tag) values (?, ?, ?) returning id",
                UUID.class, name, slug, tag);
    }

    private UUID insertTournament(String slug, String title) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams, published_at)
                values (?, ?, 'finished', 'groups_playoff', now() - interval '10 days', true, 8, now() - interval '20 days')
                returning id
                """,
                UUID.class, slug, title);
    }

    private UUID insertRegistration(UUID tournament, UUID team, int seed) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, status, seed_number)
                values (?, ?, 'approved', ?)
                returning id
                """,
                UUID.class, tournament, team, seed);
    }

    private void insertGroupTeam(UUID group, UUID team, UUID registration, int seed) {
        jdbcTemplate.update(
                "insert into public.tournament_group_teams (group_id, team_id, registration_id, seed_number) values (?, ?, ?, ?)",
                group, team, registration, seed);
    }

    private UUID insertMatch(UUID tournament, UUID group, int round, Sides sides) {
        UUID match = jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, group_id, stage_name, round_name, round_number, bracket_position, status, best_of,
                   team_a_id, team_b_id, score_a, score_b, winner_team_id, scheduled_at, started_at, finished_at)
                values (?, ?, 'main', ?, ?, 1, 'finished', 3, ?, ?, 2, 0, ?,
                        now() - make_interval(hours => ?), now() - make_interval(hours => ?),
                        now() - make_interval(hours => ?) + interval '90 minutes')
                returning id
                """,
                UUID.class, tournament, group, "Round " + round, round, sides.teamA(), sides.teamB(), sides.teamA(),
                24 + round, 24 + round, 24 + round);
        jdbcTemplate.update(
                """
                insert into public.match_slots (match_id, slot, source_type, team_id, display_label)
                values (?, 'team_a', 'manual', ?, 'A'), (?, 'team_b', 'manual', ?, 'B')
                """,
                match, sides.teamA(), match, sides.teamB());
        return match;
    }

    /** One finished game that team A wins on Radiant, with its import, ten player rows and ten picks. */
    private String insertGame(UUID match, int number, Sides sides) {
        String dotaMatchId = Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
        UUID game = jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at, finished_at, patch_id)
                values (?, ?, 'finished', ?, ?, ?, ?, 2400, now() - interval '30 hours', now() - interval '29 hours', 60)
                returning id
                """,
                UUID.class, match, number, dotaMatchId, sides.teamA(), sides.teamB(), sides.teamA());
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                values (?, ?, ?, 'ready')
                returning id
                """,
                UUID.class, match, game, dotaMatchId);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                   is_winner, kills, deaths, assists, gold_per_min, xp_per_min, last_hits, hero_damage)
                select ?, ?, ?, case when i < 5 then ?::uuid else ?::uuid end,
                       (?::uuid[])[i + 1], (?::uuid[])[i + 1],
                       case when i < 5 then i else 128 + i - 5 end, i < 5, i < 5,
                       5 + i, 3, 7, 500 - i, 450, 150, 12000
                from generate_series(0, 9) as i
                """,
                importId, match, game, sides.teamA(), sides.teamB(), sides.playerArray(), sides.heroArray());
        jdbcTemplate.update(
                """
                insert into public.match_game_draft (match_game_id, draft_order, is_pick, team_side, dota_hero_id, hero_id)
                select ?, i, true, case when i < 5 then 'RADIANT' else 'DIRE' end, h.dota_hero_id, h.id
                from generate_series(0, 9) as i
                join public.heroes h on h.id = (?::uuid[])[i + 1]
                """,
                game, sides.heroArray());
        return dotaMatchId;
    }

    private record Sides(UUID teamA, UUID teamB, List<UUID> players, List<UUID> heroes) {

        String playerArray() {
            return array(players);
        }

        String heroArray() {
            return array(heroes);
        }

        private static String array(List<UUID> ids) {
            return ids.stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}"));
        }
    }

    private record Fixture(
            UUID tournament,
            String tournamentSlug,
            UUID group,
            UUID match,
            String dotaMatchId,
            UUID team,
            String teamSlug,
            UUID otherTeam,
            UUID hero,
            String heroSlug,
            UUID profile,
            UUID otherProfile,
            UUID playerAuth,
            UUID adminAuth
    ) {

        String resolve(String path) {
            return path
                    .replace("{tournamentSlug}", tournamentSlug)
                    .replace("{tournament}", tournament.toString())
                    .replace("{group}", group.toString())
                    .replace("{match}", match.toString())
                    .replace("{dotaMatchId}", dotaMatchId)
                    .replace("{teamSlug}", teamSlug)
                    .replace("{otherTeam}", otherTeam.toString())
                    .replace("{team}", team.toString())
                    .replace("{heroSlug}", heroSlug)
                    .replace("{hero}", hero.toString())
                    .replace("{otherProfile}", otherProfile.toString())
                    .replace("{profile}", profile.toString());
        }
    }

    private record Budget(String path, String auth, int max, String grows) {
    }

    private record Result(int scale, int status, String body, List<String> statements, long databaseMillis,
            long elapsedMillis) {
    }
}
