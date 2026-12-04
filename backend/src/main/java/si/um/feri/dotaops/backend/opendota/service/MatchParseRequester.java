package si.um.feri.dotaops.backend.opendota.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.MatchParseProperties;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;

/**
 * Decides whether an unparsed game is worth a parse request and sends it (plan section 3.2, decision 10). Only live
 * payloads qualify: a cached replay payload is what it is.
 */
@Component
public class MatchParseRequester {

    private final OpenDotaClient openDotaClient;
    private final OpenDotaRequestThrottle throttle;
    private final MatchParseProperties properties;
    private final Clock clock;

    @Autowired
    public MatchParseRequester(
            OpenDotaClient openDotaClient,
            OpenDotaRequestThrottle throttle,
            MatchParseProperties properties
    ) {
        this(openDotaClient, throttle, properties, Clock.systemUTC());
    }

    MatchParseRequester(
            OpenDotaClient openDotaClient,
            OpenDotaRequestThrottle throttle,
            MatchParseProperties properties,
            Clock clock
    ) {
        this.openDotaClient = openDotaClient;
        this.throttle = throttle;
        this.properties = properties;
        this.clock = clock;
    }

    /** A requester that never asks for a parse. */
    public static MatchParseRequester disabled() {
        return new MatchParseRequester(
                null,
                null,
                new MatchParseProperties(false, null, null, null),
                Clock.systemUTC());
    }

    public boolean enabled() {
        return properties.enabled();
    }

    /** Whether the game is unparsed, fetched live and recent enough for Valve to still have its replay. */
    public boolean worthRequesting(FetchedMatchPayload fetched) {
        if (!enabled()
                || !"live".equals(fetched.provenance().source())
                || fetched.provenance().payloadVersion() != null) {
            return false;
        }

        Long startTime = fetched.match().startTime();
        if (startTime == null) {
            return false;
        }

        Duration age = Duration.between(Instant.ofEpochSecond(startTime), clock.instant());
        return !age.isNegative() && age.compareTo(properties.replayWindow()) <= 0;
    }

    public void request(long dotaMatchId) {
        throttle.acquire();
        openDotaClient.requestParse(dotaMatchId);
    }

    public Duration checkInterval() {
        return properties.checkInterval();
    }

    public int maxChecks() {
        return properties.maxChecks();
    }
}
