package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One of the signed-in player's games for Hero Analytics V2 (27. Nadgradi Hero Analytics na različico V2): the same
 * population as {@link PersonalGameFact}, with every per-game value the hero view compares and the hero's catalog
 * entry. {@code heroId} is null when the player row has no catalog hero; {@code dotaHeroId} then keeps the raw id from
 * the payload (null when the payload had none). A value the payload did not have is null, never zero.
 */
public record HeroGameFact(
        UUID gameKey,
        UUID matchGameId,
        String dotaMatchId,
        OffsetDateTime playedAt,
        boolean standalone,
        String tournamentName,
        UUID heroId,
        Integer dotaHeroId,
        String heroName,
        String heroSlug,
        String heroIconUrl,
        boolean heroActive,
        Boolean won,
        int kills,
        int deaths,
        int assists,
        Integer lastHits,
        Integer denies,
        Integer goldPerMinute,
        Integer experiencePerMinute,
        Integer netWorth,
        Integer heroDamage,
        Integer towerDamage,
        Integer heroHealing,
        Integer level,
        Integer durationSeconds,
        boolean parsed
) {
}
