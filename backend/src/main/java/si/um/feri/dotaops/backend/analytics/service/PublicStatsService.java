package si.um.feri.dotaops.backend.analytics.service;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicHeroStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsFilterOptions;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsPage;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamStats;
import si.um.feri.dotaops.backend.analytics.repository.PublicStatsRepository;
import si.um.feri.dotaops.backend.common.error.BadRequestException;

/**
 * The login-free stats tables ({@code docs/public-analytics-api.md}). Checks what bean validation cannot (sort key,
 * direction, time range) and applies the per-table defaults before the repository runs.
 */
@Service
public class PublicStatsService {

    public static final String DEFAULT_SORT = "games";
    public static final int HERO_DEFAULT_MIN_GAMES = 0;
    public static final int DEFAULT_MIN_GAMES = 1;

    private final PublicStatsRepository publicStatsRepository;

    public PublicStatsService(PublicStatsRepository publicStatsRepository) {
        this.publicStatsRepository = publicStatsRepository;
    }

    @Transactional(readOnly = true)
    public PublicStatsPage<PublicHeroStats> heroes(PublicStatsRequest request) {
        return publicStatsRepository.findHeroes(
                request.toQuery(PublicStatsRepository.HERO_SORTS, HERO_DEFAULT_MIN_GAMES));
    }

    @Transactional(readOnly = true)
    public PublicStatsPage<PublicPlayerStats> players(PublicStatsRequest request) {
        return publicStatsRepository.findPlayers(
                request.toQuery(PublicStatsRepository.PLAYER_SORTS, DEFAULT_MIN_GAMES));
    }

    @Transactional(readOnly = true)
    public PublicStatsPage<PublicTeamStats> teams(PublicStatsRequest request) {
        if (request.position() != null) {
            throw new BadRequestException("The teams table has no position filter.");
        }
        return publicStatsRepository.findTeams(request.toQuery(PublicStatsRepository.TEAM_SORTS, DEFAULT_MIN_GAMES));
    }

    @Transactional(readOnly = true)
    public PublicStatsFilterOptions filterOptions() {
        return publicStatsRepository.findFilterOptions();
    }

    /** The request parameters as bound; ranges are already checked by bean validation in the controller. */
    public record PublicStatsRequest(
            UUID tournamentId,
            OffsetDateTime from,
            OffsetDateTime to,
            Integer patchId,
            UUID teamId,
            Integer position,
            Integer minGames,
            String q,
            String sort,
            String direction,
            int page,
            int size
    ) {

        PublicStatsQuery toQuery(Map<String, String> sorts, int defaultMinGames) {
            if (from != null && to != null && from.isAfter(to)) {
                throw new BadRequestException("The start of the time range is after its end.");
            }
            String sortKey = sort == null || sort.isBlank() ? DEFAULT_SORT : sort.trim();
            if (!sorts.containsKey(sortKey)) {
                throw new BadRequestException("This table cannot be sorted by '" + sortKey + "'.");
            }
            boolean descending;
            if (direction == null || direction.isBlank() || "desc".equalsIgnoreCase(direction.trim())) {
                descending = true;
            } else if ("asc".equalsIgnoreCase(direction.trim())) {
                descending = false;
            } else {
                throw new BadRequestException("The sort direction must be 'asc' or 'desc'.");
            }
            String search = q == null || q.isBlank() ? null : q.trim();

            return new PublicStatsQuery(
                    tournamentId,
                    from,
                    to,
                    patchId,
                    teamId,
                    position,
                    minGames == null ? defaultMinGames : minGames,
                    search,
                    sortKey,
                    descending,
                    page,
                    size);
        }
    }
}
