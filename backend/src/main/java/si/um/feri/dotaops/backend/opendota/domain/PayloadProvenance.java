package si.um.feri.dotaops.backend.opendota.domain;

import java.time.OffsetDateTime;

/**
 * Where an imported payload came from. With stub retention this is all the database keeps of the raw payload, so
 * the game can be traced back to its exact cache file.
 *
 * @param source         {@code live} or {@code cache}
 * @param cacheKey       path inside the raw cache, for example {@code matches/8123456789.json.gz}; null when live
 * @param sha256         hex SHA-256 of the uncompressed response body; null when live
 * @param payloadVersion OpenDota's parse version ({@code version} in the payload); null for unparsed games
 * @param fetchedAt      when the cache file was fetched; null when live
 */
public record PayloadProvenance(
        String source,
        String cacheKey,
        String sha256,
        Integer payloadVersion,
        OffsetDateTime fetchedAt
) {

    public static PayloadProvenance live(OpenDotaRawMatchResponse match) {
        return new PayloadProvenance("live", null, null, payloadVersion(match), null);
    }

    public static Integer payloadVersion(OpenDotaRawMatchResponse match) {
        if (match.rawPayload() == null || !match.rawPayload().path("version").isIntegralNumber()) {
            return null;
        }

        return match.rawPayload().path("version").asInt();
    }
}
