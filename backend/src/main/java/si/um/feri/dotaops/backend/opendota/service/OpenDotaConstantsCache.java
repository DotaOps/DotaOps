package si.um.feri.dotaops.backend.opendota.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reads the OpenDota constants that {@code tools/replay/fetch.py} stores in the raw cache (layout in
 * {@code tools/replay/cache.py}):
 *
 * <pre>
 * &lt;cache-dir&gt;/constants/&lt;name&gt;.json   the exact /constants/&lt;name&gt; response body
 * &lt;cache-dir&gt;/constants/index.json    {name: {sha256, bytes, fetched_at}}
 * </pre>
 *
 * Every file is checked against the SHA-256 in the index, like the cached games. Makes no network calls.
 */
public final class OpenDotaConstantsCache {

    /** The constants the catalogs need; keep in step with {@code CONSTANTS} in {@code cache.py}. */
    public static final List<String> NAMES = List.of("items", "item_ids", "abilities", "ability_ids", "patch");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Path constantsDir;

    public OpenDotaConstantsCache(Path cacheDir) {
        this.constantsDir = cacheDir.toAbsolutePath().normalize().resolve("constants");
    }

    public Path directory() {
        return constantsDir;
    }

    /**
     * @return the constants, or empty when the cache has no constants index
     * @throws IllegalStateException when a file is missing, not listed in the index, or does not match its checksum
     */
    public Optional<CatalogSyncService.Constants> read() {
        Path indexFile = constantsDir.resolve("index.json");
        if (!Files.isRegularFile(indexFile)) {
            return Optional.empty();
        }
        try {
            JsonNode index = objectMapper.readTree(indexFile.toFile());
            return Optional.of(new CatalogSyncService.Constants(
                    file(index, "items"),
                    file(index, "item_ids"),
                    file(index, "abilities"),
                    file(index, "ability_ids"),
                    file(index, "patch")));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the constants in " + constantsDir, exception);
        }
    }

    private JsonNode file(JsonNode index, String name) throws IOException {
        String expected = index.path(name).path("sha256").asText("");
        if (expected.isEmpty()) {
            throw new IllegalStateException("constants/%s.json is not listed in the constants index".formatted(name));
        }
        Path file = constantsDir.resolve(name + ".json");
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("constants/%s.json is missing".formatted(name));
        }
        byte[] body = Files.readAllBytes(file);
        if (!expected.equalsIgnoreCase(sha256(body))) {
            throw new IllegalStateException("constants/%s.json does not match its checksum".formatted(name));
        }
        return objectMapper.readTree(body);
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
