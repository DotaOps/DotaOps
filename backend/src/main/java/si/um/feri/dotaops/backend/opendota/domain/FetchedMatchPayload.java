package si.um.feri.dotaops.backend.opendota.domain;

import java.util.Objects;

/** A game's parsed OpenDota payload and where it came from. */
public record FetchedMatchPayload(
        OpenDotaRawMatchResponse match,
        PayloadProvenance provenance
) {

    public FetchedMatchPayload {
        Objects.requireNonNull(match, "match");
        Objects.requireNonNull(provenance, "provenance");
    }
}
