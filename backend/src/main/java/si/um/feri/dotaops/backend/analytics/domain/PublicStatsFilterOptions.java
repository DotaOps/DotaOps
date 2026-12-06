package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** The filter values the public stats page offers, each taken only from games of the public dataset. */
public record PublicStatsFilterOptions(
        List<Tournament> tournaments,
        List<Patch> patches,
        List<Team> teams,
        List<Hero> heroes
) {

    public record Tournament(UUID id, String slug, String title, OffsetDateTime startsAt, String status) {
    }

    /** An OpenDota patch id; {@code name} is null when the patch catalog has no row for it. */
    public record Patch(int id, String name) {
    }

    public record Team(UUID id, String name, String tag, String slug, String logoUrl) {
    }

    /** A hero with at least one counted row; {@code name} is the localized name. */
    public record Hero(UUID id, Integer dotaHeroId, String name, String slug, String iconUrl) {
    }
}
