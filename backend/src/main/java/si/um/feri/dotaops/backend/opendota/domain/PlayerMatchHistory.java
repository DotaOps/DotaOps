package si.um.feri.dotaops.backend.opendota.domain;

import java.util.List;

/** Only the linked player's own statistics. A missing optional metric is never assumed to be zero. */
public record PlayerMatchHistory(List<Game> games, int skipped) {

    public record Game(
            long matchId,
            Long startTime,
            Integer heroId,
            boolean radiant,
            boolean won,
            int kills,
            int deaths,
            int assists,
            Integer goldPerMin,
            Integer xpPerMin,
            Integer lastHits,
            Integer denies,
            Integer netWorth,
            Integer heroDamage,
            Integer towerDamage,
            Integer heroHealing,
            Integer level,
            Integer duration
    ) {
    }
}
