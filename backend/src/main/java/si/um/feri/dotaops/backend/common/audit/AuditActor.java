package si.um.feri.dotaops.backend.common.audit;

import java.util.UUID;

/**
 * Who a database change is attributed to, written into {@code audit_log} by the audit trigger (#155).
 *
 * @param authUserId Supabase auth user, or {@code null} for background work
 * @param profileId  acting profile, or {@code null}
 * @param role       {@code player}, {@code organizer}, {@code admin}, {@code visitor} or {@code system}
 * @param origin     {@code api}, {@code worker} or {@code replay}
 * @param label      the background job's name, or {@code null} for a request
 */
public record AuditActor(UUID authUserId, UUID profileId, String role, String origin, String label) {

    public static final String SYSTEM_ROLE = "system";
    public static final String ORIGIN_API = "api";
    public static final String ORIGIN_WORKER = "worker";
    public static final String ORIGIN_REPLAY = "replay";

    public static AuditActor system(String label) {
        return new AuditActor(null, null, SYSTEM_ROLE, ORIGIN_WORKER, label);
    }
}
