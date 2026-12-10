package si.um.feri.dotaops.backend.integration;

import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository;
import si.um.feri.dotaops.backend.opendota.repository.CatalogRepository.CatalogState;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.Constants;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * On Postgres: empty catalogs read as incomplete, and after a sync the state holds the counts and patch ids that the
 * startup bootstrap compares with OpenDota's patch list. Runs in a rolled-back transaction, so the shared database
 * keeps its catalogs.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class CatalogBootstrapIntegrationTest extends PostgresIntegrationTestSupport {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private CatalogRepository catalogRepository;

    @Autowired
    private CatalogSyncService catalogSyncService;

    @Test
    void theStateFollowsTheCatalogs() {
        inRolledBackTransaction(() -> {
            jdbcTemplate.update("delete from public.items");
            jdbcTemplate.update("delete from public.abilities");
            jdbcTemplate.update("delete from public.patches");

            CatalogState empty = catalogRepository.catalogState();
            catalogSyncService.sync(constants());
            CatalogState filled = catalogRepository.catalogState();

            assertThat(empty.incomplete()).isTrue();
            assertThat(filled.incomplete()).isFalse();
            assertThat(filled.items()).isOne();
            assertThat(filled.abilities()).isOne();
            assertThat(filled.patchIds()).isEqualTo(Set.of(58, 59));
            return null;
        });
    }

    private static Constants constants() {
        try {
            return new Constants(
                    MAPPER.readTree("{\"blink\": {\"dname\": \"Blink Dagger\", \"cost\": 2250}}"),
                    MAPPER.readTree("{\"1\": \"blink\"}"),
                    MAPPER.readTree("{\"antimage_mana_break\": {\"dname\": \"Mana Break\"}}"),
                    MAPPER.readTree("{\"5003\": \"antimage_mana_break\"}"),
                    MAPPER.readTree("""
                            [
                              {"name": "7.38", "date": "2025-02-19T00:00:00Z", "id": 58},
                              {"name": "7.39", "date": "2025-05-22T00:00:00Z", "id": 59}
                            ]
                            """));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
