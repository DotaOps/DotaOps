package si.um.feri.dotaops.backend.integration;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.analytics.repository.AnalyticsLookupRepository;
import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaHeroResponse;
import si.um.feri.dotaops.backend.opendota.service.HeroSyncService;
import si.um.feri.dotaops.backend.opendota.web.HeroSyncResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * #158 on Postgres: an empty catalog is filled from the source list, a second sync changes nothing, a changed hero is
 * updated, a hero the source drops is deactivated but kept, and a bad list leaves the catalog as it was. Each test
 * empties the catalog inside a transaction that is rolled back, so the shared database keeps its heroes.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class HeroCatalogIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private HeroSyncService heroSyncService;

    @Autowired
    private AnalyticsLookupRepository lookupRepository;

    @Test
    void anEmptyCatalogIsFilledAndASecondSyncChangesNothing() {
        inRolledBackTransaction(() -> {
            emptyCatalog();

            HeroSyncResponse first = sync(antiMage("Anti-Mage"), axe(), bane());
            List<Map<String, Object>> afterFirst = rows();
            HeroSyncResponse second = sync(antiMage("Anti-Mage"), axe(), bane());

            assertThat(first.insertedCount()).isEqualTo(3);
            assertThat(afterFirst).hasSize(3).allSatisfy(row -> assertThat(row.get("is_active")).isEqualTo(true));
            assertThat(second.insertedCount()).isZero();
            assertThat(second.updatedCount()).isZero();
            assertThat(second.unchangedCount()).isEqualTo(3);
            assertThat(second.deactivatedDotaHeroIds()).isEmpty();
            assertThat(second.changedCatalog()).isFalse();
            assertThat(rows()).as("ids, names and updated_at are untouched").isEqualTo(afterFirst);
            assertThat(lookupRepository.findHeroes(null)).hasSize(3);
            return null;
        });
    }

    @Test
    void aChangedHeroIsUpdatedAndADroppedHeroIsDeactivatedThenReactivated() {
        inRolledBackTransaction(() -> {
            emptyCatalog();
            sync(antiMage("Anti-Mage"), axe(), bane());

            HeroSyncResponse changed = sync(antiMage("Anti-Mage Renamed"), axe());

            assertThat(changed.updatedCount()).isOne();
            assertThat(changed.unchangedCount()).isOne();
            assertThat(changed.deactivatedDotaHeroIds()).containsExactly(3);
            assertThat(jdbcTemplate.queryForObject(
                    "select localized_name from public.heroes where dota_hero_id = 1", String.class))
                    .isEqualTo("Anti-Mage Renamed");
            assertThat(jdbcTemplate.queryForObject(
                    "select is_active from public.heroes where dota_hero_id = 3", Boolean.class))
                    .as("kept for old games, hidden from lookups").isFalse();
            assertThat(lookupRepository.findHeroes(null))
                    .extracting(AnalyticsLookupRepository.HeroLookup::dotaHeroId)
                    .containsExactlyInAnyOrder(1, 2);

            HeroSyncResponse back = sync(antiMage("Anti-Mage Renamed"), axe(), bane());

            assertThat(back.updatedCount()).as("Bane is active again").isOne();
            assertThat(lookupRepository.findHeroes(null)).hasSize(3);
            return null;
        });
    }

    @Test
    void duplicatesInTheSourceAreReportedAndStoredOnce() {
        inRolledBackTransaction(() -> {
            emptyCatalog();

            HeroSyncResponse response = sync(antiMage("Anti-Mage"), antiMage("Anti-Mage"), axe());

            assertThat(response.syncedCount()).isEqualTo(2);
            assertThat(response.duplicateDotaHeroIds()).containsExactly(1);
            assertThat(rows()).hasSize(2);
            return null;
        });
    }

    /** A partial or empty answer from the source must not shrink or half-update the catalog. */
    @Test
    void aBadOrEmptyListLeavesTheCatalogAsItWas() {
        inRolledBackTransaction(() -> {
            emptyCatalog();
            sync(antiMage("Anti-Mage"), axe(), bane());
            List<Map<String, Object>> before = rows();

            assertThatThrownBy(() -> sync()).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> sync(antiMage("Anti-Mage Renamed"),
                    new OpenDotaHeroResponse(2, "npc_dota_hero_axe", "", List.of(), null, null)))
                    .isInstanceOf(RuntimeException.class);

            assertThat(rows()).isEqualTo(before);
            return null;
        });
    }

    /** A sync links players imported while their hero was missing from the catalog. */
    @Test
    void aLateSyncLinksPlayersImportedWithAnUnknownHero() {
        inRolledBackTransaction(() -> {
            emptyCatalog();
            sync(antiMage("Anti-Mage"));
            UUID importId = jdbcTemplate.queryForObject(
                    "insert into public.match_imports (dota_match_id) values (?) returning id",
                    UUID.class,
                    String.valueOf(9_000_000_000L + Math.floorMod(System.nanoTime(), 1_000_000_000L)));
            jdbcTemplate.update(
                    """
                    insert into public.match_players (match_import_id, player_slot, dota_hero_id, steam_account_id)
                    values (?, 0, 2, '76561198000000002')
                    """,
                    importId);

            sync(antiMage("Anti-Mage"), axe());

            assertThat(jdbcTemplate.queryForObject(
                    """
                    select h.dota_hero_id
                    from public.match_players mp join public.heroes h on h.id = mp.hero_id
                    where mp.steam_account_id = '76561198000000002'
                    """,
                    Integer.class)).isEqualTo(2);
            return null;
        });
    }

    private HeroSyncResponse sync(OpenDotaHeroResponse... heroes) {
        return heroSyncService.syncHeroes(List.of(heroes), HeroCatalogSource.OPENDOTA);
    }

    /** Empties the catalog and what points at it; the surrounding transaction is rolled back. */
    private void emptyCatalog() {
        jdbcTemplate.execute("truncate public.heroes cascade");
    }

    private List<Map<String, Object>> rows() {
        return jdbcTemplate.queryForList(
                """
                select id, dota_hero_id, localized_name, is_active, source, updated_at
                from public.heroes
                order by dota_hero_id
                """);
    }

    private static OpenDotaHeroResponse antiMage(String localizedName) {
        return new OpenDotaHeroResponse(1, "npc_dota_hero_antimage", localizedName, List.of("Carry"), "agi", "Melee");
    }

    private static OpenDotaHeroResponse axe() {
        return new OpenDotaHeroResponse(2, "npc_dota_hero_axe", "Axe", List.of("Initiator"), "str", "Melee");
    }

    private static OpenDotaHeroResponse bane() {
        return new OpenDotaHeroResponse(3, "npc_dota_hero_bane", "Bane", List.of("Support"), "all", "Ranged");
    }
}
