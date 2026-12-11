package si.um.feri.dotaops.backend.analytics.service;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Timeline;
import si.um.feri.dotaops.backend.analytics.domain.PublicGamePage;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameQuery;
import si.um.feri.dotaops.backend.analytics.repository.PublicGamesRepository;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;

/**
 * The public games list and game page ({@code docs/reference/public-analytics-api.md} sections 10-14). A game that is missing
 * and a game that is not public both answer "not found", so a private game's existence is not revealed.
 */
@Service
public class PublicGamesService {

    private final PublicGamesRepository publicGamesRepository;
    private final WinProbabilityModel winProbabilityModel;

    public PublicGamesService(PublicGamesRepository publicGamesRepository, WinProbabilityModel winProbabilityModel) {
        this.publicGamesRepository = publicGamesRepository;
        this.winProbabilityModel = winProbabilityModel;
    }

    @Transactional(readOnly = true)
    public PublicGamePage games(PublicGamesRequest request) {
        return publicGamesRepository.findGames(request.toQuery());
    }

    /** The game page; a FULL game's timeline gets the win probability line, scored from the stored arrays. */
    @Transactional(readOnly = true)
    public PublicGameDetail game(String dotaMatchId) {
        PublicGameDetail game = publicGamesRepository.findGame(dotaMatchId)
                .orElseThrow(() -> new ResourceNotFoundException("Game", "dotaMatchId", dotaMatchId));
        return withWinProbability(game, winProbabilityModel);
    }

    /** The game with the win probability line on its timeline; a game without a timeline is returned as it is. */
    static PublicGameDetail withWinProbability(PublicGameDetail game, WinProbabilityModel model) {
        Timeline timeline = game.timeline();
        if (timeline == null) {
            return game;
        }
        return game.withTimeline(timeline.withWinProbability(model.score(
                timeline.radiantGoldAdv(), timeline.radiantXpAdv(), game.objectives())));
    }

    /** The list parameters as the controller received them (bean validation already checked ranges). */
    public record PublicGamesRequest(
            UUID tournamentId,
            UUID seriesId,
            UUID teamId,
            UUID profileId,
            UUID heroId,
            OffsetDateTime from,
            OffsetDateTime to,
            Integer patchId,
            int page,
            int size
    ) {

        PublicGameQuery toQuery() {
            if (from != null && to != null && from.isAfter(to)) {
                throw new BadRequestException("The start of the time range is after its end.");
            }
            return new PublicGameQuery(
                    tournamentId, seriesId, teamId, profileId, heroId, from, to, patchId, page, size);
        }
    }
}
