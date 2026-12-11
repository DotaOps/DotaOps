package si.um.feri.dotaops.backend.analytics.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail;
import si.um.feri.dotaops.backend.analytics.repository.PublicGamesRepository;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;

/**
 * The signed-in player's own game page ({@code docs/reference/own-game-api.md}): any game they played in, their
 * imported games outside a tournament included, in the shape of the public game page. A game they did not play in
 * answers "not found", the same as a missing one.
 */
@Service
public class OwnGameService {

    private final PublicGamesRepository publicGamesRepository;
    private final WinProbabilityModel winProbabilityModel;
    private final CurrentUserProvider currentUserProvider;

    public OwnGameService(
            PublicGamesRepository publicGamesRepository,
            WinProbabilityModel winProbabilityModel,
            CurrentUserProvider currentUserProvider
    ) {
        this.publicGamesRepository = publicGamesRepository;
        this.winProbabilityModel = winProbabilityModel;
        this.currentUserProvider = currentUserProvider;
    }

    @Transactional(readOnly = true)
    public PublicGameDetail game(String dotaMatchId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Player profile role is required.");
        }

        PublicGameDetail game = publicGamesRepository.findOwnGame(dotaMatchId, actor.profileId())
                .orElseThrow(() -> new ResourceNotFoundException("Game", "dotaMatchId", dotaMatchId));
        return PublicGamesService.withWinProbability(game, winProbabilityModel);
    }
}
