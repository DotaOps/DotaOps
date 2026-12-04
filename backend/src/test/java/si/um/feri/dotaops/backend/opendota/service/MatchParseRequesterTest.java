package si.um.feri.dotaops.backend.opendota.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.properties.MatchParseProperties;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

class MatchParseRequesterTest {

    private static final Instant NOW = Instant.parse("2026-12-04T12:00:00Z");

    private final OpenDotaClient client = mock(OpenDotaClient.class);
    private final OpenDotaRequestThrottle throttle = mock(OpenDotaRequestThrottle.class);
    private final MatchParseRequester requester = new MatchParseRequester(
            client,
            throttle,
            MatchParseProperties.defaults(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void unparsedLiveGameInsideTheReplayWindowIsWorthAParse() {
        assertThat(requester.worthRequesting(live(NOW.minus(Duration.ofDays(2)), false))).isTrue();
    }

    @Test
    void gameOlderThanTheReplayWindowIsNot() {
        assertThat(requester.worthRequesting(live(NOW.minus(Duration.ofDays(8)), false))).isFalse();
    }

    @Test
    void parsedOrCachedGamesAreNot() {
        assertThat(requester.worthRequesting(live(NOW.minus(Duration.ofHours(1)), true))).isFalse();

        OpenDotaRawMatchResponse match = match(NOW.minus(Duration.ofHours(1)), false);
        FetchedMatchPayload cached = new FetchedMatchPayload(match, new PayloadProvenance(
                "cache", "matches/1.json.gz", "abc", null, OffsetDateTime.now()));
        assertThat(requester.worthRequesting(cached)).isFalse();
    }

    @Test
    void gameWithoutAStartTimeIsNot() {
        OpenDotaRawMatchResponse match = new OpenDotaRawMatchResponse(
                1L, 1800, null, true, null, null, null, null, null, null, List.of(),
                new ObjectMapper().createObjectNode());
        assertThat(requester.worthRequesting(new FetchedMatchPayload(match, PayloadProvenance.live(match)))).isFalse();
    }

    @Test
    void disabledRequesterNeverAsks() {
        assertThat(MatchParseRequester.disabled().enabled()).isFalse();
        assertThat(MatchParseRequester.disabled().worthRequesting(live(NOW, false))).isFalse();
    }

    @Test
    void requestWaitsForTheThrottleFirst() {
        requester.request(42L);

        var order = inOrder(throttle, client);
        order.verify(throttle).acquire();
        order.verify(client).requestParse(42L);
    }

    private static FetchedMatchPayload live(Instant startedAt, boolean parsed) {
        OpenDotaRawMatchResponse match = match(startedAt, parsed);
        return new FetchedMatchPayload(match, PayloadProvenance.live(match));
    }

    private static OpenDotaRawMatchResponse match(Instant startedAt, boolean parsed) {
        ObjectNode raw = new ObjectMapper().createObjectNode();
        if (parsed) {
            raw.put("version", 22);
        }

        return new OpenDotaRawMatchResponse(
                1L, 1800, startedAt.getEpochSecond(), true, null, null, null, null, null, null, List.of(), raw);
    }
}
