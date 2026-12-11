package si.um.feri.dotaops.backend.opendota.service;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.CatalogState;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.PatchRow;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.CatalogSyncResult;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.Constants;

/**
 * Fills the item, ability and patch catalogs from OpenDota's constants when the backend starts, like
 * {@link HeroCatalogBootstrap} does for heroes. It syncs when a catalog is empty, or when OpenDota lists a patch the
 * catalog does not have yet: new items and abilities come with new patches. Otherwise it costs one small request
 * ({@code /constants/patch}). The sync is idempotent by OpenDota id. A failed fetch only logs a warning, and the
 * backend still starts.
 */
@Component
@ConditionalOnProperty(name = "dotaops.catalogs.bootstrap.enabled", havingValue = "true")
public class CatalogBootstrap {

    private static final Logger log = LoggerFactory.getLogger(CatalogBootstrap.class);

    private final CatalogRepository catalogRepository;
    private final CatalogSyncService catalogSyncService;
    private final OpenDotaClient openDotaClient;

    public CatalogBootstrap(
            CatalogRepository catalogRepository,
            CatalogSyncService catalogSyncService,
            OpenDotaClient openDotaClient
    ) {
        this.catalogRepository = catalogRepository;
        this.catalogSyncService = catalogSyncService;
        this.openDotaClient = openDotaClient;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        bootstrap();
    }

    /** Syncs when the catalogs need it; returns the sync, or {@code null} when it was skipped or failed. */
    CatalogSyncResult bootstrap() {
        CatalogState state = catalogRepository.catalogState();
        try {
            JsonNode patches = openDotaClient.fetchPatchConstant();
            if (!state.incomplete()) {
                List<Integer> newPatches = newPatchIds(state, patches);
                if (newPatches.isEmpty()) {
                    log.info("Item, ability and patch catalogs are up to date ({} items, {} abilities, {} patches); "
                            + "no sync needed.", state.items(), state.abilities(), state.patchIds().size());
                    return null;
                }
                log.info("OpenDota lists patches the catalog does not have yet: {}.", newPatches);
            }

            Constants constants = new Constants(
                    openDotaClient.fetchObjectConstant("items"),
                    openDotaClient.fetchObjectConstant("item_ids"),
                    openDotaClient.fetchObjectConstant("abilities"),
                    openDotaClient.fetchObjectConstant("ability_ids"),
                    patches);
            CatalogSyncResult result = AuditContext.runAsSystem(
                    "catalog-bootstrap", () -> catalogSyncService.sync(constants));
            log.info("Item, ability and patch catalogs synced from OpenDota: {} items, {} abilities, {} patches.",
                    result.items(), result.abilities(), result.patches());
            return result;
        } catch (RuntimeException exception) {
            log.warn("Item, ability and patch catalog sync at startup failed ({}); the catalogs keep {} items, "
                            + "{} abilities and {} patches. The next start tries again.",
                    exception.getMessage(), state.items(), state.abilities(), state.patchIds().size());
            return null;
        }
    }

    private static List<Integer> newPatchIds(CatalogState state, JsonNode patches) {
        return CatalogSyncService.patches(patches).stream()
                .map(PatchRow::dotaPatchId)
                .filter(id -> !state.patchIds().contains(id))
                .toList();
    }
}
