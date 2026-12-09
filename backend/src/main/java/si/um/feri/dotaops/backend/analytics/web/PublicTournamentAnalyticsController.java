package si.um.feri.dotaops.backend.analytics.web;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics;
import si.um.feri.dotaops.backend.analytics.service.PublicTournamentAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * Tournament Analytics V1 of one public tournament ({@code docs/reference/public-analytics-api.md} section 22, 32. Implementiraj
 * Tournament Analytics V1). No login; a tournament that is not public answers 404, as in the tournament list.
 */
@RestController
@Validated
@RequestMapping("/api/public/tournaments")
public class PublicTournamentAnalyticsController {

    private static final CacheControl CACHE_CONTROL = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final PublicTournamentAnalyticsService service;

    public PublicTournamentAnalyticsController(PublicTournamentAnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/{tournamentId}/analytics")
    ResponseEntity<ApiResponse<PublicTournamentAnalytics>> analytics(
            @PathVariable UUID tournamentId,
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) UUID groupId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to
    ) {
        PublicTournamentAnalyticsService.Request request =
                new PublicTournamentAnalyticsService.Request(stage, groupId, teamId, heroId, from, to);
        return ResponseEntity.ok()
                .cacheControl(CACHE_CONTROL)
                .body(ApiResponse.of(service.analytics(tournamentId, request)));
    }
}
