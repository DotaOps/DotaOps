package si.um.feri.dotaops.backend.analytics.domain;

import java.util.UUID;

/** One player row of a team in one of its games: who played for the team then, not who is on it now. */
public record TeamPlayerFact(
        UUID matchGameId,
        UUID profileId,
        String displayName,
        UUID heroId,
        Integer dotaHeroId,
        String heroName,
        String heroIconUrl,
        int kills,
        int deaths,
        int assists,
        Integer goldPerMinute,
        Integer experiencePerMinute
) {
}
