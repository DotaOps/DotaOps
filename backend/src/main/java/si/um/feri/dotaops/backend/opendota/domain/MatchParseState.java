package si.um.feri.dotaops.backend.opendota.domain;

/**
 * The parse request of an import, kept in {@code match_imports.metadata.parse} (plan section 3.2, decision 10).
 *
 * @param requestedAt when the worker asked OpenDota to parse the game; null if it never did
 * @param checks      how many times the worker has checked the requested parse
 * @param outcome     how the wait ended: {@code parsed}, {@code timeout} or {@code request_failed}; null while
 *                    waiting or when no parse was requested
 */
public record MatchParseState(String requestedAt, int checks, String outcome) {

    public static final String PARSED = "parsed";
    public static final String TIMEOUT = "timeout";
    public static final String REQUEST_FAILED = "request_failed";

    public static MatchParseState none() {
        return new MatchParseState(null, 0, null);
    }

    public boolean requested() {
        return requestedAt != null;
    }

    public boolean waiting() {
        return requested() && outcome == null;
    }

    public boolean settled() {
        return outcome != null;
    }
}
