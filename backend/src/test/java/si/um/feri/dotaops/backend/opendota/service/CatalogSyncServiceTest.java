package si.um.feri.dotaops.backend.opendota.service;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.AbilityRow;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.ItemRow;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.PatchRow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CatalogSyncServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void itemIdsDecideTheRowsAndItemsFillNamesCostsAndImages() throws IOException {
        List<ItemRow> rows = CatalogSyncService.items(
                json("""
                        {"blink": {"id": 1, "dname": "Blink Dagger", "cost": 2250,
                                   "img": "/apps/dota2/images/dota_react/items/blink.png?t=1593393829403"},
                         "ring_of_aquila": {"id": 212, "dname": "  Ring of Aquila ", "cost": null,
                                            "img": "https://elsewhere.example/aquila.png"}}
                        """),
                json("""
                        {"0": "ability_base", "1": "blink", "212": "ring_of_aquila", "300": "recipe_unknown",
                         "301": "Bad Key", "302": "blink", "x": "tango", "303": 7}
                        """));

        assertThat(rows).containsExactly(
                new ItemRow(1, "blink", "Blink Dagger", 2250,
                        "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/items/blink.png"),
                new ItemRow(212, "ring_of_aquila", "Ring of Aquila", null, null),
                new ItemRow(300, "recipe_unknown", null, null, null));
    }

    @Test
    void abilitiesAreMarkedAsTalentsByKey() throws IOException {
        List<AbilityRow> rows = CatalogSyncService.abilities(
                json("""
                        {"antimage_mana_break": {"dname": "Mana Break",
                                                 "img": "/apps/dota2/images/dota_react/abilities/antimage_mana_break.png"},
                         "special_bonus_attack_speed_20": {"dname": "+20 Attack Speed"}}
                        """),
                json("""
                        {"5003": "antimage_mana_break", "6000": "special_bonus_attack_speed_20", "7000": "missing_text"}
                        """));

        assertThat(rows).containsExactly(
                new AbilityRow(5003, "antimage_mana_break", "Mana Break", false,
                        "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/abilities/antimage_mana_break.png"),
                new AbilityRow(6000, "special_bonus_attack_speed_20", "+20 Attack Speed", true, null),
                new AbilityRow(7000, "missing_text", null, false, null));
    }

    @Test
    void patchesKeepIdNameAndReleaseDateAndSkipInvalidEntries() throws IOException {
        List<PatchRow> rows = CatalogSyncService.patches(json("""
                [{"name": "7.41", "date": "2026-03-24T00:50:59.580Z", "id": 60},
                 {"name": "6.70", "date": "2010-12-24T00:00:00Z", "id": 0},
                 {"name": "7.42", "date": "soon", "id": 61},
                 {"name": "7.41", "date": null, "id": 62},
                 {"name": "", "id": 63},
                 {"name": "7.43", "id": -1}]
                """));

        assertThat(rows).containsExactly(
                new PatchRow(0, "6.70", OffsetDateTime.parse("2010-12-24T00:00:00Z")),
                new PatchRow(60, "7.41", OffsetDateTime.parse("2026-03-24T00:50:59.580Z")),
                new PatchRow(61, "7.42", null));
    }

    @Test
    void syncWritesAllThreeCatalogs() throws IOException {
        CatalogRepository repository = mock(CatalogRepository.class);
        CatalogSyncService service = new CatalogSyncService(repository);

        var result = service.sync(new CatalogSyncService.Constants(
                json("{\"blink\": {\"dname\": \"Blink Dagger\"}}"),
                json("{\"1\": \"blink\"}"),
                json("{}"),
                json("{\"5003\": \"antimage_mana_break\"}"),
                json("[{\"name\": \"7.41\", \"id\": 60}]")));

        assertThat(result).isEqualTo(new CatalogSyncService.CatalogSyncResult(1, 1, 1));
        verify(repository).upsertItems(List.of(new ItemRow(1, "blink", "Blink Dagger", null, null)));
        verify(repository).upsertAbilities(List.of(new AbilityRow(5003, "antimage_mana_break", null, false, null)));
        verify(repository).upsertPatches(List.of(new PatchRow(60, "7.41", null)));
    }

    private JsonNode json(String text) throws IOException {
        return objectMapper.readTree(text);
    }
}
