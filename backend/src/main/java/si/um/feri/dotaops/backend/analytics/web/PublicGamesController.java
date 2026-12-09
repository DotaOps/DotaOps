package si.um.feri.dotaops.backend.analytics.web;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail;
import si.um.feri.dotaops.backend.analytics.service.PublicGamesService;
import si.um.feri.dotaops.backend.analytics.service.PublicGamesService.PublicGamesRequest;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * The login-free games list and game page of the public analytics plan, phase 3 ({@code docs/reference/public-analytics-api.md}
 * sections 10-14). Only games of public tournaments are shown; responses may be cached for a minute.
 */
@Validated
@RestController
@RequestMapping("/api/public/games")
public class PublicGamesController {

    private static final CacheControl CACHE_CONTROL = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final PublicGamesService publicGamesService;

    public PublicGamesController(PublicGamesService publicGamesService) {
        this.publicGamesService = publicGamesService;
    }

    @GetMapping
    ResponseEntity<ApiResponse<PublicGamesListResponse>> games(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(required = false) UUID seriesId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Min(0) Integer patchId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(200) int size
    ) {
        PublicGamesRequest request = new PublicGamesRequest(
                tournamentId, seriesId, teamId, profileId, heroId, from, to, patchId, page, size);
        return cached(PublicGamesListResponse.from(publicGamesService.games(request)));
    }

    @GetMapping("/{dotaMatchId}")
    ResponseEntity<ApiResponse<PublicGameDetail>> game(
            @PathVariable @Pattern(regexp = "[0-9]{1,20}") String dotaMatchId
    ) {
        return cached(publicGamesService.game(dotaMatchId));
    }

    private static <T> ResponseEntity<ApiResponse<T>> cached(T data) {
        return ResponseEntity.ok().cacheControl(CACHE_CONTROL).body(ApiResponse.of(data));
    }
}
