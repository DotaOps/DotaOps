package si.um.feri.dotaops.backend.common.audit;

import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;

import si.um.feri.dotaops.backend.auth.service.SupabasePrincipal;
import si.um.feri.dotaops.backend.common.observability.CorrelationContext;

/**
 * Resolves the actor for the transaction that is starting (#155): a background job named with {@link #runAsSystem},
 * otherwise the signed-in user of the current request, otherwise an anonymous request. Outside both, no actor.
 */
public final class AuditContext {

    /** The MDC key {@link CorrelationIdFilter} stores the request id under. */
    public static final String CORRELATION_ID = "correlationId";

    private static final ThreadLocal<AuditActor> SYSTEM_ACTOR = new ThreadLocal<>();

    private AuditContext() {
    }

    /** Runs background work so that every transaction it starts is attributed to the system actor {@code label}. */
    public static <T> T runAsSystem(String label, Supplier<T> work) {
        return runAs(AuditActor.system(label), work);
    }

    public static void runAsSystemTask(String label, Runnable work) {
        runAsSystem(label, () -> {
            work.run();
            return null;
        });
    }

    /**
     * Runs {@code work} attributed to {@code actor}, for example the replay loader's bot. Outside a request the job also
     * gets its own run id in the log context (#184), which its transactions write to the audit log.
     */
    public static <T> T runAs(AuditActor actor, Supplier<T> work) {
        AuditActor previous = SYSTEM_ACTOR.get();
        SYSTEM_ACTOR.set(actor);
        try {
            String job = actor.label() != null ? actor.label() : actor.role();
            return CorrelationContext.runJob(job, work);
        } finally {
            if (previous == null) {
                SYSTEM_ACTOR.remove();
            } else {
                SYSTEM_ACTOR.set(previous);
            }
        }
    }

    public static Optional<AuditActor> current() {
        AuditActor system = SYSTEM_ACTOR.get();
        if (system != null) {
            return Optional.of(system);
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SupabasePrincipal principal) {
            return Optional.of(new AuditActor(
                    principal.authUserId(),
                    principal.profile().map(profile -> profile.profileId()).orElse(null),
                    principal.role().databaseValue(),
                    AuditActor.ORIGIN_API,
                    null));
        }

        if (RequestContextHolder.getRequestAttributes() != null) {
            return Optional.of(new AuditActor(null, null, "visitor", AuditActor.ORIGIN_API, null));
        }

        return Optional.empty();
    }

    public static Optional<String> correlationId() {
        return Optional.ofNullable(MDC.get(CORRELATION_ID));
    }
}
