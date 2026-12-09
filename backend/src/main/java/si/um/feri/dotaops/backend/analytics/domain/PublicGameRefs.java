package si.um.feri.dotaops.backend.analytics.domain;

import java.util.UUID;

/**
 * The small objects that the public games list and game page share ({@code docs/reference/public-analytics-api.md} section 10
 * and 12). Each carries only public fields: no account ids, no payloads.
 */
public final class PublicGameRefs {

    private PublicGameRefs() {
    }

    /** A hero from {@code heroes}; {@code name} is the localized name. */
    public record HeroRef(UUID id, Integer dotaHeroId, String name, String slug, String iconUrl, String imageUrl) {
    }

    /** A linked profile; {@code name} is the trimmed display name, else the nickname. */
    public record PlayerRef(UUID profileId, String name) {
    }

    public record TeamRef(UUID id, String name, String tag, String slug, String logoUrl) {
    }

    /** An OpenDota patch id; {@code name} is null when the patch catalog has no row for it. */
    public record PatchRef(int id, String name) {
    }

    public record TournamentRef(UUID id, String slug, String title) {
    }

    /** A series ({@code matches} row) as context of a game. */
    public record SeriesRef(
            UUID id,
            String stageName,
            String roundName,
            Integer roundNumber,
            Integer seriesNumber,
            Integer bestOf
    ) {
    }

    /**
     * An item from the {@code items} catalog. An id or key the catalog does not know keeps it, and the other fields
     * are null.
     */
    public record ItemRef(Integer id, String key, String name, Integer cost, String imageUrl) {
    }

    /** An ability from the {@code abilities} catalog, with the same rule for unknown ids. */
    public record AbilityRef(int id, String key, String name, Boolean isTalent, String imageUrl) {
    }
}
