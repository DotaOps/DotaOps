package si.um.feri.dotaops.backend.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parse requests for unparsed games (plan section 3.2, decision 10). When a live import finds an unparsed game that
 * is still inside Valve's replay window, the worker asks OpenDota to parse it and checks again later; after
 * {@code maxChecks} checks it stores the basic data and labels the game partial.
 *
 * @param enabled       whether the worker requests parses at all
 * @param replayWindow  how old a game may be for a parse request to make sense (Valve keeps replays for a limited
 *                      time)
 * @param checkInterval delay between two checks of a requested parse
 * @param maxChecks     checks after the request before the basic data is stored
 */
@ConfigurationProperties(prefix = "dotaops.imports.parse")
public record MatchParseProperties(
        Boolean enabled,
        Duration replayWindow,
        Duration checkInterval,
        Integer maxChecks
) {

    public MatchParseProperties {
        enabled = enabled == null || enabled;
        replayWindow = positive(replayWindow, Duration.ofDays(7));
        checkInterval = positive(checkInterval, Duration.ofMinutes(1));
        maxChecks = maxChecks == null || maxChecks < 0 ? 10 : maxChecks;
    }

    public static MatchParseProperties defaults() {
        return new MatchParseProperties(null, null, null, null);
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}
