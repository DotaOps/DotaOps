package si.um.feri.dotaops.backend.opendota.web;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.common.security.ClientIpAddressResolver;
import si.um.feri.dotaops.backend.opendota.service.LinkedMatchImportService;
import si.um.feri.dotaops.backend.opendota.service.LinkedMatchImportService.LinkGameCommand;

/** Organizer endpoints for linking OpenDota games to a series (#157). Retry and events stay under /api/match-imports. */
@RestController
@RequestMapping("/api/organizer/matches/{matchId}/games")
public class LinkedMatchImportController {

    private final LinkedMatchImportService linkedMatchImportService;
    private final ClientIpAddressResolver clientIpAddressResolver;

    public LinkedMatchImportController(
            LinkedMatchImportService linkedMatchImportService,
            ClientIpAddressResolver clientIpAddressResolver
    ) {
        this.linkedMatchImportService = linkedMatchImportService;
        this.clientIpAddressResolver = clientIpAddressResolver;
    }

    @GetMapping
    ResponseEntity<ApiResponse<List<LinkedMatchGameResponse>>> listGames(@PathVariable UUID matchId) {
        return ResponseEntity.ok(ApiResponse.of(linkedMatchImportService.listGames(matchId)
                .stream()
                .map(LinkedMatchGameResponse::from)
                .toList()));
    }

    @PostMapping
    ResponseEntity<ApiResponse<LinkedMatchGameResponse>> linkGame(
            @PathVariable UUID matchId,
            @Valid @RequestBody LinkMatchGameRequest request,
            HttpServletRequest servletRequest
    ) {
        var game = linkedMatchImportService.linkGame(
                matchId,
                new LinkGameCommand(request.dotaMatchId(), request.gameNumber(), request.radiantTeamId()),
                clientIpAddressResolver.resolve(servletRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(LinkedMatchGameResponse.from(game)));
    }

    @PostMapping("/series")
    ResponseEntity<ApiResponse<List<LinkedMatchGameResponse>>> linkSeries(
            @PathVariable UUID matchId,
            @Valid @RequestBody LinkMatchSeriesRequest request,
            HttpServletRequest servletRequest
    ) {
        var games = linkedMatchImportService.linkSeries(
                matchId,
                request.dotaMatchIds(),
                clientIpAddressResolver.resolve(servletRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(games.stream()
                .map(LinkedMatchGameResponse::from)
                .toList()));
    }

    @PutMapping("/{gameNumber}/sides")
    ResponseEntity<ApiResponse<LinkedMatchGameResponse>> pickSides(
            @PathVariable UUID matchId,
            @PathVariable int gameNumber,
            @Valid @RequestBody PickGameSidesRequest request,
            HttpServletRequest servletRequest
    ) {
        var game = linkedMatchImportService.pickSides(
                matchId,
                gameNumber,
                request.radiantTeamId(),
                clientIpAddressResolver.resolve(servletRequest));
        return ResponseEntity.ok(ApiResponse.of(LinkedMatchGameResponse.from(game)));
    }

    @DeleteMapping("/{gameNumber}")
    ResponseEntity<Void> unlinkGame(@PathVariable UUID matchId, @PathVariable int gameNumber) {
        linkedMatchImportService.unlinkGame(matchId, gameNumber);
        return ResponseEntity.noContent().build();
    }
}
