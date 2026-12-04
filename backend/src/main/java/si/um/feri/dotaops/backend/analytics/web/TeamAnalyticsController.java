package si.um.feri.dotaops.backend.analytics.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.AnalyticsScopeRequest;
import si.um.feri.dotaops.backend.analytics.service.TeamAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/** Team Analytics V1 (#169): a member's own team, or a team inside a tournament the organizer manages. */
@RestController
@RequestMapping("/api/teams")
public class TeamAnalyticsController {

    private final TeamAnalyticsService teamAnalyticsService;

    public TeamAnalyticsController(TeamAnalyticsService teamAnalyticsService) {
        this.teamAnalyticsService = teamAnalyticsService;
    }

    @GetMapping("/{teamId}/analytics")
    ApiResponse<TeamAnalyticsResponse> teamAnalytics(
            @PathVariable UUID teamId,
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to
    ) {
        AnalyticsFilters filters = new AnalyticsScopeRequest(
                null,
                teamId,
                AnalyticsScopeRequest.alias("tournamentId", tournamentId, tournamentIdSnake),
                AnalyticsScopeRequest.alias("heroId", heroId, heroIdSnake),
                from,
                to,
                AnalyticsFilters.DEFAULT_LIMIT).toFilters();
        return ApiResponse.of(teamAnalyticsService.teamAnalytics(teamId, filters));
    }
}
