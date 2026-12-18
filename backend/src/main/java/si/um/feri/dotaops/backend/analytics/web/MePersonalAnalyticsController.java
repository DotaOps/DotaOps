package si.um.feri.dotaops.backend.analytics.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.validation.constraints.Pattern;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.AnalyticsScopeRequest;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail;
import si.um.feri.dotaops.backend.analytics.service.BenchmarkService;
import si.um.feri.dotaops.backend.analytics.service.HeroAnalyticsService;
import si.um.feri.dotaops.backend.analytics.service.OwnGameService;
import si.um.feri.dotaops.backend.analytics.service.PersonalAnalyticsService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

/**
 * The signed-in player's personal snapshot and recent form (docs/reference/personal-analytics-snapshot-api.md) and
 * their own game page (docs/reference/own-game-api.md).
 */
@Validated
@RestController
@RequestMapping("/api/me/analytics")
public class MePersonalAnalyticsController {

    private final PersonalAnalyticsService personalAnalyticsService;
    private final BenchmarkService benchmarkService;
    private final HeroAnalyticsService heroAnalyticsService;
    private final OwnGameService ownGameService;

    public MePersonalAnalyticsController(
            PersonalAnalyticsService personalAnalyticsService,
            BenchmarkService benchmarkService,
            HeroAnalyticsService heroAnalyticsService,
            OwnGameService ownGameService
    ) {
        this.personalAnalyticsService = personalAnalyticsService;
        this.benchmarkService = benchmarkService;
        this.heroAnalyticsService = heroAnalyticsService;
        this.ownGameService = ownGameService;
    }

    /** A game the player played in, in the shape of the public game page; never cached. */
    @GetMapping("/games/{dotaMatchId}")
    ApiResponse<PublicGameDetail> game(@PathVariable @Pattern(regexp = "[0-9]{1,20}") String dotaMatchId) {
        return ApiResponse.of(ownGameService.game(dotaMatchId));
    }

    /** The player's own games against OpenDota's per-hero benchmarks (#165, docs/reference/analytics-benchmarks.md). */
    @GetMapping("/benchmarks")
    ApiResponse<PersonalBenchmarksResponse> benchmarks(
            @RequestParam(required = false) Integer window,
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to
    ) {
        return ApiResponse.of(benchmarkService.personal(window,
                new AnalyticsFilters(tournamentId, teamId, null, null, from, to, AnalyticsFilters.DEFAULT_LIMIT)));
    }

    @GetMapping("/history")
    ApiResponse<PersonalMatchHistoryResponse> history(@RequestParam(defaultValue = "0") int page) {
        return ApiResponse.of(personalAnalyticsService.history(page));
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

    /**
     * Hero Analytics V2 (docs/reference/hero-analytics-v2.md): the hero table, the baseline and the detail of
     * {@code selectedHeroId}. {@code heroFilterId} (also read as {@code heroId} or {@code hero_id}) narrows the data;
     * {@code selectedHeroId} only picks the detail and never changes the scope.
     */
    @GetMapping("/heroes/v2")
    ApiResponse<HeroAnalyticsResponse> heroesV2(
            @RequestParam(required = false) UUID tournamentId,
            @RequestParam(name = "tournament_id", required = false) UUID tournamentIdSnake,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(name = "team_id", required = false) UUID teamIdSnake,
            @RequestParam(required = false) UUID profileId,
            @RequestParam(name = "profile_id", required = false) UUID profileIdSnake,
            @RequestParam(required = false) UUID heroFilterId,
            @RequestParam(required = false) UUID heroId,
            @RequestParam(name = "hero_id", required = false) UUID heroIdSnake,
            @RequestParam(required = false) UUID selectedHeroId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to
    ) {
        UUID heroFilter = AnalyticsScopeRequest.alias("heroFilterId", heroFilterId,
                AnalyticsScopeRequest.alias("heroId", heroId, heroIdSnake));
        return ApiResponse.of(heroAnalyticsService.analytics(filters(
                tournamentId, tournamentIdSnake, teamId, teamIdSnake, profileId, profileIdSnake,
                heroFilter, null, from, to), selectedHeroId));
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
