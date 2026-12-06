package si.um.feri.dotaops.backend.opendota.domain;

import java.util.UUID;

/**
 * An import the worker holds a lease on. Every write that finishes the attempt must present
 * {@code claimToken}; a worker whose lease expired and was taken over can no longer change the row.
 *
 * @param attemptCount attempts including this one
 */
public record ClaimedMatchImport(
        MatchImport matchImport,
        UUID claimToken,
        int attemptCount
) {

    public UUID id() {
        return matchImport.id();
    }
}
