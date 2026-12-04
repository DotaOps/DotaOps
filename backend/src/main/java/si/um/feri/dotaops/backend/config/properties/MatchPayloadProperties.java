package si.um.feri.dotaops.backend.config.properties;

import java.nio.file.Path;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where import payloads come from and how much of them the database keeps (plan section 4, "Raw retention").
 * Production uses {@code live} + {@code full}; the replay uses {@code cache} + {@code stub}.
 *
 * @param source       {@code live} (OpenDota API) or {@code cache} (the replay's raw cache)
 * @param cacheDir     root of the raw cache: {@code matches/<id>.json.gz} plus {@code index.jsonl}. Bound as text,
 *                     because Spring resolves a relative {@code Path} against the servlet context in a web app
 * @param rawRetention {@code full} stores the raw payload in the database; {@code stub} stores only provenance
 */
@ConfigurationProperties(prefix = "dotaops.imports.payload")
public record MatchPayloadProperties(
        String source,
        String cacheDir,
        String rawRetention
) {

    public MatchPayloadProperties {
        source = normalize(source, "live");
        rawRetention = normalize(rawRetention, "full");
        cacheDir = cacheDir == null || cacheDir.isBlank() ? "../replay-cache" : cacheDir.trim();
        if (!source.equals("live") && !source.equals("cache")) {
            throw new IllegalArgumentException("dotaops.imports.payload.source must be live or cache.");
        }

        if (!rawRetention.equals("full") && !rawRetention.equals("stub")) {
            throw new IllegalArgumentException("dotaops.imports.payload.raw-retention must be full or stub.");
        }
    }

    public Path cacheDirectory() {
        return Path.of(cacheDir);
    }

    public boolean stubRawPayloads() {
        return rawRetention.equals("stub");
    }

    private static String normalize(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim().toLowerCase(Locale.ROOT);
    }
}
