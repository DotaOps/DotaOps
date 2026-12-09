package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One game of the signed-in player, as the personal snapshot and recent form read it
 * (docs/reference/personal-analytics-snapshot-api.md). {@code gameKey} is the game's {@code match_games.id}, or the match id for
 * a legacy row without a game. {@code won} is null when the outcome is unknown; {@code playedAt} is null when the game
 * has no played-at time.
 */
public record PersonalGameFact(
        UUID gameKey,
        UUID matchGameId,
        String dotaMatchId,
        OffsetDateTime playedAt,
        boolean standalone,
        String tournamentName,
        String teamName,
        UUID heroId,
        Integer dotaHeroId,
        String heroName,
        String heroIconUrl,
        String side,
        Boolean won,
        int kills,
        int deaths,
        int assists,
        Integer goldPerMinute,
        Integer experiencePerMinute,
        Integer heroDamage,
        Integer durationSeconds,
        boolean parsed
) {
}
