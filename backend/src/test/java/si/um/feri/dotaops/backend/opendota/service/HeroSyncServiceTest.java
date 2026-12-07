package si.um.feri.dotaops.backend.opendota.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaHeroResponse;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository.UpsertOutcome;
import si.um.feri.dotaops.backend.opendota.repository.HeroUpsertCommand;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HeroSyncServiceTest {

    private final OpenDotaClient openDotaClient = mock(OpenDotaClient.class);
    private final HeroRepository heroRepository = mock(HeroRepository.class);
    private final HeroSyncService service = new HeroSyncService(openDotaClient, heroRepository);

    @Test
    void syncHeroesInsertsNewHeroes() {
        when(openDotaClient.fetchHeroes()).thenReturn(List.of(hero("Anti-Mage")));
        when(heroRepository.existsByDotaHeroId(1)).thenReturn(false);
        when(heroRepository.upsert(any(HeroUpsertCommand.class), eq(HeroCatalogSource.OPENDOTA))).thenReturn(UpsertOutcome.INSERTED);

        var response = service.syncHeroes();

        assertThat(response.syncedCount()).isOne();
        assertThat(response.insertedCount()).isOne();
        assertThat(response.updatedCount()).isZero();
        verify(heroRepository).linkPreviouslyImportedHeroes();
        assertThat(response.startedAt()).isNotNull();
        assertThat(response.finishedAt()).isNotNull();
    }

    @Test
    void syncHeroesUpdatesExistingHeroesWithoutDuplicating() {
        when(openDotaClient.fetchHeroes()).thenReturn(List.of(hero("Anti-Mage")));
        when(heroRepository.existsByDotaHeroId(1)).thenReturn(true);
        when(heroRepository.upsert(any(HeroUpsertCommand.class), eq(HeroCatalogSource.OPENDOTA))).thenReturn(UpsertOutcome.UPDATED);

        var response = service.syncHeroes();

        assertThat(response.syncedCount()).isOne();
        assertThat(response.insertedCount()).isZero();
        assertThat(response.updatedCount()).isOne();
    }

    @Test
    void syncHeroesMapsRolesAndAssetUrlsFromOpenDotaName() {
        when(openDotaClient.fetchHeroes()).thenReturn(List.of(new OpenDotaHeroResponse(
                108,
                "npc_dota_hero_abyssal_underlord",
                "Underlord",
                List.of("Support", "Nuker"),
                " str ",
                "Melee")));
        when(heroRepository.existsByDotaHeroId(108)).thenReturn(false);
        when(heroRepository.upsert(any(HeroUpsertCommand.class), any(HeroCatalogSource.class))).thenReturn(UpsertOutcome.UPDATED);
        ArgumentCaptor<HeroUpsertCommand> commandCaptor = ArgumentCaptor.forClass(HeroUpsertCommand.class);

        service.syncHeroes();

        org.mockito.Mockito.verify(heroRepository).upsert(commandCaptor.capture(), eq(HeroCatalogSource.OPENDOTA));
        HeroUpsertCommand command = commandCaptor.getValue();
        assertThat(command.dotaHeroId()).isEqualTo(108);
        assertThat(command.name()).isEqualTo("npc_dota_hero_abyssal_underlord");
        assertThat(command.localizedName()).isEqualTo("Underlord");
        assertThat(command.slug()).isEqualTo("abyssal-underlord");
        assertThat(command.roles()).containsExactly("Support", "Nuker");
        assertThat(command.primaryAttr()).isEqualTo("str");
        assertThat(command.attackType()).isEqualTo("Melee");
        assertThat(command.imageUrl())
                .isEqualTo("https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/abyssal_underlord.png");
        assertThat(command.iconUrl())
                .isEqualTo("https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/abyssal_underlord.png");
    }

    @Test
    void syncHeroesUpdatesChangedLocalizedNameOnSameDotaHeroId() {
        when(openDotaClient.fetchHeroes()).thenReturn(List.of(hero("Anti-Mage Updated")));
        when(heroRepository.existsByDotaHeroId(1)).thenReturn(true);
        when(heroRepository.upsert(any(HeroUpsertCommand.class), any(HeroCatalogSource.class))).thenReturn(UpsertOutcome.UPDATED);
        ArgumentCaptor<HeroUpsertCommand> commandCaptor = ArgumentCaptor.forClass(HeroUpsertCommand.class);

        service.syncHeroes();

        org.mockito.Mockito.verify(heroRepository).upsert(commandCaptor.capture(), eq(HeroCatalogSource.OPENDOTA));
        assertThat(commandCaptor.getValue().dotaHeroId()).isEqualTo(1);
        assertThat(commandCaptor.getValue().localizedName()).isEqualTo("Anti-Mage Updated");
    }

    @Test
    void heroesTheSourceNoLongerListsAreDeactivatedAndDuplicatesReported() {
        when(openDotaClient.fetchHeroes()).thenReturn(List.of(hero("Anti-Mage"), hero("Anti-Mage again")));
        when(heroRepository.upsert(any(HeroUpsertCommand.class), any(HeroCatalogSource.class)))
                .thenReturn(UpsertOutcome.UNCHANGED);
        when(heroRepository.deactivateAllExcept(anyCollection())).thenReturn(List.of(7, 3));

        var response = service.syncHeroes();

        assertThat(response.syncedCount()).isOne();
        assertThat(response.unchangedCount()).isOne();
        assertThat(response.duplicateDotaHeroIds()).containsExactly(1);
        assertThat(response.deactivatedDotaHeroIds()).containsExactly(3, 7);
        verify(heroRepository).upsert(any(HeroUpsertCommand.class), any(HeroCatalogSource.class));
    }

    @Test
    void anEmptyOrInvalidListWritesNothing() {
        assertThatThrownBy(() -> service.syncHeroes(List.of(), HeroCatalogSource.OPENDOTA))
                .isInstanceOf(OpenDotaClientException.class)
                .satisfies(exception -> assertThat(((OpenDotaClientException) exception).errorCode())
                        .isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        assertThatThrownBy(() -> service.syncHeroes(
                List.of(hero("Anti-Mage"), new OpenDotaHeroResponse(2, "npc_dota_hero_axe", " ", List.of(), null, null)),
                HeroCatalogSource.OPENDOTA))
                .isInstanceOf(RuntimeException.class);

        verify(heroRepository, never()).upsert(any(HeroUpsertCommand.class), any(HeroCatalogSource.class));
        verify(heroRepository, never()).deactivateAllExcept(anyCollection());
    }

    private static OpenDotaHeroResponse hero(String localizedName) {
        return new OpenDotaHeroResponse(
                1,
                "npc_dota_hero_antimage",
                localizedName,
                List.of("Carry", "Escape"),
                "agi",
                "Melee");
    }
}
