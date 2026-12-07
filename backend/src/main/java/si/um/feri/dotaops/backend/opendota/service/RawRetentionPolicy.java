package si.um.feri.dotaops.backend.opendota.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.MatchPayloadProperties;
import si.um.feri.dotaops.backend.opendota.domain.MatchGameImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

/**
 * Decides how much raw OpenDota data the database keeps (plan decision 7). With {@code full} retention, nothing
 * changes. With {@code stub} retention, the raw game and player payloads are replaced by a provenance stub that
 * points at the cache file and its SHA-256: a parsed game is about 350 KB of raw JSON, which the free-plan demo
 * database cannot hold for a season. Normalized columns are never touched, and nothing in the application reads
 * the raw columns.
 */
@Component
public class RawRetentionPolicy {

    private final boolean stub;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public RawRetentionPolicy(MatchPayloadProperties properties) {
        this(properties.stubRawPayloads());
    }

    RawRetentionPolicy(boolean stub) {
        this.stub = stub;
    }

    public String retention() {
        return stub ? "stub" : "full";
    }

    public NormalizedMatchImport apply(NormalizedMatchImport normalized, PayloadProvenance provenance) {
        if (!stub) {
            return normalized;
        }

        MatchGameImport game = normalized.matchGame();
        MatchGameImport stubbedGame = new MatchGameImport(
                game.dotaMatchId(),
                game.durationSeconds(),
                game.startedAt(),
                game.finishedAt(),
                game.radiantWin(),
                game.gameMode(),
                game.lobbyType(),
                game.radiantScore(),
                game.direScore(),
                game.winnerSide(),
                provenanceJson(provenance),
                game.normalizedPayload());

        return new NormalizedMatchImport(
                stubbedGame,
                normalized.players().stream()
                        .map(player -> stubPlayer(player, provenance))
                        .toList(),
                normalized.advanced());
    }

    /** Provenance as stored in {@code match_imports.metadata} and, with stub retention, in place of the raw payload. */
    public String provenanceJson(PayloadProvenance provenance) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("rawRetention", retention());
        node.put("payloadSource", provenance.source());
        putIfPresent(node, "cacheKey", provenance.cacheKey());
        putIfPresent(node, "sha256", provenance.sha256());
        if (provenance.payloadVersion() != null) {
            node.put("payloadVersion", provenance.payloadVersion());
        }

        if (provenance.fetchedAt() != null) {
            node.put("fetchedAt", provenance.fetchedAt().toString());
        }

        return node.toString();
    }

    private MatchPlayerImport stubPlayer(MatchPlayerImport player, PayloadProvenance provenance) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("rawRetention", "stub");
        node.put("playerSlot", player.playerSlot());
        putIfPresent(node, "cacheKey", provenance.cacheKey());

        return new MatchPlayerImport(
                player.dotaAccountId(),
                player.steamAccountId(),
                player.dotaHeroId(),
                player.playerSlot(),
                player.teamSide(),
                player.radiant(),
                player.winner(),
                player.kills(),
                player.deaths(),
                player.assists(),
                player.lastHits(),
                player.denies(),
                player.goldPerMinute(),
                player.experiencePerMinute(),
                player.netWorth(),
                player.heroDamage(),
                player.towerDamage(),
                player.heroHealing(),
                player.level(),
                player.durationSeconds(),
                player.items(),
                node.toString());
    }

    private static void putIfPresent(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }
}
