package si.um.feri.dotaops.backend.opendota.service;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.domain.MatchGameImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

import static org.assertj.core.api.Assertions.assertThat;

class RawRetentionPolicyTest {

    private static final PayloadProvenance CACHE = new PayloadProvenance(
            "cache",
            "matches/8123456789.json.gz",
            "ab".repeat(32),
            22,
            OffsetDateTime.parse("2026-12-04T15:00:00Z"));

    @Test
    void fullRetentionKeepsEverything() {
        NormalizedMatchImport normalized = normalized();

        assertThat(new RawRetentionPolicy(false).apply(normalized, CACHE)).isSameAs(normalized);
    }

    @Test
    void stubRetentionReplacesOnlyRawPayloadsWithProvenance() {
        NormalizedMatchImport stubbed = new RawRetentionPolicy(true).apply(normalized(), CACHE);

        assertThat(stubbed.matchGame().rawResponse())
                .contains("\"rawRetention\":\"stub\"")
                .contains("\"cacheKey\":\"matches/8123456789.json.gz\"")
                .contains("\"sha256\":\"" + "ab".repeat(32) + "\"")
                .contains("\"payloadVersion\":22")
                .doesNotContain("huge");
        assertThat(stubbed.matchGame().normalizedPayload()).isEqualTo("{\"source\":\"OPENDOTA\"}");
        assertThat(stubbed.matchGame().radiantWin()).isTrue();
        MatchPlayerImport player = stubbed.players().getFirst();
        assertThat(player.rawPlayer()).contains("\"playerSlot\":128").doesNotContain("huge");
        assertThat(player.kills()).isEqualTo(7);
        assertThat(player.items()).isEqualTo("{\"item_0\":1}");
    }

    private static NormalizedMatchImport normalized() {
        return new NormalizedMatchImport(
                new MatchGameImport(
                        "8123456789", 2400, null, null, true, 2, 1, 30, 20, "RADIANT",
                        "{\"huge\":\"raw payload\"}",
                        "{\"source\":\"OPENDOTA\"}"),
                List.of(new MatchPlayerImport(
                        111L, null, 1, 128, "DIRE", false, false, 7, 3, 10, 200, 5,
                        600, 700, 20000, 30000, 1000, 0, 25, 2400,
                        "{\"item_0\":1}",
                        "{\"huge\":\"raw player\"}")));
    }
}
