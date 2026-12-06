package si.um.feri.dotaops.backend.opendota.service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CachedMatchPayloadSourceTest {

    private static final String BODY = """
            {"match_id": 8123456789, "duration": 2400, "radiant_win": false, "version": 22,
             "radiant_team_id": 15, "dire_team_id": 39,
             "players": [{"account_id": 111, "player_slot": 0, "hero_id": 1, "kills": 4, "deaths": 1, "assists": 9}]}
            """;

    @TempDir
    Path cacheDir;

    @Test
    void readsAVerifiedPayloadThroughTheSharedParser() throws IOException {
        writeGame(8123456789L, BODY);
        writeIndexLine(8123456789L, CachedMatchPayloadSource.sha256(BODY.getBytes(StandardCharsets.UTF_8)));

        FetchedMatchPayload fetched = source().fetch(8123456789L);

        assertThat(fetched.match().radiantTeamId()).isEqualTo(15L);
        assertThat(fetched.match().players()).hasSize(1);
        assertThat(fetched.provenance().source()).isEqualTo("cache");
        assertThat(fetched.provenance().cacheKey()).isEqualTo("matches/8123456789.json.gz");
        assertThat(fetched.provenance().payloadVersion()).isEqualTo(22);
        assertThat(fetched.provenance().fetchedAt()).isNotNull();
    }

    @Test
    void theLastIndexLinePerGameWins() throws IOException {
        writeGame(8123456789L, BODY);
        writeIndexLine(8123456789L, "0".repeat(64));
        writeIndexLine(8123456789L, CachedMatchPayloadSource.sha256(BODY.getBytes(StandardCharsets.UTF_8)));

        assertThat(source().fetch(8123456789L).provenance().sha256()).isNotEqualTo("0".repeat(64));
    }

    @Test
    void aChangedFileIsRejectedByItsChecksum() throws IOException {
        writeGame(8123456789L, BODY.replace("\"kills\": 4", "\"kills\": 40"));
        writeIndexLine(8123456789L, CachedMatchPayloadSource.sha256(BODY.getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> source().fetch(8123456789L))
                .isInstanceOf(OpenDotaClientException.class)
                .extracting(exception -> ((OpenDotaClientException) exception).errorCode())
                .isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE);
    }

    @Test
    void aMissingGameIsNotFoundAndAnUnindexedGameIsInvalid() throws IOException {
        writeIndexLine(1L, "0".repeat(64));
        assertThatThrownBy(() -> source().fetch(8123456789L))
                .extracting(exception -> ((OpenDotaClientException) exception).errorCode())
                .isEqualTo(OpenDotaErrorCode.MATCH_NOT_FOUND);

        writeGame(8123456789L, BODY);
        assertThatThrownBy(() -> source().fetch(8123456789L))
                .extracting(exception -> ((OpenDotaClientException) exception).errorCode())
                .isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE);
    }

    private CachedMatchPayloadSource source() {
        OpenDotaClient client = new OpenDotaClient(
                new OpenDotaProperties("https://api.opendota.com/api", ""),
                new IntegrationHttpProperties(
                        null,
                        new IntegrationHttpProperties.Client(
                                Duration.ofSeconds(2),
                                Duration.ofSeconds(5),
                                new IntegrationHttpProperties.Retry(1, Duration.ZERO))),
                RestClient.builder(),
                duration -> { });
        return new CachedMatchPayloadSource(cacheDir, client);
    }

    private void writeGame(long matchId, String body) throws IOException {
        Path file = cacheDir.resolve("matches/" + matchId + ".json.gz");
        Files.createDirectories(file.getParent());
        try (OutputStream output = new GZIPOutputStream(Files.newOutputStream(file))) {
            output.write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void writeIndexLine(long matchId, String sha256) throws IOException {
        Files.writeString(
                cacheDir.resolve("index.jsonl"),
                "{\"match_id\": %d, \"sha256\": \"%s\", \"bytes\": 1, \"fetched_at\": \"2026-12-04T15:00:00+00:00\", \"version\": 22}\n"
                        .formatted(matchId, sha256),
                StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND);
        // The source reloads the index when its modification time changes; make each write visible.
        Files.setLastModifiedTime(
                cacheDir.resolve("index.jsonl"),
                java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + Files.size(cacheDir.resolve("index.jsonl"))));
    }
}
