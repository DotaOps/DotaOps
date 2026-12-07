package si.um.feri.dotaops.backend.analytics.web;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.AnalyticsScopeRequest;
import si.um.feri.dotaops.backend.analytics.service.RoleBasedAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

@Validated
@RestController
@RequestMapping("/api/me")
public class MeAnalyticsController {

    private final RoleBasedAnalyticsService roleBasedAnalyticsService;

    public MeAnalyticsController(RoleBasedAnalyticsService roleBasedAnalyticsService) {
        this.roleBasedAnalyticsService = roleBasedAnalyticsService;
    }

    @GetMapping("/analytics")
    ApiResponse<PlayerAnalyticsResponse> currentPlayerAnalytics(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentPlayerAnalytics(filters(
                tournamentId,
                tournamentIdSnake,
                teamId,
                teamIdSnake,
                profileId,
                profileIdSnake,
                heroId,
                heroIdSnake,
                from,
                to,
                limit)));
    }

    @GetMapping("/analytics/progress")
    ApiResponse<List<PlayerProgressPointResponse>> currentPlayerProgress(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentPlayerProgress(filters(
                tournamentId,
                tournamentIdSnake,
                teamId,
                teamIdSnake,
                profileId,
                profileIdSnake,
                heroId,
                heroIdSnake,
                from,
                to,
                limit)));
    }

    @GetMapping("/analytics/heroes")
    ApiResponse<List<PlayerHeroPerformanceResponse>> currentPlayerHeroPerformance(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentPlayerHeroPerformance(filters(
                tournamentId,
                tournamentIdSnake,
                teamId,
                teamIdSnake,
                profileId,
                profileIdSnake,
                heroId,
                heroIdSnake,
                from,
                to,
                limit)));
    }

    @GetMapping("/analytics/heroes/{heroId}/mastery")
    ApiResponse<HeroMasteryResponse> currentPlayerHeroMastery(
            @PathVariable UUID heroId,
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroIdQuery,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentPlayerHeroMastery(
                heroId,
                filters(
                        tournamentId,
                        tournamentIdSnake,
                        teamId,
                        teamIdSnake,
                        profileId,
                        profileIdSnake,
                        heroIdQuery,
                        heroIdSnake,
                        from,
                        to,
                        limit)));
    }

    @GetMapping("/analytics/insights")
    ApiResponse<List<PlayerInsightResponse>> currentPlayerInsights(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentPlayerInsights(filters(
                tournamentId,
                tournamentIdSnake,
                teamId,
                teamIdSnake,
                profileId,
                profileIdSnake,
                heroId,
                heroIdSnake,
                from,
                to,
                limit)));
    }

    @GetMapping("/team/analytics")
    ApiResponse<CurrentTeamAnalyticsResponse> currentTeamAnalytics(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.of(roleBasedAnalyticsService.currentTeamAnalytics(filters(
                tournamentId,
                tournamentIdSnake,
                teamId,
                teamIdSnake,
                profileId,
                profileIdSnake,
                heroId,
                heroIdSnake,
                from,
                to,
                limit)));
    }

    private AnalyticsFilters filters(
            UUID tournamentId,
            UUID tournamentIdSnake,
            UUID teamId,
            UUID teamIdSnake,
            UUID profileId,
            UUID profileIdSnake,
            UUID heroId,
            UUID heroIdSnake,
            OffsetDateTime from,
            OffsetDateTime to,
            int limit
    ) {
        return new AnalyticsScopeRequest(
                AnalyticsScopeRequest.alias("profileId", profileId, profileIdSnake),
                AnalyticsScopeRequest.alias("teamId", teamId, teamIdSnake),
                AnalyticsScopeRequest.alias("tournamentId", tournamentId, tournamentIdSnake),
                AnalyticsScopeRequest.alias("heroId", heroId, heroIdSnake),
                from,
                to,
                limit).toFilters();
    }
}
