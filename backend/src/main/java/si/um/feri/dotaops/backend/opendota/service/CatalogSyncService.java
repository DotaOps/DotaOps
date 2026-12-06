package si.um.feri.dotaops.backend.opendota.service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.AbilityRow;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.ItemRow;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.PatchRow;

/**
 * Fills the item, ability and patch catalogs (V42) from OpenDota's constants. The {@code item_ids} and
 * {@code ability_ids} maps decide which ids exist; names, costs and images come from {@code items} and
 * {@code abilities} by key and stay null when the key has none. Entries that fail validation are skipped.
 */
@Service
public class CatalogSyncService {

    static final String IMAGE_BASE_URL = "https://cdn.cloudflare.steamstatic.com";
    private static final Pattern ITEM_KEY = Pattern.compile("[a-z0-9_]{1,80}");
    private static final Pattern ABILITY_KEY = Pattern.compile("[a-z0-9_]{1,120}");
    private static final Pattern IMAGE_PATH = Pattern.compile("/apps/dota2/images/[A-Za-z0-9_/]{1,200}\\.png");
    private static final String TALENT_PREFIX = "special_bonus_";

    private final CatalogRepository catalogRepository;

    public CatalogSyncService(CatalogRepository catalogRepository) {
        this.catalogRepository = catalogRepository;
    }

    @Transactional
    public CatalogSyncResult sync(Constants constants) {
        List<ItemRow> items = items(constants.items(), constants.itemIds());
        List<AbilityRow> abilities = abilities(constants.abilities(), constants.abilityIds());
        List<PatchRow> patches = patches(constants.patches());
        catalogRepository.upsertItems(items);
        catalogRepository.upsertAbilities(abilities);
        catalogRepository.upsertPatches(patches);
        return new CatalogSyncResult(items.size(), abilities.size(), patches.size());
    }

    static List<ItemRow> items(JsonNode items, JsonNode itemIds) {
        List<ItemRow> rows = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (Map.Entry<String, JsonNode> entry : itemIds.properties()) {
            Integer id = positiveId(entry.getKey());
            String key = entry.getValue().isTextual() ? entry.getValue().asText() : null;
            if (id == null || key == null || !ITEM_KEY.matcher(key).matches() || !keys.add(key)) {
                continue;
            }
            JsonNode item = items.path(key);
            JsonNode cost = item.path("cost");
            rows.add(new ItemRow(
                    id,
                    key,
                    text(item.path("dname"), 120),
                    cost.isIntegralNumber() && cost.canConvertToInt() && cost.asInt() >= 0 ? cost.asInt() : null,
                    imageUrl(item.path("img"))));
        }
        rows.sort(Comparator.comparingInt(ItemRow::dotaItemId));
        return rows;
    }

    static List<AbilityRow> abilities(JsonNode abilities, JsonNode abilityIds) {
        List<AbilityRow> rows = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (Map.Entry<String, JsonNode> entry : abilityIds.properties()) {
            Integer id = positiveId(entry.getKey());
            String key = entry.getValue().isTextual() ? entry.getValue().asText() : null;
            if (id == null || key == null || !ABILITY_KEY.matcher(key).matches() || !keys.add(key)) {
                continue;
            }
            JsonNode ability = abilities.path(key);
            rows.add(new AbilityRow(
                    id,
                    key,
                    text(ability.path("dname"), 200),
                    key.startsWith(TALENT_PREFIX),
                    imageUrl(ability.path("img"))));
        }
        rows.sort(Comparator.comparingInt(AbilityRow::dotaAbilityId));
        return rows;
    }

    static List<PatchRow> patches(JsonNode patches) {
        List<PatchRow> rows = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (JsonNode patch : patches) {
            JsonNode id = patch.path("id");
            String name = text(patch.path("name"), 20);
            if (!id.isIntegralNumber() || !id.canConvertToInt() || id.asInt() < 0 || name == null
                    || !ids.add(id.asInt()) || !names.add(name)) {
                continue;
            }
            rows.add(new PatchRow(id.asInt(), name, timestamp(patch.path("date"))));
        }
        rows.sort(Comparator.comparingInt(PatchRow::dotaPatchId));
        return rows;
    }

    private static Integer positiveId(String text) {
        try {
            int id = Integer.parseInt(text);
            return id > 0 ? id : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static String text(JsonNode value, int maxLength) {
        if (!value.isTextual()) {
            return null;
        }
        String text = value.asText().strip();
        return text.isEmpty() || text.length() > maxLength ? null : text;
    }

    /** OpenDota gives image paths on Valve's CDN, sometimes with a cache-busting query; the query is dropped. */
    private static String imageUrl(JsonNode img) {
        if (!img.isTextual()) {
            return null;
        }
        String path = img.asText();
        int query = path.indexOf('?');
        path = query < 0 ? path : path.substring(0, query);
        return IMAGE_PATH.matcher(path).matches() ? IMAGE_BASE_URL + path : null;
    }

    private static OffsetDateTime timestamp(JsonNode value) {
        if (!value.isTextual()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.asText());
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    /** The five OpenDota constants bodies, parsed: objects for the first four, an array for the patches. */
    public record Constants(JsonNode items, JsonNode itemIds, JsonNode abilities, JsonNode abilityIds, JsonNode patches) {
    }

    public record CatalogSyncResult(int items, int abilities, int patches) {
    }
}
