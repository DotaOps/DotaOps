package si.um.feri.dotaops.backend.integration;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaMatchNormalizationService;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V39 advanced metrics (#170) and the V42 game-page data: stored from a real parsed payload, idempotent on reimport,
 * cleared when unparsed.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class AdvancedMetricsIntegrationTest extends PostgresIntegrationTestSupport {

    private static final long TI_GRAND_FINAL_GAME = 8960991322L;

    @Autowired
    private MatchImportRepository matchImportRepository;

    @Autowired
    private OpenDotaMatchNormalizationService normalizer;

    @Autowired
    private OpenDotaClient client;

    @Test
    void parsedGameStoresAdvancedMetricsAndReimportReplacesInsteadOfDuplicating() {
        inRolledBackTransaction(() -> {
            ensureFixtureHeroes();
            UUID requestedBy = upsertProfile(UUID.randomUUID(), "admin");
            UUID importId = matchImportRepository.createQueued(numericDotaMatchId(), requestedBy).id();
            NormalizedMatchImport parsed = normalize(fixture());

            matchImportRepository.markReady(importId, parsed).orElseThrow();
            Map<String, Object> first = snapshot(importId);
            matchImportRepository.markReady(importId, parsed).orElseThrow();
            Map<String, Object> second = snapshot(importId);

            assertThat(first.get("parse_version")).isEqualTo(22);
            assertThat(first.get("normalizer_version")).isEqualTo(3);
            assertThat(first.get("first_blood")).isEqualTo(79);
            assertThat(first.get("positioned")).isEqualTo(10L);
            assertThat(first.get("positions")).isEqualTo(15L);
            assertThat(first.get("with_laning")).isEqualTo(10L);
            assertThat(first.get("with_benchmarks")).isEqualTo(10L);
            assertThat(first.get("draft")).isEqualTo((long) parsed.advanced().draft().size());
            assertThat(first.get("picks")).isEqualTo(10L);
            assertThat(first.get("objectives")).isEqualTo((long) parsed.advanced().objectives().size());
            assertThat(first.get("patch_id")).isEqualTo(60);
            assertThat(first.get("gold_adv_minutes")).isEqualTo(65);
            assertThat(first.get("xp_adv_minutes")).isEqualTo(65);
            assertThat(first.get("timelines")).isEqualTo(10L);
            assertThat(first.get("full_timelines")).isEqualTo(10L);
            assertThat(first.get("purchases")).isEqualTo(705L);
            assertThat(first.get("kills")).isEqualTo(64L);
            assertThat(first.get("kills_with_victim")).as("every victim resolves to a player of the game").isEqualTo(64L);
            assertThat(first.get("kills_on_own_side")).isEqualTo(0L);
            assertThat(first.get("teamfights")).isEqualTo(7L);
            assertThat(first.get("first_fight")).isEqualTo("772:816:5:1892:1971");
            assertThat(second).as("reimport gives the same rows").isEqualTo(first);
            return null;
        });
    }

    @Test
    void unparsedReimportClearsAdvancedValuesInsteadOfLeavingStaleOnes() {
        inRolledBackTransaction(() -> {
            ensureFixtureHeroes();
            UUID requestedBy = upsertProfile(UUID.randomUUID(), "admin");
            UUID importId = matchImportRepository.createQueued(numericDotaMatchId(), requestedBy).id();
            OpenDotaRawMatchResponse match = fixture();
            matchImportRepository.markReady(importId, normalize(match)).orElseThrow();

            ObjectNode unparsed = match.rawPayload().deepCopy();
            unparsed.remove("version");
            matchImportRepository.markReady(
                    importId,
                    normalize(client.parseMatch(TI_GRAND_FINAL_GAME, unparsed.toString()))).orElseThrow();
            Map<String, Object> after = snapshot(importId);

            assertThat(after.get("parse_version")).isNull();
            assertThat(after.get("first_blood")).isNull();
            assertThat(after.get("positioned")).isEqualTo(0L);
            assertThat(after.get("with_laning")).isEqualTo(0L);
            assertThat(after.get("draft")).isEqualTo(0L);
            assertThat(after.get("objectives")).isEqualTo(0L);
            assertThat(after.get("with_benchmarks")).as("benchmarks come from basic stats").isEqualTo(10L);
            assertThat(after.get("patch_id")).as("the patch comes from the start time").isEqualTo(60);
            assertThat(after.get("gold_adv_minutes")).isNull();
            assertThat(after.get("timelines")).isEqualTo(0L);
            assertThat(after.get("kills")).isEqualTo(0L);
            assertThat(after.get("teamfights")).isEqualTo(0L);
            return null;
        });
    }

    private Map<String, Object> snapshot(UUID importId) {
        return jdbcTemplate.queryForMap(
                """
                select mg.opendota_parse_version as parse_version,
                       mg.analytics_normalizer_version::int as normalizer_version,
                       mg.first_blood_seconds as first_blood,
                       (select count(*) from public.match_players mp
                         where mp.match_game_id = mg.id and mp.position is not null) as positioned,
                       (select coalesce(sum(mp.position), 0) from public.match_players mp
                         where mp.match_game_id = mg.id and mp.is_radiant) as positions,
                       (select count(*) from public.match_players mp
                         where mp.match_game_id = mg.id and mp.gold_10 is not null
                           and mp.observers_placed is not null and mp.teamfight_participation is not null)
                         as with_laning,
                       (select count(*) from public.match_players mp
                         where mp.match_game_id = mg.id and mp.benchmarks <> '{}'::jsonb) as with_benchmarks,
                       (select count(*) from public.match_game_draft d where d.match_game_id = mg.id) as draft,
                       (select count(*) from public.match_game_draft d
                         where d.match_game_id = mg.id and d.is_pick) as picks,
                       (select count(*) from public.match_game_objectives o
                         where o.match_game_id = mg.id) as objectives,
                       mg.patch_id,
                       cardinality(mg.radiant_gold_adv) as gold_adv_minutes,
                       cardinality(mg.radiant_xp_adv) as xp_adv_minutes,
                       (select count(*) from public.match_player_timelines t where t.match_game_id = mg.id) as timelines,
                       (select count(*) from public.match_player_timelines t
                         where t.match_game_id = mg.id and cardinality(t.gold_t) = 65 and cardinality(t.xp_t) = 65
                           and cardinality(t.lh_t) = 65 and cardinality(t.dn_t) = 65
                           and cardinality(t.ability_upgrade_ids) > 0) as full_timelines,
                       (select coalesce(sum(cardinality(t.purchase_item_keys)), 0) from public.match_player_timelines t
                         where t.match_game_id = mg.id) as purchases,
                       (select count(*) from public.match_game_kills k where k.match_game_id = mg.id) as kills,
                       (select count(*) from public.match_game_kills k
                         where k.match_game_id = mg.id and k.victim_slot is not null) as kills_with_victim,
                       (select count(*) from public.match_game_kills k
                         where k.match_game_id = mg.id and (k.victim_slot < 128) = (k.killer_slot < 128))
                         as kills_on_own_side,
                       (select count(*) from public.match_game_teamfights f where f.match_game_id = mg.id) as teamfights,
                       (select f.start_seconds || ':' || f.end_seconds || ':' || f.deaths || ':'
                               || f.radiant_gold_delta || ':' || f.dire_gold_delta
                          from public.match_game_teamfights f where f.match_game_id = mg.id and f.seq = 0) as first_fight,
                       (select string_agg(mp.player_slot || ':' || coalesce(mp.position::text, '-')
                                          || ':' || coalesce(mp.stun_seconds::text, '-'), ',' order by mp.player_slot)
                          from public.match_players mp where mp.match_game_id = mg.id) as player_values
                from public.match_imports mi
                join public.match_games mg on mg.id = mi.match_game_id
                where mi.id = ?
                """,
                importId);
    }

    private NormalizedMatchImport normalize(OpenDotaRawMatchResponse match) {
        try {
            return normalizer.normalize(Long.toString(TI_GRAND_FINAL_GAME), match);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * The fixture's ten heroes under their internal names, which the kill log names its victims by. A fresh database
     * (CI) does not have them; the rolled-back transaction removes them again.
     */
    private void ensureFixtureHeroes() {
        Map.of(2, "axe", 3, "bane", 8, "juggernaut", 9, "mirana", 54, "life_stealer", 55, "dark_seer", 74, "invoker",
                        86, "rubick", 120, "pangolier", 123, "hoodwink")
                .forEach((dotaHeroId, name) -> jdbcTemplate.update(
                        """
                        insert into public.heroes (dota_hero_id, name, localized_name)
                        values (?, ?, ?)
                        on conflict (dota_hero_id) do update set name = excluded.name
                        """,
                        dotaHeroId,
                        "npc_dota_hero_" + name,
                        name));
    }

    private OpenDotaRawMatchResponse fixture() {
        try (InputStream gzip = new GZIPInputStream(Objects.requireNonNull(getClass().getResourceAsStream(
                "/opendota/replay-fixtures/matches/" + TI_GRAND_FINAL_GAME + ".json.gz")))) {
            return client.parseMatch(TI_GRAND_FINAL_GAME, new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String numericDotaMatchId() {
        long value = Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 1_000_000_000_000_000_000L);
        return Long.toString(value + 1_000_000_000L);
    }
}
