package si.um.feri.dotaops.backend.analytics.service;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicHeroDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicHeroStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsFilterOptions;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsPage;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamStats;
import si.um.feri.dotaops.backend.analytics.repository.PublicDetailRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicStatsRepository;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;

/**
 * The login-free stats tables and the hero, player and team pages ({@code docs/reference/public-analytics-api.md}). Checks what
 * bean validation cannot (sort key, direction, time range) and applies the per-table defaults before the repository
 * runs. A page exists only for an entity with a public trace; anything else is a {@code 404}, so private profiles and
 * teams are never revealed.
 */
@Service
public class PublicStatsService {

    public static final String DEFAULT_SORT = "games";
    public static final int HERO_DEFAULT_MIN_GAMES = 0;
    public static final int DEFAULT_MIN_GAMES = 1;

    private final PublicStatsRepository publicStatsRepository;
    private final PublicDetailRepository publicDetailRepository;

    public PublicStatsService(
            PublicStatsRepository publicStatsRepository,
            PublicDetailRepository publicDetailRepository
    ) {
        this.publicStatsRepository = publicStatsRepository;
        this.publicDetailRepository = publicDetailRepository;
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

    @Transactional(readOnly = true)
    public PublicHeroDetail hero(String slug, PublicDetailRequest request) {
        PublicStatsQuery query = request.toQuery(null);
        PublicHeroDetail.Hero hero = publicDetailRepository.findPublicHero(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Hero", "slug", slug));
        return publicDetailRepository.findHeroDetail(hero, query);
    }

    @Transactional(readOnly = true)
    public PublicPlayerDetail player(UUID profileId, PublicDetailRequest request) {
        PublicStatsQuery query = request.toQuery(null);
        PlayerRef player = publicDetailRepository.findPublicPlayer(profileId)
                .orElseThrow(() -> new ResourceNotFoundException("Player", "profileId", profileId));
        return publicDetailRepository.findPlayerDetail(player, query);
    }

    /** The team's scope is its own games, as the teams table with {@code teamId}. */
    @Transactional(readOnly = true)
    public PublicTeamDetail team(String slug, PublicDetailRequest request) {
        request.toQuery(null); // checks the time range before the lookup, as for heroes and players
        TeamRef team = publicDetailRepository.findPublicTeam(slug)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "slug", slug));
        return publicDetailRepository.findTeamDetail(team, request.toQuery(team.id()));
    }

    /** The game filters of a detail page; the table-only parameters do not apply there. */
    public record PublicDetailRequest(UUID tournamentId, OffsetDateTime from, OffsetDateTime to, Integer patchId) {

        PublicStatsQuery toQuery(UUID teamId) {
            if (from != null && to != null && from.isAfter(to)) {
                throw new BadRequestException("The start of the time range is after its end.");
            }
            return new PublicStatsQuery(tournamentId, from, to, patchId, teamId, null, 0, null, DEFAULT_SORT, true, 0, 1);
        }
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
