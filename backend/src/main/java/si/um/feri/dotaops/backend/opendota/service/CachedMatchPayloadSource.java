package si.um.feri.dotaops.backend.opendota.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.MatchPayloadProperties;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

/**
 * Reads payloads from the replay's raw cache, written by {@code tools/replay/fetch.py}:
 *
 * <pre>
 * &lt;cache-dir&gt;/matches/&lt;match_id&gt;.json.gz   gzip of the exact OpenDota response body
 * &lt;cache-dir&gt;/index.jsonl                  one JSON line per fetch: match_id, sha256, bytes, fetched_at, version
 * </pre>
 *
 * Every file is checked against the SHA-256 in the index (the last line per match wins), so a rebuild loads exactly
 * the bytes that were fetched. Makes no network calls.
 */
@Component
@ConditionalOnProperty(prefix = "dotaops.imports.payload", name = "source", havingValue = "cache")
public class CachedMatchPayloadSource implements MatchPayloadSource {

    private final Path cacheDir;
    private final OpenDotaClient openDotaClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private Map<Long, IndexEntry> index = Map.of();
    private FileTime indexModifiedAt;

    @Autowired
    public CachedMatchPayloadSource(MatchPayloadProperties properties, OpenDotaClient openDotaClient) {
        this(properties.cacheDirectory(), openDotaClient);
    }

    CachedMatchPayloadSource(Path cacheDir, OpenDotaClient openDotaClient) {
        this.cacheDir = cacheDir.toAbsolutePath().normalize();
        this.openDotaClient = openDotaClient;
    }

    @Override
    public FetchedMatchPayload fetch(long dotaMatchId) {
        String cacheKey = "matches/" + dotaMatchId + ".json.gz";
        byte[] body;
        try (InputStream input = new GZIPInputStream(Files.newInputStream(cacheDir.resolve(cacheKey)))) {
            body = input.readAllBytes();
        } catch (NoSuchFileException exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.MATCH_NOT_FOUND,
                    "Game %d is not in the replay cache.".formatted(dotaMatchId));
        } catch (IOException exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "Cached payload of game %d could not be read.".formatted(dotaMatchId),
                    exception);
        }

        IndexEntry entry = indexEntry(dotaMatchId);
        String sha256 = sha256(body);
        if (!entry.sha256().equalsIgnoreCase(sha256)) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "Cached payload of game %d does not match its checksum.".formatted(dotaMatchId));
        }

        OpenDotaRawMatchResponse match = openDotaClient.parseMatch(dotaMatchId, new String(body, StandardCharsets.UTF_8));
        return new FetchedMatchPayload(
                match,
                new PayloadProvenance(
                        "cache",
                        cacheKey,
                        sha256,
                        PayloadProvenance.payloadVersion(match),
                        entry.fetchedAt()));
    }

    private synchronized IndexEntry indexEntry(long dotaMatchId) {
        Path indexFile = cacheDir.resolve("index.jsonl");
        try {
            FileTime modifiedAt = Files.getLastModifiedTime(indexFile);
            if (!modifiedAt.equals(indexModifiedAt)) {
                index = readIndex(Files.readAllLines(indexFile, StandardCharsets.UTF_8));
                indexModifiedAt = modifiedAt;
            }
        } catch (IOException exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "The replay cache index could not be read.",
                    exception);
        }

        IndexEntry entry = index.get(dotaMatchId);
        if (entry == null) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "Game %d is in the replay cache but not in its index.".formatted(dotaMatchId));
        }

        return entry;
    }

    private Map<Long, IndexEntry> readIndex(List<String> lines) throws IOException {
        Map<Long, IndexEntry> entries = new HashMap<>();
        for (String line : lines) {
            if (line.isBlank()) {
                continue;
            }

            JsonNode node = objectMapper.readTree(line);
            if (!node.path("match_id").canConvertToLong() || !node.path("sha256").isTextual()) {
                continue;
            }

            String fetchedAt = node.path("fetched_at").asText(null);
            entries.put(node.path("match_id").asLong(), new IndexEntry(
                    node.path("sha256").asText(),
                    fetchedAt == null ? null : OffsetDateTime.parse(fetchedAt)));
        }

        return entries;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }

    private record IndexEntry(String sha256, OffsetDateTime fetchedAt) {
    }
}
