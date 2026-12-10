package si.um.feri.dotaops.backend.opendota.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Upserts the item, ability and patch catalogs (V42) by their OpenDota ids. Rows are never deleted: a game may still
 * reference an id that a later constants file dropped.
 */
@Repository
public class CatalogRepository {

    private final JdbcTemplate jdbcTemplate;

    public CatalogRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsertItems(List<ItemRow> items) {
        jdbcTemplate.batchUpdate(
                """
                insert into public.items (dota_item_id, key, name, cost, image_url)
                values (?, ?, ?, ?, ?)
                on conflict (dota_item_id) do update
                set key = excluded.key,
                    name = excluded.name,
                    cost = excluded.cost,
                    image_url = excluded.image_url
                where (items.key, items.name, items.cost, items.image_url)
                  is distinct from (excluded.key, excluded.name, excluded.cost, excluded.image_url)
                """,
                items.stream()
                        .map(item -> new Object[] {item.dotaItemId(), item.key(), item.name(), item.cost(), item.imageUrl()})
                        .toList());
    }

    public void upsertAbilities(List<AbilityRow> abilities) {
        jdbcTemplate.batchUpdate(
                """
                insert into public.abilities (dota_ability_id, key, name, is_talent, image_url)
                values (?, ?, ?, ?, ?)
                on conflict (dota_ability_id) do update
                set key = excluded.key,
                    name = excluded.name,
                    is_talent = excluded.is_talent,
                    image_url = excluded.image_url
                where (abilities.key, abilities.name, abilities.is_talent, abilities.image_url)
                  is distinct from (excluded.key, excluded.name, excluded.is_talent, excluded.image_url)
                """,
                abilities.stream()
                        .map(ability -> new Object[] {
                                ability.dotaAbilityId(), ability.key(), ability.name(), ability.talent(), ability.imageUrl()})
                        .toList());
    }

    public void upsertPatches(List<PatchRow> patches) {
        jdbcTemplate.batchUpdate(
                """
                insert into public.patches (dota_patch_id, name, released_at)
                values (?, ?, ?)
                on conflict (dota_patch_id) do update
                set name = excluded.name,
                    released_at = excluded.released_at
                where (patches.name, patches.released_at) is distinct from (excluded.name, excluded.released_at)
                """,
                patches.stream()
                        .map(patch -> new Object[] {patch.dotaPatchId(), patch.name(), patch.releasedAt()})
                        .toList());
    }

    /** How full the catalogs are: the item and ability counts and every patch id they hold. */
    public CatalogState catalogState() {
        Long items = jdbcTemplate.queryForObject("select count(*) from public.items", Long.class);
        Long abilities = jdbcTemplate.queryForObject("select count(*) from public.abilities", Long.class);
        Set<Integer> patchIds = Set.copyOf(jdbcTemplate.queryForList(
                "select dota_patch_id from public.patches", Integer.class));
        return new CatalogState(items == null ? 0 : items, abilities == null ? 0 : abilities, patchIds);
    }

    public record CatalogState(long items, long abilities, Set<Integer> patchIds) {

        /** True when any of the three catalogs has no rows. */
        public boolean incomplete() {
            return items == 0 || abilities == 0 || patchIds.isEmpty();
        }
    }

    public record ItemRow(int dotaItemId, String key, String name, Integer cost, String imageUrl) {
    }

    public record AbilityRow(int dotaAbilityId, String key, String name, boolean talent, String imageUrl) {
    }

    public record PatchRow(int dotaPatchId, String name, OffsetDateTime releasedAt) {
    }
}
