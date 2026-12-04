package si.um.feri.dotaops.backend.analytics.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.AnalyticsScopeRequest;
import si.um.feri.dotaops.backend.analytics.service.PersonalAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/** The signed-in player's personal snapshot and recent form (docs/personal-analytics-snapshot-api.md). */
@RestController
@RequestMapping("/api/me/analytics")
public class MePersonalAnalyticsController {

    private final PersonalAnalyticsService personalAnalyticsService;

    public MePersonalAnalyticsController(PersonalAnalyticsService personalAnalyticsService) {
        this.personalAnalyticsService = personalAnalyticsService;
    }

    @GetMapping("/snapshot")
    ApiResponse<PersonalAnalyticsSnapshotResponse> snapshot(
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
            OffsetDateTime to
    ) {
        return ApiResponse.of(personalAnalyticsService.snapshot(filters(
                tournamentId, tournamentIdSnake, teamId, teamIdSnake, profileId, profileIdSnake,
                heroId, heroIdSnake, from, to)));
    }

    @GetMapping("/form")
    ApiResponse<PersonalAnalyticsFormResponse> form(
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
            OffsetDateTime to
    ) {
        return ApiResponse.of(personalAnalyticsService.form(filters(
                tournamentId, tournamentIdSnake, teamId, teamIdSnake, profileId, profileIdSnake,
                heroId, heroIdSnake, from, to)));
    }

    /** The shared scope parameters; {@code limit} does not apply to these responses. */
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
            OffsetDateTime to
    ) {
        return new AnalyticsScopeRequest(
                AnalyticsScopeRequest.alias("profileId", profileId, profileIdSnake),
                AnalyticsScopeRequest.alias("teamId", teamId, teamIdSnake),
                AnalyticsScopeRequest.alias("tournamentId", tournamentId, tournamentIdSnake),
                AnalyticsScopeRequest.alias("heroId", heroId, heroIdSnake),
                from,
                to,
                AnalyticsFilters.DEFAULT_LIMIT).toFilters();
    }
}
