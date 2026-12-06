package si.um.feri.dotaops.backend.opendota.service;

import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;

/**
 * Where the import worker gets a game's OpenDota payload from: the live API in production, the versioned raw cache
 * for the replay (plan section 4, "Raw retention"). Either way the body is parsed by
 * {@link OpenDotaClient#parseMatch(long, String)}, so both paths see the same validation.
 * Selected by {@code dotaops.imports.payload.source}.
 */
public interface MatchPayloadSource {

    /**
     * @throws OpenDotaClientException with the provider error code when the payload cannot be obtained or parsed
     */
    FetchedMatchPayload fetch(long dotaMatchId);
}
