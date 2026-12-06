package si.um.feri.dotaops.backend.opendota.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenDotaConstantsCacheTest {

    private static final Map<String, String> BODIES = new LinkedHashMap<>(Map.of(
            "items", "{\"blink\": {\"id\": 1}}",
            "item_ids", "{\"1\": \"blink\"}",
            "abilities", "{}",
            "ability_ids", "{\"5003\": \"antimage_mana_break\"}",
            "patch", "[{\"name\": \"7.41\", \"id\": 60}]"));

    @TempDir
    Path cache;

    @Test
    void readsEveryConstantsFileThatMatchesItsChecksum() throws IOException {
        write(BODIES, BODIES);

        CatalogSyncService.Constants constants = new OpenDotaConstantsCache(cache).read().orElseThrow();

        assertThat(constants.itemIds().path("1").asText()).isEqualTo("blink");
        assertThat(constants.patches().get(0).path("id").asInt()).isEqualTo(60);
        assertThat(OpenDotaConstantsCache.NAMES).containsExactly("items", "item_ids", "abilities", "ability_ids", "patch");
    }

    @Test
    void aCacheWithoutConstantsReadsAsEmpty() {
        assertThat(new OpenDotaConstantsCache(cache).read()).isEmpty();
    }

    @Test
    void aChangedFileIsRejected() throws IOException {
        Map<String, String> indexed = new LinkedHashMap<>(BODIES);
        indexed.put("patch", "[]");
        write(BODIES, indexed);

        assertThatThrownBy(() -> new OpenDotaConstantsCache(cache).read())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("patch.json does not match its checksum");
    }

    @Test
    void aFileMissingFromTheIndexIsRejected() throws IOException {
        Map<String, String> indexed = new LinkedHashMap<>(BODIES);
        indexed.remove("abilities");
        write(BODIES, indexed);

        assertThatThrownBy(() -> new OpenDotaConstantsCache(cache).read())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("abilities.json is not listed");
    }

    /** Writes the files and an index whose checksums come from {@code indexed}, as {@code cache.py} does. */
    private void write(Map<String, String> files, Map<String, String> indexed) throws IOException {
        Path dir = Files.createDirectories(cache.resolve("constants"));
        for (Map.Entry<String, String> file : files.entrySet()) {
            Files.writeString(dir.resolve(file.getKey() + ".json"), file.getValue(), StandardCharsets.UTF_8);
        }
        StringBuilder index = new StringBuilder("{");
        for (Map.Entry<String, String> entry : indexed.entrySet()) {
            if (index.length() > 1) {
                index.append(',');
            }
            index.append("\"%s\": {\"sha256\": \"%s\", \"bytes\": %d, \"fetched_at\": \"2026-12-06T08:10:33+00:00\"}"
                    .formatted(entry.getKey(), sha256(entry.getValue()), entry.getValue().length()));
        }
        Files.writeString(dir.resolve("index.json"), index.append('}').toString(), StandardCharsets.UTF_8);
    }

    private static String sha256(String body) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
