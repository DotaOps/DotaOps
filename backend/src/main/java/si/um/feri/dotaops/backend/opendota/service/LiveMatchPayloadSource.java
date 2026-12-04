package si.um.feri.dotaops.backend.opendota.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

/** Fetches payloads from the OpenDota API, at most one request per configured interval across all workers in this JVM. */
@Component
@ConditionalOnProperty(prefix = "dotaops.imports.payload", name = "source", havingValue = "live", matchIfMissing = true)
public class LiveMatchPayloadSource implements MatchPayloadSource {

    private final OpenDotaClient openDotaClient;
    private final OpenDotaRequestThrottle throttle;

    public LiveMatchPayloadSource(OpenDotaClient openDotaClient, OpenDotaRequestThrottle throttle) {
        this.openDotaClient = openDotaClient;
        this.throttle = throttle;
    }

    @Override
    public FetchedMatchPayload fetch(long dotaMatchId) {
        throttle.acquire();
        OpenDotaRawMatchResponse match = openDotaClient.fetchMatch(dotaMatchId);
        return new FetchedMatchPayload(match, PayloadProvenance.live(match));
    }
}
