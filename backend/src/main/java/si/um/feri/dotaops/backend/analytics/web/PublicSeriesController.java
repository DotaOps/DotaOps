package si.um.feri.dotaops.backend.analytics.web;

import java.time.Duration;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.service.PublicSeriesService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * The series panel of one public match ({@code docs/reference/public-analytics-api.md} section 21, 34. Implementiraj Match
 * Analytics V1). No login; a series outside a public tournament is 404.
 */
@RestController
@RequestMapping("/api/public/matches")
public class PublicSeriesController {

    private static final CacheControl CACHE_CONTROL = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final PublicSeriesService publicSeriesService;

    public PublicSeriesController(PublicSeriesService publicSeriesService) {
        this.publicSeriesService = publicSeriesService;
    }

    @GetMapping("/{matchId}/analytics")
    ResponseEntity<ApiResponse<PublicSeriesAnalytics>> analytics(@PathVariable UUID matchId) {
        return ResponseEntity.ok()
                .cacheControl(CACHE_CONTROL)
                .body(ApiResponse.of(publicSeriesService.series(matchId)));
    }
}
