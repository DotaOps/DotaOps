package si.um.feri.dotaops.backend.opendota.service;

import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.CatalogState;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.CatalogSyncResult;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.Constants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The startup bootstrap syncs empty catalogs or a new patch, skips up-to-date ones, and never stops the backend. */
class CatalogBootstrapTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CatalogRepository catalogRepository = mock(CatalogRepository.class);
    private final CatalogSyncService catalogSyncService = mock(CatalogSyncService.class);
    private final OpenDotaClient openDotaClient = mock(OpenDotaClient.class);
    private final CatalogBootstrap bootstrap = new CatalogBootstrap(catalogRepository, catalogSyncService, openDotaClient);

    @Test
    void emptyCatalogsAreSynced() throws Exception {
        when(catalogRepository.catalogState()).thenReturn(new CatalogState(0, 0, Set.of()));
        JsonNode patches = patches();
        when(openDotaClient.fetchPatchConstant()).thenReturn(patches);
        when(openDotaClient.fetchObjectConstant(anyString())).thenReturn(MAPPER.createObjectNode());
        CatalogSyncResult synced = new CatalogSyncResult(300, 2000, 2);
        when(catalogSyncService.sync(any())).thenReturn(synced);

        assertThat(bootstrap.bootstrap()).isSameAs(synced);
        verify(openDotaClient).fetchObjectConstant("items");
        verify(openDotaClient).fetchObjectConstant("item_ids");
        verify(openDotaClient).fetchObjectConstant("abilities");
        verify(openDotaClient).fetchObjectConstant("ability_ids");
    }

    @Test
    void aNewPatchTriggersASync() throws Exception {
        when(catalogRepository.catalogState()).thenReturn(new CatalogState(300, 2000, Set.of(58)));
        when(openDotaClient.fetchPatchConstant()).thenReturn(patches());
        when(openDotaClient.fetchObjectConstant(anyString())).thenReturn(MAPPER.createObjectNode());
        when(catalogSyncService.sync(any(Constants.class))).thenReturn(new CatalogSyncResult(300, 2000, 2));

        assertThat(bootstrap.bootstrap()).isNotNull();
    }

    @Test
    void upToDateCatalogsAreLeftAlone() throws Exception {
        when(catalogRepository.catalogState()).thenReturn(new CatalogState(300, 2000, Set.of(58, 59)));
        when(openDotaClient.fetchPatchConstant()).thenReturn(patches());

        assertThat(bootstrap.bootstrap()).isNull();
        verify(openDotaClient, never()).fetchObjectConstant(anyString());
        verify(catalogSyncService, never()).sync(any());
    }

    @Test
    void anOpenDotaFailureOnlyWarns() {
        when(catalogRepository.catalogState()).thenReturn(new CatalogState(0, 0, Set.of()));
        when(openDotaClient.fetchPatchConstant()).thenThrow(
                new OpenDotaClientException(OpenDotaErrorCode.PROVIDER_UNAVAILABLE, "OpenDota is down"));

        assertThat(bootstrap.bootstrap()).isNull();
        verify(catalogSyncService, never()).sync(any());
    }

    private static JsonNode patches() throws Exception {
        return MAPPER.readTree("""
                [
                  {"name": "7.38", "date": "2025-02-19T00:00:00Z", "id": 58},
                  {"name": "7.39", "date": "2025-05-22T00:00:00Z", "id": 59}
                ]
                """);
    }
}
