package si.um.feri.dotaops.backend.opendota.service;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real OpenDota payloads from the 2026 replay season, committed as a miniature raw cache (same layout and index as
 * {@code replay-cache/}, see {@code tools/replay/README.md}). {@code cases.json} says why each game was chosen. Every
 * game must pass the cache's checksum check and normalize into a complete ten-player game.
 */
class ReplayFixtureCacheTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Path FIXTURES = fixtureDir();

    private final CachedMatchPayloadSource source = new CachedMatchPayloadSource(FIXTURES, client());
    private final OpenDotaMatchNormalizationService normalizer = new OpenDotaMatchNormalizationService(OBJECT_MAPPER);

    static Stream<Long> fixtureMatchIds() throws Exception {
        JsonNode cases = OBJECT_MAPPER.readTree(FIXTURES.resolve("cases.json").toFile());
        List<Long> ids = new ArrayList<>();
        cases.fieldNames().forEachRemaining(id -> ids.add(Long.parseLong(id)));
        return ids.stream();
    }

    @Test
    void fixtureSetCoversFiveToTenGames() throws Exception {
        assertThat(fixtureMatchIds().count()).isBetween(5L, 10L);
    }

    @ParameterizedTest
    @MethodSource("fixtureMatchIds")
    void cachedFixtureIsVerifiedAndParsed(long matchId) {
        FetchedMatchPayload fetched = source.fetch(matchId);

        assertThat(fetched.provenance().source()).isEqualTo("cache");
        assertThat(fetched.provenance().cacheKey()).isEqualTo("matches/" + matchId + ".json.gz");
        assertThat(fetched.provenance().sha256()).hasSize(64);
        assertThat(fetched.provenance().payloadVersion()).as("parsed by OpenDota").isNotNull();
        assertThat(fetched.match().matchId()).isEqualTo(matchId);
        assertThat(fetched.match().radiantTeamId()).isNotNull();
        assertThat(fetched.match().direTeamId()).isNotNull().isNotEqualTo(fetched.match().radiantTeamId());
    }

    @ParameterizedTest
    @MethodSource("fixtureMatchIds")
    void fixtureNormalizesIntoACompleteTenPlayerGame(long matchId) throws Exception {
        FetchedMatchPayload fetched = source.fetch(matchId);
        NormalizedMatchImport normalized = normalizer.normalize(Long.toString(matchId), fetched.match());

        var game = normalized.matchGame();
        assertThat(game.dotaMatchId()).isEqualTo(Long.toString(matchId));
        assertThat(game.durationSeconds()).isPositive();
        assertThat(game.finishedAt()).isEqualTo(game.startedAt().plusSeconds(game.durationSeconds()));
        assertThat(game.winnerSide()).isEqualTo(Boolean.TRUE.equals(game.radiantWin()) ? "RADIANT" : "DIRE");

        List<MatchPlayerImport> players = normalized.players();
        assertThat(players).hasSize(10);
        assertThat(players).filteredOn(player -> "RADIANT".equals(player.teamSide())).hasSize(5);
        assertThat(players).filteredOn(player -> "DIRE".equals(player.teamSide())).hasSize(5);
        assertThat(players).allSatisfy(player -> {
            assertThat(player.dotaAccountId()).as("pro players are never anonymous").isNotNull();
            assertThat(player.dotaHeroId()).isNotNull();
            assertThat(player.winner()).isEqualTo(game.winnerSide().equals(player.teamSide()));
            assertThat(player.durationSeconds()).isEqualTo(game.durationSeconds());
        });
        assertThat(new HashSet<>(players.stream().map(MatchPlayerImport::dotaHeroId).toList()))
                .as("captains mode: ten different heroes")
                .hasSize(10);
        assertThat(new HashSet<>(players.stream().map(MatchPlayerImport::dotaAccountId).toList())).hasSize(10);
    }

    @ParameterizedTest
    @MethodSource("fixtureMatchIds")
    void stubRetentionKeepsNoRawPlayerData(long matchId) throws Exception {
        FetchedMatchPayload fetched = source.fetch(matchId);
        NormalizedMatchImport normalized = normalizer.normalize(Long.toString(matchId), fetched.match());

        NormalizedMatchImport stubbed = new RawRetentionPolicy(true).apply(normalized, fetched.provenance());

        assertThat(stubbed.matchGame().rawResponse())
                .contains(fetched.provenance().sha256())
                .hasSizeLessThan(1_000);
        assertThat(stubbed.players()).allSatisfy(player -> assertThat(player.rawPlayer())
                .contains("\"rawRetention\":\"stub\"")
                .doesNotContain("\"hero_damage\""));
        assertThat(stubbed.players())
                .extracting(MatchPlayerImport::kills)
                .containsExactlyElementsOf(normalized.players().stream().map(MatchPlayerImport::kills).toList());
    }

    private static Path fixtureDir() {
        try {
            return Path.of(Objects.requireNonNull(
                    ReplayFixtureCacheTest.class.getResource("/opendota/replay-fixtures")).toURI());
        } catch (URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static OpenDotaClient client() {
        return new OpenDotaClient(
                new OpenDotaProperties("https://api.opendota.com/api", ""),
                new IntegrationHttpProperties(
                        null,
                        new IntegrationHttpProperties.Client(
                                Duration.ofSeconds(2),
                                Duration.ofSeconds(5),
                                new IntegrationHttpProperties.Retry(1, Duration.ZERO))),
                RestClient.builder(),
                duration -> { });
    }
}
