package si.um.feri.dotaops.backend.opendota.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository;
import si.um.feri.dotaops.backend.opendota.web.HeroSyncResponse;

/**
 * #158: fills the hero catalog when the backend starts on a database whose catalog is empty or was last confirmed
 * longer ago than {@code dotaops.heroes.bootstrap.max-age}. The sync is idempotent by {@code dota_hero_id}, so a
 * second start changes nothing. A failed fetch only logs a warning: the backend still starts, and an admin can resync
 * with {@code POST /api/admin/heroes/sync}.
 */
@Component
@ConditionalOnProperty(name = "dotaops.heroes.bootstrap.enabled", havingValue = "true")
public class HeroCatalogBootstrap {

    private static final Logger log = LoggerFactory.getLogger(HeroCatalogBootstrap.class);

    private final HeroRepository heroRepository;
    private final HeroSyncService heroSyncService;
    private final Duration maxAge;
    private final Clock clock;

    @Autowired
    public HeroCatalogBootstrap(
            HeroRepository heroRepository,
            HeroSyncService heroSyncService,
            @Value("${dotaops.heroes.bootstrap.max-age:7d}") Duration maxAge
    ) {
        this(heroRepository, heroSyncService, maxAge, Clock.systemUTC());
    }

    HeroCatalogBootstrap(HeroRepository heroRepository, HeroSyncService heroSyncService, Duration maxAge, Clock clock) {
        this.heroRepository = heroRepository;
        this.heroSyncService = heroSyncService;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        bootstrap();
    }

    /** Syncs when the catalog needs it; returns the sync, or {@code null} when it was skipped or failed. */
    HeroSyncResponse bootstrap() {
        HeroRepository.CatalogState state = heroRepository.catalogState();
        if (!needsSync(state)) {
            log.info("Hero catalog has {} active heroes, last confirmed {}; no sync needed.",
                    state.activeCount(), state.oldestSync());
            return null;
        }

        try {
            HeroSyncResponse response = AuditContext.runAsSystem(
                    "hero-catalog-bootstrap", () -> heroSyncService.syncHeroes());
            log.info("Hero catalog synced from OpenDota: {} heroes, {} inserted, {} updated, {} deactivated {}, "
                            + "duplicates in the source {}.",
                    response.syncedCount(), response.insertedCount(), response.updatedCount(),
                    response.deactivatedDotaHeroIds().size(), response.deactivatedDotaHeroIds(),
                    response.duplicateDotaHeroIds());
            return response;
        } catch (RuntimeException exception) {
            log.warn("Hero catalog sync at startup failed ({}); the catalog keeps {} active heroes. "
                            + "Retry with POST /api/admin/heroes/sync.",
                    exception.getMessage(), state.activeCount());
            return null;
        }
    }

    boolean needsSync(HeroRepository.CatalogState state) {
        return state.activeCount() == 0
                || state.oldestSync() == null
                || state.oldestSync().isBefore(OffsetDateTime.now(clock).minus(maxAge));
    }
}
