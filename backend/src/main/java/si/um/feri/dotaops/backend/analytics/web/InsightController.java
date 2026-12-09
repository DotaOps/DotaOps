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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.AnalyticsScopeRequest;
import si.um.feri.dotaops.backend.analytics.insight.InsightFeed;
import si.um.feri.dotaops.backend.analytics.service.InsightFeedService;
import si.um.feri.dotaops.backend.analytics.service.PublicTournamentAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * The insight feeds (docs/reference/insights.md, 35. Implementiraj confidence-aware Insight Feed): personal, team, tournament and
 * match. Each route has the access rules of the analytics its data comes from.
 */
@RestController
@Validated
public class InsightController {

    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

    private final InsightFeedService insightFeedService;

    public InsightController(InsightFeedService insightFeedService) {
        this.insightFeedService = insightFeedService;
    }

    /** The signed-in player's own games; standalone games count unless a team or tournament filter is set. */
    @GetMapping("/api/me/analytics/insights/v2")
    ApiResponse<InsightFeed> personal(
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to
    ) {
        return ApiResponse.of(insightFeedService.personal(new AnalyticsScopeRequest(
                null,
                AnalyticsScopeRequest.alias("teamId", teamId, teamIdSnake),
                AnalyticsScopeRequest.alias("tournamentId", tournamentId, tournamentIdSnake),
                null,
                from,
                to,
                AnalyticsFilters.DEFAULT_LIMIT).toFilters()));
    }

    /** A team's games, for its members, or for an organizer inside one tournament ({@code tournamentId}). */
    @GetMapping("/api/teams/{teamId}/insights")
    ApiResponse<InsightFeed> team(
            @PathVariable UUID teamId,
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to
    ) {
        return ApiResponse.of(insightFeedService.team(teamId, new AnalyticsScopeRequest(
                null,
                teamId,
                AnalyticsScopeRequest.alias("tournamentId", tournamentId, tournamentIdSnake),
                null,
                from,
                to,
                AnalyticsFilters.DEFAULT_LIMIT).toFilters()));
    }

    /** A public tournament under the Tournament Analytics filters; no login, 404 when it is not public. */
    @GetMapping("/api/public/tournaments/{tournamentId}/insights")
    ResponseEntity<ApiResponse<InsightFeed>> tournament(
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
                .cacheControl(PUBLIC_CACHE)
                .body(ApiResponse.of(insightFeedService.tournament(tournamentId, request)));
    }

    /** One public series; no login, 404 when it is not public. */
    @GetMapping("/api/public/matches/{matchId}/insights")
    ResponseEntity<ApiResponse<InsightFeed>> match(@PathVariable UUID matchId) {
        return ResponseEntity.ok()
                .cacheControl(PUBLIC_CACHE)
                .body(ApiResponse.of(insightFeedService.match(matchId)));
    }
}
