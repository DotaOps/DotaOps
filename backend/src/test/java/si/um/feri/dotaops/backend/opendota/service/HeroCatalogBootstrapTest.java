package si.um.feri.dotaops.backend.opendota.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository.CatalogState;
import si.um.feri.dotaops.backend.opendota.web.HeroSyncResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** #158: the startup bootstrap syncs an empty or stale catalog, skips a fresh one, and never stops the backend. */
class HeroCatalogBootstrapTest {

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private final HeroRepository heroRepository = mock(HeroRepository.class);
    private final HeroSyncService heroSyncService = mock(HeroSyncService.class);
    private final HeroCatalogBootstrap bootstrap = new HeroCatalogBootstrap(
            heroRepository, heroSyncService, Duration.ofDays(7), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void anEmptyCatalogIsSynced() {
        when(heroRepository.catalogState()).thenReturn(new CatalogState(0, null));
        HeroSyncResponse synced = response();
        when(heroSyncService.syncHeroes()).thenReturn(synced);

        assertThat(bootstrap.bootstrap()).isSameAs(synced);
    }

    @Test
    void aStaleCatalogIsSynced() {
        when(heroRepository.catalogState()).thenReturn(new CatalogState(127, at(NOW.minus(Duration.ofDays(8)))));
        when(heroSyncService.syncHeroes()).thenReturn(response());

        assertThat(bootstrap.bootstrap()).isNotNull();
    }

    @Test
    void aFreshCatalogIsLeftAlone() {
        when(heroRepository.catalogState()).thenReturn(new CatalogState(127, at(NOW.minus(Duration.ofDays(1)))));

        assertThat(bootstrap.bootstrap()).isNull();
        verify(heroSyncService, never()).syncHeroes();
    }

    @Test
    void anOpenDotaFailureOnlyWarns() {
        when(heroRepository.catalogState()).thenReturn(new CatalogState(0, null));
        when(heroSyncService.syncHeroes()).thenThrow(
                new OpenDotaClientException(OpenDotaErrorCode.PROVIDER_UNAVAILABLE, "OpenDota is down"));

        assertThat(bootstrap.bootstrap()).isNull();
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static HeroSyncResponse response() {
        OffsetDateTime now = at(NOW);
        return new HeroSyncResponse(127, 127, 0, 0, List.of(), List.of(), now, now);
    }
}
