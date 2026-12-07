package si.um.feri.dotaops.backend.opendota.repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.opendota.domain.Hero;
import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;

@Repository
public class HeroRepository {

    private final JdbcTemplate jdbcTemplate;

    public HeroRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean existsByDotaHeroId(int dotaHeroId) {
        Boolean exists = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.heroes
                  where dota_hero_id = ?
                )
                """,
                Boolean.class,
                dotaHeroId);

        return Boolean.TRUE.equals(exists);
    }

    public Optional<Hero> findByDotaHeroId(int dotaHeroId) {
        return jdbcTemplate.query(
                        selectSql() + """
                        where dota_hero_id = ?
                        limit 1
                        """,
                        this::mapHero,
                        dotaHeroId)
                .stream()
                .findFirst();
    }

    public int linkPreviouslyImportedHeroes() {
        return jdbcTemplate.update(
                """
                update public.match_players mp
                set hero_id = h.id, updated_at = now()
                from public.heroes h
                where mp.hero_id is null and mp.dota_hero_id = h.dota_hero_id
                """);
    }

    /** What a sync did to one hero. */
    public enum UpsertOutcome { INSERTED, UPDATED, UNCHANGED }

    /**
     * Inserts the hero, or updates it by {@code dota_hero_id} only when a field differs or it was inactive, so a
     * second sync of the same list changes no row. {@link #markSynced} records the confirmation separately.
     */
    public UpsertOutcome upsert(HeroUpsertCommand command, HeroCatalogSource source) {
        List<Boolean> written = jdbcTemplate.queryForList(
                """
                insert into public.heroes (
                  dota_hero_id,
                  name,
                  localized_name,
                  slug,
                  roles,
                  image_url,
                  icon_url,
                  primary_attr,
                  attack_type,
                  is_active,
                  source,
                  last_synced_at
                )
                values (?, ?, ?, ?, cast(? as text[]), ?, ?, ?, ?, true, ?, now())
                on conflict (dota_hero_id)
                do update set
                  name = excluded.name,
                  localized_name = excluded.localized_name,
                  slug = excluded.slug,
                  roles = excluded.roles,
                  image_url = excluded.image_url,
                  icon_url = excluded.icon_url,
                  primary_attr = excluded.primary_attr,
                  attack_type = excluded.attack_type,
                  is_active = true,
                  source = excluded.source,
                  updated_at = now()
                where (heroes.name, heroes.localized_name, heroes.slug, heroes.roles, heroes.image_url,
                       heroes.icon_url, heroes.primary_attr, heroes.attack_type, heroes.is_active, heroes.source)
                  is distinct from
                      (excluded.name, excluded.localized_name, excluded.slug, excluded.roles, excluded.image_url,
                       excluded.icon_url, excluded.primary_attr, excluded.attack_type, true, excluded.source)
                returning (xmax = 0)
                """,
                Boolean.class,
                command.dotaHeroId(),
                command.name(),
                command.localizedName(),
                command.slug(),
                command.roles().toArray(String[]::new),
                command.imageUrl(),
                command.iconUrl(),
                command.primaryAttr(),
                command.attackType(),
                source.databaseValue());
        if (written.isEmpty()) {
            return UpsertOutcome.UNCHANGED;
        }
        return Boolean.TRUE.equals(written.get(0)) ? UpsertOutcome.INSERTED : UpsertOutcome.UPDATED;
    }

    /** Records that the source listed these heroes just now. */
    public void markSynced(Collection<Integer> dotaHeroIds) {
        jdbcTemplate.update(
                "update public.heroes set last_synced_at = now() where dota_hero_id = any(?)",
                (Object) dotaHeroIds.toArray(Integer[]::new));
    }

    /** Deactivates the active heroes the source no longer lists and returns their Dota ids. */
    public List<Integer> deactivateAllExcept(Collection<Integer> listedDotaHeroIds) {
        return jdbcTemplate.queryForList(
                """
                update public.heroes
                set is_active = false, updated_at = now()
                where is_active and not (dota_hero_id = any(?))
                returning dota_hero_id
                """,
                Integer.class,
                (Object) listedDotaHeroIds.toArray(Integer[]::new));
    }

    /** How many heroes are active, and when the least recently confirmed one was last synced. */
    public CatalogState catalogState() {
        return jdbcTemplate.queryForObject(
                """
                select count(*) filter (where is_active)::integer as active_count,
                       min(last_synced_at) filter (where is_active) as oldest_sync
                from public.heroes
                """,
                (resultSet, rowNumber) -> new CatalogState(
                        resultSet.getInt("active_count"),
                        resultSet.getObject("oldest_sync", OffsetDateTime.class)));
    }

    public record CatalogState(int activeCount, OffsetDateTime oldestSync) {
    }

    private String selectSql() {
        return """
                select
                  id,
                  dota_hero_id,
                  name,
                  localized_name,
                  slug,
                  roles,
                  image_url,
                  icon_url,
                  created_at,
                  updated_at
                from public.heroes
                """;
    }

    private Hero mapHero(ResultSet resultSet, int rowNumber) throws SQLException {
        return new Hero(
                resultSet.getObject("id", UUID.class),
                resultSet.getInt("dota_hero_id"),
                resultSet.getString("name"),
                resultSet.getString("localized_name"),
                resultSet.getString("slug"),
                roles(resultSet.getArray("roles")),
                resultSet.getString("image_url"),
                resultSet.getString("icon_url"),
                resultSet.getObject("created_at", OffsetDateTime.class),
                resultSet.getObject("updated_at", OffsetDateTime.class));
    }

    private List<String> roles(Array roles) throws SQLException {
        if (roles == null) {
            return List.of();
        }

        Object array = roles.getArray();
        if (array instanceof String[] values) {
            return List.copyOf(Arrays.asList(values));
        }

        return List.of();
    }
}
