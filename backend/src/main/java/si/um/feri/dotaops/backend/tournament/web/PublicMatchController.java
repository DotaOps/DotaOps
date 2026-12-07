package si.um.feri.dotaops.backend.tournament.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.tournament.dto.PublicMatchDetailResponse;
import si.um.feri.dotaops.backend.tournament.service.PublicTournamentService;

/** The public path of one match (series), #154. Match and team pages (#173, #177) build on it. */
@RestController
@RequestMapping("/api/public/matches")
public class PublicMatchController {

    private final PublicTournamentService publicTournamentService;

    public PublicMatchController(PublicTournamentService publicTournamentService) {
        this.publicTournamentService = publicTournamentService;
    }

    @GetMapping("/{matchId}")
    ApiResponse<PublicMatchDetailResponse> getMatch(@PathVariable UUID matchId) {
        return ApiResponse.of(publicTournamentService.getMatch(matchId));
    }
}
