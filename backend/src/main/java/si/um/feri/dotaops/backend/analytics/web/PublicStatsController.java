package si.um.feri.dotaops.backend.analytics.web;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.PublicHeroStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicPlayerStats;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsFilterOptions;
import si.um.feri.dotaops.backend.analytics.domain.PublicTeamStats;
import si.um.feri.dotaops.backend.analytics.service.PublicStatsService;
import si.um.feri.dotaops.backend.analytics.service.PublicStatsService.PublicStatsRequest;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * The login-free stats tables of the public analytics plan, phase 2 ({@code docs/public-analytics-api.md}). Only games
 * of public tournaments are counted; responses may be cached by browsers and proxies for a minute.
 */
@Validated
@RestController
@RequestMapping("/api/public/stats")
public class PublicStatsController {

    private static final CacheControl CACHE_CONTROL = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final PublicStatsService publicStatsService;

    public PublicStatsController(PublicStatsService publicStatsService) {
        this.publicStatsService = publicStatsService;
    }

    @GetMapping("/heroes")
    ResponseEntity<ApiResponse<PublicStatsTableResponse<PublicHeroStats>>> heroes(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Min(0) Integer patchId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) @Min(1) @Max(5) Integer position,
            @RequestParam(required = false) @Min(0) Integer minGames,
            @RequestParam(required = false) @Size(max = 60) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size
    ) {
        PublicStatsRequest request = new PublicStatsRequest(
                tournamentId, from, to, patchId, teamId, position, minGames, q, sort, direction, page, size);
        return cached(PublicStatsTableResponse.from(publicStatsService.heroes(request)));
    }

    @GetMapping("/players")
    ResponseEntity<ApiResponse<PublicStatsTableResponse<PublicPlayerStats>>> players(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Min(0) Integer patchId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) @Min(1) @Max(5) Integer position,
            @RequestParam(required = false) @Min(0) Integer minGames,
            @RequestParam(required = false) @Size(max = 60) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size
    ) {
        PublicStatsRequest request = new PublicStatsRequest(
                tournamentId, from, to, patchId, teamId, position, minGames, q, sort, direction, page, size);
        return cached(PublicStatsTableResponse.from(publicStatsService.players(request)));
    }

    /** The teams table has no position filter; a {@code position} parameter is rejected rather than ignored. */
    @GetMapping("/teams")
    ResponseEntity<ApiResponse<PublicStatsTableResponse<PublicTeamStats>>> teams(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) @Min(0) Integer patchId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) Integer position,
            @RequestParam(required = false) @Min(0) Integer minGames,
            @RequestParam(required = false) @Size(max = 60) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String direction,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size
    ) {
        PublicStatsRequest request = new PublicStatsRequest(
                tournamentId, from, to, patchId, teamId, position, minGames, q, sort, direction, page, size);
        return cached(PublicStatsTableResponse.from(publicStatsService.teams(request)));
    }

    @GetMapping("/filters")
    ResponseEntity<ApiResponse<PublicStatsFilterOptions>> filters() {
        return cached(publicStatsService.filterOptions());
    }

    private static <T> ResponseEntity<ApiResponse<T>> cached(T data) {
        return ResponseEntity.ok().cacheControl(CACHE_CONTROL).body(ApiResponse.of(data));
    }
}
