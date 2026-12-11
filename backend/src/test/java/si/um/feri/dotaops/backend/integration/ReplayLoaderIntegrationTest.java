package si.um.feri.dotaops.backend.integration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import si.um.feri.dotaops.backend.replay.ReplayLoader;
import si.um.feri.dotaops.backend.replay.ReplayManifest;
import si.um.feri.dotaops.backend.replay.ReplayNaming;
import si.um.feri.dotaops.backend.replay.ReplayReport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The replay loader end to end on a real database: structure, linked imports through the worker's processor with
 * payloads served by the stub source, the check against the manifest, and an idempotent rerun.
 */
@SpringBootTest(classes = {
        si.um.feri.dotaops.backend.BackendApplication.class,
        LinkedMatchImportIntegrationTest.PayloadStubConfig.class
})
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class ReplayLoaderIntegrationTest extends PostgresIntegrationTestSupport {

    private static final OffsetDateTime START = OffsetDateTime.of(2026, 8, 13, 3, 0, 0, 0, ZoneOffset.UTC);
    private static final Path CACHE = createCache();

    /** The replay reads heroes.json from the payload cache folder; this test gets its own. */
    @DynamicPropertySource
    static void cacheDir(DynamicPropertyRegistry registry) {
        registry.add("dotaops.imports.payload.cache-dir", CACHE::toString);
    }

    @Autowired
    private ReplayLoader loader;

    @Autowired
    private LinkedMatchImportIntegrationTest.StubPayloadSource payloads;

    private long league;
    private long teamOne;
    private long teamTwo;
    private List<Long> accountsOne;
    private List<Long> accountsTwo;
    private long[] games;
    private String clashingNickname;
    private int firstHero;
    private UUID organizerProfileId;

    @BeforeEach
    void setUp() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        league = random.nextLong(1_000_000L, 9_000_000L);
        teamOne = random.nextLong(100_000_000L, 9_000_000_000L);
        teamTwo = teamOne + 1;
        long firstAccount = random.nextLong(1_000_000L, 4_000_000_000L);
        accountsOne = new ArrayList<>();
        accountsTwo = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            accountsOne.add(firstAccount + i);
            accountsTwo.add(firstAccount + 5 + i);
        }

        firstHero = random.nextInt(100_000, 2_000_000_000);
        writeHeroes();
        writeConstants();
        long firstGame = random.nextLong(8_000_000_000L, 9_000_000_000_000L);
        games = new long[] {firstGame, firstGame + 1, firstGame + 2};
        organizerProfileId = upsertProfile(UUID.randomUUID(), "organizer");
        clashingNickname = jdbcTemplate.queryForObject(
                "select nickname from public.profiles where id = ?", String.class, organizerProfileId);

        // Game 1 and 2: team one wins a Bo3 2-0. Game 3: team two wins the only listed game of a second Bo3.
        payloads.put(Long.toString(games[0]), payload(games[0], teamOne, teamTwo, accountsOne, accountsTwo, true));
        payloads.put(Long.toString(games[1]), payload(games[1], teamTwo, teamOne, accountsTwo, accountsOne, false));
        payloads.put(Long.toString(games[2]), payload(games[2], teamOne, teamTwo, accountsOne, accountsTwo, false));
    }

    @Test
    void loadsTheSeasonThroughTheImportPipelineAndRerunsWithoutDuplicates() throws Exception {
        ReplayManifest manifest = ReplayManifest.parse(manifestJson());

        ReplayReport first = loader.load(manifest, List.of(league), organizerProfileId, 50, false);

        assertThat(first.gamesLinked()).isEqualTo(3);
        assertThat(first.gamesReady()).isEqualTo(3);
        assertThat(first.winnerMismatches()).isZero();
        assertThat(first.gamesWithoutHeroes()).as("heroes synced from the cache's heroes.json").isZero();
        assertThat(List.of(first.itemsSynced(), first.abilitiesSynced(), first.patchesSynced()))
                .as("catalogs synced from the cache's constants").containsExactly(1, 1, 1);
        assertThat(jdbcTemplate.queryForObject(
                "select name || '|' || cost || '|' || image_url from public.items where dota_item_id = 1", String.class))
                .isEqualTo("Blink Dagger|2250|https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/items/blink.png");
        assertThat(jdbcTemplate.queryForObject(
                "select key || '|' || is_talent from public.abilities where dota_ability_id = 5003", String.class))
                .isEqualTo("antimage_mana_break|false");
        assertThat(jdbcTemplate.queryForObject("select name from public.patches where dota_patch_id = 60", String.class))
                .isEqualTo("7.41");
        assertThat(first.clean()).as(String.join("\n", first.lines())).isTrue();
        assertThat(first.problems()).anyMatch(problem -> problem.contains("stored without a winner"));

        UUID tournamentId = ReplayNaming.id("tournament:" + league);
        assertThat(jdbcTemplate.queryForObject(
                "select status::text || '|' || (settings->>'dataset') || '|' || organizer_profile_id from public.tournaments where id = ?",
                String.class, tournamentId))
                .isEqualTo("finished|replay:test:v1|" + ReplayLoader.BOT_PROFILE_ID);
        assertThat(count("select count(*) from public.tournament_staff where tournament_id = ? and profile_id = ? and staff_role = 'organizer'",
                tournamentId, organizerProfileId)).isEqualTo(1);

        UUID decided = ReplayNaming.id("match:%d:s1".formatted(league));
        UUID incomplete = ReplayNaming.id("match:%d:s2".formatted(league));
        UUID teamOneId = ReplayNaming.id("team:" + teamOne);
        assertThat(jdbcTemplate.queryForObject(
                "select score_a || '-' || score_b || '|' || winner_team_id from public.matches where id = ?", String.class, decided))
                .isEqualTo("2-0|" + teamOneId);
        assertThat(jdbcTemplate.queryForObject(
                "select (winner_team_id is null) || '|' || (settings->>'incomplete') || '|' || status::text from public.matches where id = ?",
                String.class, incomplete))
                .isEqualTo("true|true|finished");
        assertThat(count("select count(*) from public.match_slots where match_id = ? and is_locked and source_type = 'manual'", decided))
                .isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "select bracket_section || '|' || round_number || '|' || bracket_position from public.matches where id = ?",
                String.class, incomplete))
                .as("the grand final's round 1, position 1 does not clash with the upper bracket's")
                .isEqualTo("grand_final|1|1");
        assertThat(jdbcTemplate.queryForList(
                "select slot::text || '|' || source_type::text || '|' || source_match_id from public.match_slots where match_id = ? and is_locked order by slot",
                String.class, incomplete))
                .containsExactly("team_a|winner|" + decided, "team_b|loser|" + decided);

        assertThat(count("select count(*) from public.match_games where match_id = ? and side_source = 'opendota_team' and status = 'finished'",
                decided)).isEqualTo(2);
        assertThat(count("""
                select count(*)
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                where mg.match_id in (?, ?) and mp.profile_id is not null and mp.team_id is not null
                """, decided, incomplete)).isEqualTo(30);
        assertThat(jdbcTemplate.queryForObject(
                "select metadata->>'rawRetention' from public.match_imports where dota_match_id = ?", String.class, Long.toString(games[0])))
                .isNotNull();

        assertThat(count("select count(*) from public.team_members where team_id = ? and is_active", teamOneId)).isEqualTo(5);
        assertThat(jdbcTemplate.queryForObject("select captain_profile_id from public.teams where id = ?", UUID.class, teamOneId))
                .isEqualTo(ReplayNaming.id("profile:" + accountsOne.getFirst()));
        UUID registration = ReplayNaming.id("registration:%d:%d".formatted(league, teamOne));
        assertThat(count("select count(*) from public.tournament_registration_members where registration_id = ? and is_starter and team_member_id is not null",
                registration)).isEqualTo(5);

        assertThat(nickname(accountsOne.get(1))).as("one-character handle").isEqualTo("y-" + accountsOne.get(1));
        assertThat(nickname(accountsOne.get(2))).as("clashing handle").isEqualTo(clashingNickname + "-" + accountsOne.get(2));

        long players = count("select count(*) from public.match_players where match_game_id in (select id from public.match_games where match_id in (?, ?))",
                decided, incomplete);
        long members = count("select count(*) from public.team_members where team_id in (?, ?)", teamOneId, ReplayNaming.id("team:" + teamTwo));

        ReplayReport second = loader.load(manifest, List.of(league), organizerProfileId, 50, false);

        assertThat(second.clean()).as(String.join("\n", second.lines())).isTrue();
        assertThat(second.gamesReady()).isEqualTo(3);
        assertThat(second.staleSeriesRemoved()).isZero();
        assertThat(count("select count(*) from public.matches where tournament_id = ?", tournamentId)).isEqualTo(2);
        assertThat(count("select count(*) from public.match_players where match_game_id in (select id from public.match_games where match_id in (?, ?))",
                decided, incomplete)).isEqualTo(players);
        assertThat(count("select count(*) from public.team_members where team_id in (?, ?)", teamOneId, ReplayNaming.id("team:" + teamTwo)))
                .isEqualTo(members);
        assertThat(count("select count(*) from public.match_imports where dota_match_id = ? and attempt_count = 1", Long.toString(games[0])))
                .as("a game already imported is not imported again").isEqualTo(1);

        // Both series in one round, then the first one dropped (as when the manifest joins a split series): the
        // second moves into the position the dropped one held.
        String sameRound = manifestJson()
                .replace("\"bracket_section\": \"grand_final\"", "\"bracket_section\": \"upper\"")
                .replaceAll("\"sources\": \\{\"\\d+\": \\{[^}]*}, \"\\d+\": \\{[^}]*}}", "\"sources\": {}");
        loader.load(ReplayManifest.parse(sameRound), List.of(league), organizerProfileId, 50, false);
        assertThat(jdbcTemplate.queryForObject("select bracket_position from public.matches where id = ?", Integer.class, incomplete))
                .isEqualTo(2);

        String dropped = sameRound.replaceFirst("(?s)\\{\"key\": \"s1\".*?\"games\": \\[.*?]},\\s*", "");
        ReplayReport third = loader.load(ReplayManifest.parse(dropped), List.of(league), organizerProfileId, 50, false);
        assertThat(third.staleSeriesRemoved()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "select bracket_section || '|' || round_number || '|' || bracket_position from public.matches where id = ?",
                String.class, incomplete))
                .isEqualTo("upper|1|1");
    }

    /** stages.py's groups: a group with its teams, its series in it, standings from them, and a rename on reload. */
    @Test
    void storesTheGroupsOfAGroupStage() throws Exception {
        String grouped = groupStage(manifestJson(), "Group A", "gsl");

        ReplayReport first = loader.load(ReplayManifest.parse(grouped), List.of(league), organizerProfileId, 50, false);

        assertThat(first.clean()).as(String.join("\n", first.lines())).isTrue();
        assertThat(first.groups()).isEqualTo(1);
        UUID tournamentId = ReplayNaming.id("tournament:" + league);
        UUID groupA = ReplayNaming.id("group:%d:Group A".formatted(league));
        UUID decided = ReplayNaming.id("match:%d:s1".formatted(league));
        UUID incomplete = ReplayNaming.id("match:%d:s2".formatted(league));
        assertThat(jdbcTemplate.queryForObject(
                "select name || '|' || sort_order || '|' || (settings->>'stage') || '|' || (settings->>'format') from public.tournament_groups where id = ?",
                String.class, groupA))
                .isEqualTo("Group A|1|Group stage|gsl");
        assertThat(count("select count(*) from public.tournament_group_teams where group_id = ? and registration_id is not null", groupA))
                .isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("select group_id from public.matches where id = ?", UUID.class, decided))
                .isEqualTo(groupA);
        assertThat(jdbcTemplate.queryForObject("select group_id from public.matches where id = ?", UUID.class, incomplete))
                .as("the grand final is not in the group").isNull();
        assertThat(jdbcTemplate.queryForObject(
                "select match_wins || '-' || match_losses from public.v_group_standings where group_id = ? and team_id = ?",
                String.class, groupA, ReplayNaming.id("team:" + teamOne)))
                .isEqualTo("1-0");

        ReplayReport renamed = loader.load(
                ReplayManifest.parse(groupStage(manifestJson(), "Group B", "round_robin")), List.of(league), organizerProfileId, 50, false);

        assertThat(renamed.clean()).as(String.join("\n", renamed.lines())).isTrue();
        UUID groupB = ReplayNaming.id("group:%d:Group B".formatted(league));
        assertThat(jdbcTemplate.queryForList("select id from public.tournament_groups where tournament_id = ?", UUID.class, tournamentId))
                .containsExactly(groupB);
        assertThat(jdbcTemplate.queryForObject("select group_id from public.matches where id = ?", UUID.class, decided))
                .isEqualTo(groupB);
        assertThat(count("select count(*) from public.tournament_group_teams where group_id = ?", groupB)).isEqualTo(2);

        loader.load(ReplayManifest.parse(manifestJson()), List.of(league), organizerProfileId, 50, false);

        assertThat(count("select count(*) from public.tournament_groups where tournament_id = ?", tournamentId))
                .as("a manifest without groups leaves none").isZero();
        assertThat(jdbcTemplate.queryForObject("select group_id from public.matches where id = ?", UUID.class, decided)).isNull();
    }

    /** Puts series s1 in a group stage group of both teams, as stages.py writes it. */
    private String groupStage(String manifest, String group, String format) {
        return manifest
                .replace("\"stage\": \"Main event\", \"round_number\": 1, \"round_name\": \"Upper bracket final\",",
                        "\"stage\": \"Group stage\", \"round_number\": 1, \"round_name\": \"%s, opening match\", \"group\": \"%s\","
                                .formatted(group, group))
                .replace("\"problems\": []", """
                        "groups": [{"name": "%s", "stage": "Group stage", "format": "%s", "sort_order": 1,
                                    "team_ids": [%d, %d]}],
                        "problems": []""".formatted(group, format, teamOne, teamTwo));
    }

    private void writeHeroes() {
        List<String> heroes = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            int id = firstHero + i;
            heroes.add("{\"id\": %d, \"name\": \"npc_dota_hero_replay_test_%d\", \"localized_name\": \"Replay Test %d\", \"roles\": [\"Carry\"]}"
                    .formatted(id, id, id));
        }

        try {
            Files.writeString(CACHE.resolve("heroes.json"), "[" + String.join(",", heroes) + "]");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Constants in the layout of {@code cache.py}, with the real values of one item, ability and patch, so the upsert
     * leaves a synced catalog as it is.
     */
    private void writeConstants() {
        Map<String, String> bodies = new LinkedHashMap<>();
        bodies.put("items", """
                {"blink": {"id": 1, "dname": "Blink Dagger", "cost": 2250,
                           "img": "/apps/dota2/images/dota_react/items/blink.png?t=1593393829403"}}""");
        bodies.put("item_ids", "{\"1\": \"blink\"}");
        bodies.put("abilities", """
                {"antimage_mana_break": {"dname": "Mana Break",
                                         "img": "/apps/dota2/images/dota_react/abilities/antimage_mana_break.png"}}""");
        bodies.put("ability_ids", "{\"5003\": \"antimage_mana_break\"}");
        bodies.put("patch", "[{\"name\": \"7.41\", \"date\": \"2026-03-24T00:50:59.580Z\", \"id\": 60}]");
        try {
            Path dir = Files.createDirectories(CACHE.resolve("constants"));
            List<String> index = new ArrayList<>();
            for (Map.Entry<String, String> body : bodies.entrySet()) {
                byte[] bytes = body.getValue().getBytes(StandardCharsets.UTF_8);
                Files.write(dir.resolve(body.getKey() + ".json"), bytes);
                index.add("\"%s\": {\"sha256\": \"%s\", \"bytes\": %d}".formatted(
                        body.getKey(),
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),
                        bytes.length));
            }
            Files.writeString(dir.resolve("index.json"), "{" + String.join(",", index) + "}");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Path createCache() {
        try {
            return Files.createTempDirectory("dotaops-replay-test-cache");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private String nickname(long accountId) {
        return jdbcTemplate.queryForObject(
                "select nickname from public.profiles where id = ?", String.class, ReplayNaming.id("profile:" + accountId));
    }

    private long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private String manifestJson() {
        String players = String.join(",", accountsOne.stream().map(a -> "\"%d\": \"%s\"".formatted(a, handle(a))).toList())
                + "," + String.join(",", accountsTwo.stream().map(a -> "\"%d\": \"two-%d\"".formatted(a, a)).toList());
        return """
                {
                  "season_id": "test",
                  "dataset": "replay:test:v1",
                  "events": [{
                    "league_id": %d,
                    "name": "Replay Test %d",
                    "load_order": 1,
                    "starts_at": "%s",
                    "teams": [{"opendota_team_id": %d, "name": "Replay One %d", "tag": "R1", "logo_url": null},
                              {"opendota_team_id": %d, "name": "Replay Two %d", "tag": "R2", "logo_url": null}],
                    "series": [
                      {"key": "s1", "series_id": 1, "best_of": 3, "team_ids": [%d, %d],
                       "score": {"%d": 2, "%d": 0}, "winner_team_id": %d, "draw": false,
                       "stage": "Main event", "round_number": 1, "round_name": "Upper bracket final",
                       "bracket_section": "upper", "sources": {},
                       "games": [%s, %s]},
                      {"key": "s2", "series_id": 2, "best_of": 3, "team_ids": [%d, %d],
                       "score": {"%d": 0, "%d": 1}, "winner_team_id": null, "draw": false,
                       "stage": "Main event", "round_number": 1, "round_name": "Grand final",
                       "bracket_section": "grand_final",
                       "sources": {"%d": {"type": "winner", "series": "s1"}, "%d": {"type": "loser", "series": "s1"}},
                       "games": [%s]}
                    ],
                    "rosters": {"%d": [%s], "%d": [%s]},
                    "problems": []
                  }],
                  "players": {%s},
                  "memberships": [%s]
                }
                """.formatted(
                league, league, START, teamOne, teamOne, teamTwo, teamTwo,
                teamOne, teamTwo, teamOne, teamTwo, teamOne,
                game(games[0], 1, 0, teamOne, teamTwo, true),
                game(games[1], 2, 1, teamTwo, teamOne, false),
                teamOne, teamTwo, teamOne, teamTwo,
                teamOne, teamTwo,
                game(games[2], 1, 24, teamOne, teamTwo, false),
                teamOne, roster(accountsOne, 3), teamTwo, roster(accountsTwo, 3),
                players,
                memberships());
    }

    private String handle(long accountId) {
        int index = accountsOne.indexOf(accountId);
        return switch (index) {
            case 1 -> "y";
            case 2 -> clashingNickname;
            default -> "one-" + accountId;
        };
    }

    private static String game(long matchId, int number, int hours, long radiant, long dire, boolean radiantWin) {
        return """
                {"match_id": %d, "game_number": %d, "start_time": "%s", "duration": 2100,
                 "radiant_team_id": %d, "dire_team_id": %d, "radiant_win": %s}
                """.formatted(matchId, number, START.plusHours(hours), radiant, dire, radiantWin);
    }

    private static String roster(List<Long> accounts, int games) {
        // The first account plays one more game, so it is the captain.
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < accounts.size(); i++) {
            rows.add("{\"account_id\": %d, \"games\": %d, \"role\": \"starter\"}".formatted(accounts.get(i), i == 0 ? games + 1 : games));
        }

        return String.join(",", rows);
    }

    private String memberships() {
        List<String> rows = new ArrayList<>();
        for (long account : accountsOne) {
            rows.add(membership(teamOne, account));
        }

        for (long account : accountsTwo) {
            rows.add(membership(teamTwo, account));
        }

        return String.join(",", rows);
    }

    private String membership(long team, long account) {
        return "{\"opendota_team_id\": %d, \"account_id\": %d, \"joined_at\": \"%s\", \"left_at\": null, \"events\": [%d]}"
                .formatted(team, account, START, league);
    }

    private String payload(long matchId, long radiant, long dire, List<Long> radiantAccounts, List<Long> direAccounts,
                           boolean radiantWin) {
        List<String> players = new ArrayList<>();
        for (int slot = 0; slot < 10; slot++) {
            long account = slot < 5 ? radiantAccounts.get(slot) : direAccounts.get(slot - 5);
            int playerSlot = slot < 5 ? slot : 128 + slot - 5;
            players.add("""
                    {"account_id": %d, "player_slot": %d, "hero_id": %d, "kills": 4, "deaths": 3, "assists": 7,
                     "gold_per_min": 500, "xp_per_min": 600}
                    """.formatted(account, playerSlot, firstHero + slot));
        }

        return """
                {"match_id": %d, "duration": 2100, "start_time": 1786590000, "radiant_win": %s,
                 "radiant_team_id": %d, "dire_team_id": %d, "players": [%s]}
                """.formatted(matchId, radiantWin, radiant, dire, String.join(",", players));
    }
}
