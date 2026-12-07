package si.um.feri.dotaops.backend.integration;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository.UpsertOutcome;
import si.um.feri.dotaops.backend.opendota.repository.HeroUpsertCommand;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class HeroRepositoryIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private HeroRepository heroRepository;

    @Test
    void uniqueDotaHeroIdPreventsDuplicateHeroRows() {
        int dotaHeroId = uniqueDotaHeroId();
        HeroUpsertCommand command = command(dotaHeroId, "Anti-Mage");

        heroRepository.upsert(command, HeroCatalogSource.OPENDOTA);

        assertThatThrownBy(() -> jdbcTemplate.update(
                """
                insert into public.heroes (dota_hero_id, name, localized_name, roles)
                values (?, ?, ?, '{}')
                """,
                dotaHeroId,
                "npc_dota_hero_duplicate",
                "Duplicate"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void upsertInsertsUpdatesOnlyOnChangeAndKeepsOneRowPerDotaHeroId() {
        int dotaHeroId = uniqueDotaHeroId();

        var inserted = heroRepository.upsert(command(dotaHeroId, "Anti-Mage"), HeroCatalogSource.OPENDOTA);
        var unchanged = heroRepository.upsert(command(dotaHeroId, "Anti-Mage"), HeroCatalogSource.OPENDOTA);
        var updated = heroRepository.upsert(command(dotaHeroId, "Anti-Mage Updated"), HeroCatalogSource.OPENDOTA);
        var resourced = heroRepository.upsert(command(dotaHeroId, "Anti-Mage Updated"), HeroCatalogSource.OPENDOTA_CACHE);

        assertThat(inserted).isEqualTo(UpsertOutcome.INSERTED);
        assertThat(unchanged).isEqualTo(UpsertOutcome.UNCHANGED);
        assertThat(updated).isEqualTo(UpsertOutcome.UPDATED);
        assertThat(resourced).as("a different source is a change").isEqualTo(UpsertOutcome.UPDATED);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.heroes where dota_hero_id = ?", Integer.class, dotaHeroId)).isOne();
        assertThat(heroRepository.findByDotaHeroId(dotaHeroId).orElseThrow().localizedName())
                .isEqualTo("Anti-Mage Updated");
    }

    @Test
    void upsertPersistsRolesAssetUrlsAndCatalogState() {
        int dotaHeroId = uniqueDotaHeroId();

        heroRepository.upsert(command(dotaHeroId, "Anti-Mage"), HeroCatalogSource.OPENDOTA);

        var hero = heroRepository.findByDotaHeroId(dotaHeroId).orElseThrow();
        assertThat(hero.roles()).containsExactly("Carry", "Escape");
        assertThat(hero.imageUrl()).endsWith("/antimage.png");
        assertThat(hero.iconUrl()).endsWith("/icons/antimage.png");
        Map<String, Object> state = jdbcTemplate.queryForMap(
                "select is_active, source, last_synced_at from public.heroes where dota_hero_id = ?", dotaHeroId);
        assertThat(state.get("is_active")).isEqualTo(true);
        assertThat(state.get("source")).isEqualTo("opendota");
        assertThat(state.get("last_synced_at")).isNotNull();
    }

    private static HeroUpsertCommand command(int dotaHeroId, String localizedName) {
        return new HeroUpsertCommand(
                dotaHeroId,
                "npc_dota_hero_antimage",
                localizedName,
                "antimage-" + dotaHeroId,
                List.of("Carry", "Escape"),
                "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/antimage.png",
                "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/antimage.png",
                "agi",
                "Melee");
    }

    private static int uniqueDotaHeroId() {
        return (int) Math.floorMod(java.util.UUID.randomUUID().getLeastSignificantBits(), 100_000) + 10_000;
    }
}
