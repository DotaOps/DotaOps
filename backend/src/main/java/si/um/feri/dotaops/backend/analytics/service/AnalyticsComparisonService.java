package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.ComparisonSideCoverage;
import si.um.feri.dotaops.backend.analytics.repository.AnalyticsComparisonRepository;
import si.um.feri.dotaops.backend.analytics.repository.AnalyticsLookupRepository;
import si.um.feri.dotaops.backend.analytics.web.AnalyticsComparisonFiltersResponse;
import si.um.feri.dotaops.backend.analytics.web.ComparisonScopeResponse;
import si.um.feri.dotaops.backend.analytics.web.ComparisonSideResponse;
import si.um.feri.dotaops.backend.analytics.web.ComparisonSummaryResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonCandidateResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonHeadlineResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonHeroDeltaResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonHeroStatsResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonLookupResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonMatchResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonMetricDeltaResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonMetricResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonSharedHeroResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerComparisonWarningResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerHeroPerformanceResponse;
import si.um.feri.dotaops.backend.analytics.web.PlayerMetricsResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamComparisonResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamHeroComparisonResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamHeroDeltaResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamHeroMetricsResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamMetricsDeltaResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamMetricsResponse;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

@Service
public class AnalyticsComparisonService {

    private static final String ACCESS_SCOPE_PROTECTED = "protected";
    private static final String ACCESS_SCOPE_PUBLIC = "public";
    private static final int MIN_PLAYER_SEARCH_LENGTH = 2;
    private static final int MAX_PLAYER_SEARCH_LIMIT = 20;
    private static final int MIN_PLAYER_COMPARISON_SAMPLE_SIZE = 5;
    private static final int MIN_SHARED_HERO_SAMPLE_SIZE = 3;
    private static final int MIN_TEAM_COMPARISON_SAMPLE_SIZE = 5;
    private static final int MAX_HERO_POOL_SIZE = 100;
    private static final String SERIES_A = "A";
    private static final String SERIES_B = "B";
    private static final String SCOPE_ADMIN = "ADMIN";
    private static final String SCOPE_MANAGED_TOURNAMENT = "MANAGED_TOURNAMENT";
    private static final String SCOPE_SHARED_TEAM = "SHARED_TEAM";
    private static final String SCOPE_PUBLIC = "PUBLIC";
    private static final Pattern OPENDOTA_PLAYER_URL_PATTERN =
            Pattern.compile("(?i)opendota\\.com/players/(\\d+)");

    private final AnalyticsQueryService analyticsQueryService;
    private final AnalyticsComparisonRepository comparisonRepository;
    private final AnalyticsLookupRepository lookupRepository;
    private final TournamentRepository tournamentRepository;
    private final CurrentUserProvider currentUserProvider;

    public AnalyticsComparisonService(
            AnalyticsQueryService analyticsQueryService,
            AnalyticsComparisonRepository comparisonRepository,
            AnalyticsLookupRepository lookupRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider
    ) {
        this.analyticsQueryService = analyticsQueryService;
        this.comparisonRepository = comparisonRepository;
        this.lookupRepository = lookupRepository;
        this.tournamentRepository = tournamentRepository;
        this.currentUserProvider = currentUserProvider;
    }

    @Transactional(readOnly = true)
    public TeamComparisonResponse compareTeams(UUID teamAId, UUID teamBId, AnalyticsFilters requestedFilters) {
        if (teamAId.equals(teamBId)) {
            throw new BadRequestException("Team comparison requires two different teams.");
        }
        if (requestedFilters.profileId() != null || requestedFilters.teamId() != null) {
            // Analytics contract 8 and 13: both teams share the tournament, time and hero filters only.
            throw new BadRequestException("Team comparison accepts only tournamentId, heroId, from and to filters.");
        }

        AuthenticatedActor actor = currentUserProvider.requireActor();
        ComparisonAccess access = teamComparisonAccess(actor, teamAId, teamBId, requestedFilters);
        AnalyticsFilters filters = new AnalyticsFilters(
                requestedFilters.tournamentId(),
                null,
                null,
                requestedFilters.heroId(),
                requestedFilters.from(),
                requestedFilters.to(),
                requestedFilters.limit());

        ComparisonSideCoverage coverageA = comparisonRepository.findTeamCoverage(teamAId, filters, access.publicOnly())
                .orElseThrow(() -> new ResourceNotFoundException("Team", "teamId", teamAId));
        ComparisonSideCoverage coverageB = comparisonRepository.findTeamCoverage(teamBId, filters, access.publicOnly())
                .orElseThrow(() -> new ResourceNotFoundException("Team", "teamId", teamBId));
        ComparisonSummaryResponse summary = ComparisonSummaryResponse.of(
                access.scopeResponse(filters),
                ComparisonSideResponse.from(SERIES_A, coverageA, MIN_TEAM_COMPARISON_SAMPLE_SIZE),
                ComparisonSideResponse.from(SERIES_B, coverageB, MIN_TEAM_COMPARISON_SAMPLE_SIZE));

        TeamMetricsResponse teamA = analyticsQueryService.teamAggregateMetrics(teamAId, filters, access.publicOnly())
                .orElse(null);
        TeamMetricsResponse teamB = analyticsQueryService.teamAggregateMetrics(teamBId, filters, access.publicOnly())
                .orElse(null);

        List<TeamHeroMetricsResponse> heroes = safeList(comparisonRepository
                .findTeamHeroMetrics(teamAId, teamBId, filters, access.publicOnly()))
                .stream()
                .map(TeamHeroMetricsResponse::from)
                .toList();
        List<TeamHeroMetricsResponse> teamAHeroes = heroesOf(heroes, teamAId);
        List<TeamHeroMetricsResponse> teamBHeroes = heroesOf(heroes, teamBId);

        return new TeamComparisonResponse(
                teamAId,
                teamBId,
                AnalyticsComparisonFiltersResponse.from(filters, access.scope()),
                summary,
                teamA,
                teamB,
                Stream.of(teamA, teamB).filter(Objects::nonNull).toList(),
                teamDelta(teamA, teamB),
                teamAHeroes.stream().limit(filters.limit()).toList(),
                teamBHeroes.stream().limit(filters.limit()).toList(),
                teamHeroComparisons(teamAHeroes, teamBHeroes, filters.limit()),
                safeList(analyticsQueryService.recentMatchesForTeams(teamAId, teamBId, filters, access.publicOnly())));
    }

    @Transactional(readOnly = true)
    public PlayerComparisonResponse comparePlayers(
            UUID profileAId,
            UUID profileBId,
            AnalyticsFilters requestedFilters
    ) {
        if (profileAId.equals(profileBId)) {
            throw new BadRequestException("Player comparison requires two different players.");
        }

        AuthenticatedActor actor = currentUserProvider.requireActor();
        ComparisonAccess access = playerComparisonAccess(actor, profileAId, profileBId, requestedFilters);
        AnalyticsFilters filters = new AnalyticsFilters(
                requestedFilters.tournamentId(),
                access.scopedTeamId() != null ? access.scopedTeamId() : requestedFilters.teamId(),
                null,
                requestedFilters.heroId(),
                requestedFilters.from(),
                requestedFilters.to(),
                requestedFilters.limit());

        ComparisonSideCoverage coverageA = comparisonRepository
                .findPlayerCoverage(profileAId, filters, access.publicOnly())
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "profileId", profileAId));
        ComparisonSideCoverage coverageB = comparisonRepository
                .findPlayerCoverage(profileBId, filters, access.publicOnly())
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "profileId", profileBId));
        ComparisonSummaryResponse summary = ComparisonSummaryResponse.of(
                access.scopeResponse(filters),
                ComparisonSideResponse.from(SERIES_A, coverageA, MIN_PLAYER_COMPARISON_SAMPLE_SIZE),
                ComparisonSideResponse.from(SERIES_B, coverageB, MIN_PLAYER_COMPARISON_SAMPLE_SIZE));

        PlayerMetricsResponse playerA = analyticsQueryService
                .playerAggregateMetrics(profileAId, filters, access.publicOnly())
                .orElse(null);
        PlayerMetricsResponse playerB = analyticsQueryService
                .playerAggregateMetrics(profileBId, filters, access.publicOnly())
                .orElse(null);
        PlayerComparisonMetricResponse headlineA = headlineMetrics(profileAId, filters, access.publicOnly());
        PlayerComparisonMetricResponse headlineB = headlineMetrics(profileBId, filters, access.publicOnly());
        // The shared-hero table needs each player's whole hero pool, not just the top rows.
        AnalyticsFilters heroPoolFilters = filters.withLimit(MAX_HERO_POOL_SIZE);
        List<PlayerHeroPerformanceResponse> heroDetailsA = playerHeroDetails(
                profileAId, heroPoolFilters, access.publicOnly());
        List<PlayerHeroPerformanceResponse> heroDetailsB = playerHeroDetails(
                profileBId, heroPoolFilters, access.publicOnly());
        List<PlayerComparisonSharedHeroResponse> sharedHeroComparisons = sharedHeroComparisons(
                profileAId,
                profileBId,
                heroDetailsA,
                heroDetailsB).stream().limit(filters.limit()).toList();
        List<PlayerComparisonMatchResponse> enrichedMatchHistory = safeList(analyticsQueryService
                .playerComparisonMatches(profileAId, profileBId, filters, access.publicOnly()));
        List<PlayerComparisonWarningResponse> warnings = comparisonWarnings(
                summary,
                sharedHeroComparisons);

        return new PlayerComparisonResponse(
                profileAId,
                profileBId,
                AnalyticsComparisonFiltersResponse.from(filters, access.scope()),
                summary,
                playerA,
                playerB,
                Stream.of(playerA, playerB).filter(Objects::nonNull).toList(),
                safeList(analyticsQueryService.recentMatchesForPlayers(
                        profileAId,
                        profileBId,
                        filters,
                        access.publicOnly())),
                new PlayerComparisonHeadlineResponse(
                        headlineA,
                        headlineB,
                        headlineDelta(headlineA, headlineB)),
                heroDetailsA.stream().limit(filters.limit()).toList(),
                heroDetailsB.stream().limit(filters.limit()).toList(),
                sharedHeroComparisons,
                enrichedMatchHistory,
                warnings);
    }

    @Transactional(readOnly = true)
    public PlayerComparisonLookupResponse playerComparisonCandidates(
            String query,
            AnalyticsFilters requestedFilters
    ) {
        String normalizedQuery = normalizePlayerSearchQuery(query);
        AuthenticatedActor actor = currentUserProvider.requireActor();
        CandidateSearch search = playerCandidateSearch(actor, requestedFilters);
        int limit = Math.min(requestedFilters.limit(), MAX_PLAYER_SEARCH_LIMIT);

        List<AnalyticsLookupRepository.PlayerComparisonCandidate> exactCandidates =
                search.find(normalizedQuery, true, limit);
        boolean exactMatch = !exactCandidates.isEmpty();
        List<AnalyticsLookupRepository.PlayerComparisonCandidate> candidates = exactMatch
                ? exactCandidates
                : search.find(normalizedQuery, false, limit);

        List<PlayerComparisonCandidateResponse> responses = candidates.stream()
                .map(PlayerComparisonCandidateResponse::from)
                .toList();

        return new PlayerComparisonLookupResponse(
                normalizedQuery,
                exactMatch,
                responses.size() > 1,
                responses);
    }

    private PlayerComparisonMetricResponse headlineMetrics(
            UUID profileId,
            AnalyticsFilters filters,
            boolean publicOnly
    ) {
        Optional<PlayerComparisonMetricResponse> metrics = analyticsQueryService
                .playerComparisonHeadlineMetrics(profileId, filters, publicOnly);
        return metrics == null ? null : metrics.orElse(null);
    }

    private List<PlayerHeroPerformanceResponse> playerHeroDetails(
            UUID profileId,
            AnalyticsFilters filters,
            boolean publicOnly
    ) {
        return safeList(analyticsQueryService.playerHeroPerformance(profileId, filters, publicOnly));
    }

    private List<TeamHeroMetricsResponse> heroesOf(List<TeamHeroMetricsResponse> heroes, UUID teamId) {
        return heroes.stream().filter(hero -> teamId.equals(hero.teamId())).toList();
    }

    private List<TeamHeroComparisonResponse> teamHeroComparisons(
            List<TeamHeroMetricsResponse> teamAHeroes,
            List<TeamHeroMetricsResponse> teamBHeroes,
            int limit
    ) {
        Map<UUID, TeamHeroMetricsResponse> teamBByHero = teamBHeroes.stream()
                .collect(LinkedHashMap::new, (map, hero) -> map.putIfAbsent(hero.heroId(), hero), Map::putAll);

        return teamAHeroes.stream()
                .filter(heroA -> teamBByHero.containsKey(heroA.heroId()))
                .map(heroA -> teamHeroComparison(heroA, teamBByHero.get(heroA.heroId())))
                .sorted(Comparator
                        .comparingInt((TeamHeroComparisonResponse hero) -> Math.min(
                                hero.teamA().gamesPlayed(), hero.teamB().gamesPlayed()))
                        .thenComparingInt(hero -> hero.teamA().gamesPlayed() + hero.teamB().gamesPlayed())
                        .reversed())
                .limit(limit)
                .toList();
    }

    private TeamHeroComparisonResponse teamHeroComparison(TeamHeroMetricsResponse heroA, TeamHeroMetricsResponse heroB) {
        return new TeamHeroComparisonResponse(
                heroA.heroId(),
                heroA.dotaHeroId() != null ? heroA.dotaHeroId() : heroB.dotaHeroId(),
                firstNonBlank(heroA.localizedName(), heroA.name()),
                heroA.iconUrl() != null ? heroA.iconUrl() : heroB.iconUrl(),
                heroA,
                heroB,
                new TeamHeroDeltaResponse(
                        heroA.gamesPlayed() - heroB.gamesPlayed(),
                        delta(heroA.winRate(), heroB.winRate()),
                        delta(heroA.pickRate(), heroB.pickRate()),
                        delta(heroA.kda(), heroB.kda()),
                        delta(heroA.avgDeaths(), heroB.avgDeaths()),
                        delta(heroA.avgGpm(), heroB.avgGpm()),
                        delta(heroA.avgXpm(), heroB.avgXpm()),
                        delta(heroA.avgHeroDamage(), heroB.avgHeroDamage())),
                Math.min(heroA.gamesPlayed(), heroB.gamesPlayed()) >= MIN_SHARED_HERO_SAMPLE_SIZE,
                MIN_SHARED_HERO_SAMPLE_SIZE);
    }

    private TeamMetricsDeltaResponse teamDelta(TeamMetricsResponse teamA, TeamMetricsResponse teamB) {
        if (teamA == null || teamB == null) {
            return null;
        }

        return new TeamMetricsDeltaResponse(
                teamA.gamesPlayed() - teamB.gamesPlayed(),
                teamA.wins() - teamB.wins(),
                teamA.losses() - teamB.losses(),
                delta(teamA.winRate(), teamB.winRate()),
                delta(teamA.avgKda(), teamB.avgKda()),
                delta(teamA.avgKills(), teamB.avgKills()),
                delta(teamA.avgDeaths(), teamB.avgDeaths()),
                delta(teamA.avgAssists(), teamB.avgAssists()),
                delta(teamA.avgGpm(), teamB.avgGpm()),
                delta(teamA.avgXpm(), teamB.avgXpm()),
                delta(teamA.avgHeroDamage(), teamB.avgHeroDamage()));
    }

    private List<PlayerComparisonSharedHeroResponse> sharedHeroComparisons(
            UUID profileAId,
            UUID profileBId,
            List<PlayerHeroPerformanceResponse> profileAHeroDetails,
            List<PlayerHeroPerformanceResponse> profileBHeroDetails
    ) {
        Map<UUID, PlayerHeroPerformanceResponse> profileBByHero = profileBHeroDetails.stream()
                .filter(hero -> hero.heroId() != null)
                .collect(LinkedHashMap::new, (map, hero) -> map.putIfAbsent(hero.heroId(), hero), Map::putAll);

        return profileAHeroDetails.stream()
                .filter(hero -> hero.heroId() != null)
                .map(heroA -> sharedHeroComparison(profileAId, profileBId, heroA, profileBByHero.get(heroA.heroId())))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(this::sharedHeroSampleSize).reversed())
                .toList();
    }

    private PlayerComparisonSharedHeroResponse sharedHeroComparison(
            UUID profileAId,
            UUID profileBId,
            PlayerHeroPerformanceResponse heroA,
            PlayerHeroPerformanceResponse heroB
    ) {
        if (heroB == null) {
            return null;
        }

        PlayerComparisonHeroStatsResponse profileAStats = heroStats(profileAId, heroA);
        PlayerComparisonHeroStatsResponse profileBStats = heroStats(profileBId, heroB);
        return new PlayerComparisonSharedHeroResponse(
                heroA.heroId(),
                heroA.dotaHeroId() != null ? heroA.dotaHeroId() : heroB.dotaHeroId(),
                firstNonBlank(heroA.heroName(), heroB.heroName()),
                profileAStats,
                profileBStats,
                heroDelta(profileAStats, profileBStats),
                firstNonBlank(heroA.iconUrl(), heroB.iconUrl()));
    }

    private int sharedHeroSampleSize(PlayerComparisonSharedHeroResponse hero) {
        return hero.profileA().gamesPlayed() + hero.profileB().gamesPlayed();
    }

    private PlayerComparisonHeroStatsResponse heroStats(UUID profileId, PlayerHeroPerformanceResponse hero) {
        return new PlayerComparisonHeroStatsResponse(
                profileId,
                hero.matches(),
                hero.wins(),
                hero.losses(),
                hero.winRate(),
                hero.avgKda(),
                hero.avgKills(),
                hero.avgDeaths(),
                hero.avgAssists(),
                hero.avgGpm(),
                hero.avgXpm(),
                hero.avgHeroDamage(),
                hero.avgTowerDamage(),
                hero.avgHeroHealing());
    }

    private PlayerComparisonHeroDeltaResponse heroDelta(
            PlayerComparisonHeroStatsResponse profileA,
            PlayerComparisonHeroStatsResponse profileB
    ) {
        return new PlayerComparisonHeroDeltaResponse(
                profileA.gamesPlayed() - profileB.gamesPlayed(),
                delta(profileA.winRate(), profileB.winRate()),
                delta(profileA.kda(), profileB.kda()),
                delta(profileA.avgDeaths(), profileB.avgDeaths()),
                delta(profileA.avgGpm(), profileB.avgGpm()),
                delta(profileA.avgXpm(), profileB.avgXpm()),
                delta(profileA.avgHeroDamage(), profileB.avgHeroDamage()),
                delta(profileA.avgTowerDamage(), profileB.avgTowerDamage()));
    }

    private PlayerComparisonMetricDeltaResponse headlineDelta(
            PlayerComparisonMetricResponse profileA,
            PlayerComparisonMetricResponse profileB
    ) {
        if (profileA == null || profileB == null) {
            return null;
        }

        return new PlayerComparisonMetricDeltaResponse(
                profileA.gamesPlayed() - profileB.gamesPlayed(),
                profileA.wins() - profileB.wins(),
                profileA.losses() - profileB.losses(),
                delta(profileA.winRate(), profileB.winRate()),
                delta(profileA.kda(), profileB.kda()),
                delta(profileA.avgKills(), profileB.avgKills()),
                delta(profileA.avgDeaths(), profileB.avgDeaths()),
                delta(profileA.avgAssists(), profileB.avgAssists()),
                delta(profileA.avgGpm(), profileB.avgGpm()),
                delta(profileA.avgXpm(), profileB.avgXpm()),
                delta(profileA.avgLastHits(), profileB.avgLastHits()),
                delta(profileA.avgDenies(), profileB.avgDenies()),
                delta(profileA.avgNetWorth(), profileB.avgNetWorth()),
                delta(profileA.avgHeroDamage(), profileB.avgHeroDamage()),
                delta(profileA.avgTowerDamage(), profileB.avgTowerDamage()),
                delta(profileA.avgHeroHealing(), profileB.avgHeroHealing()));
    }

    private List<PlayerComparisonWarningResponse> comparisonWarnings(
            ComparisonSummaryResponse summary,
            List<PlayerComparisonSharedHeroResponse> sharedHeroComparisons
    ) {
        List<PlayerComparisonWarningResponse> warnings = new ArrayList<>();
        addPlayerSampleWarning(warnings, summary.sideA());
        addPlayerSampleWarning(warnings, summary.sideB());

        if (sharedHeroComparisons.isEmpty()) {
            warnings.add(new PlayerComparisonWarningResponse(
                    "NO_SHARED_HERO_SAMPLE",
                    "INFO",
                    "No shared hero sample is available for these filters.",
                    null,
                    null,
                    "sharedHeroes",
                    0,
                    MIN_SHARED_HERO_SAMPLE_SIZE));
        }

        sharedHeroComparisons.stream()
                .filter(hero -> Math.min(hero.profileA().gamesPlayed(), hero.profileB().gamesPlayed())
                        < MIN_SHARED_HERO_SAMPLE_SIZE)
                .map(hero -> new PlayerComparisonWarningResponse(
                        "LOW_SHARED_HERO_SAMPLE",
                        "WARNING",
                        "Shared hero comparison for " + firstNonBlank(hero.heroName(), "this hero")
                                + " has a small sample.",
                        null,
                        hero.heroId(),
                        "sharedHeroes",
                        Math.min(hero.profileA().gamesPlayed(), hero.profileB().gamesPlayed()),
                        MIN_SHARED_HERO_SAMPLE_SIZE))
                .limit(5)
                .forEach(warnings::add);

        return warnings;
    }

    private void addPlayerSampleWarning(
            List<PlayerComparisonWarningResponse> warnings,
            ComparisonSideResponse side
    ) {
        if (side.eligibleGames() >= side.minimumGames()) {
            return;
        }

        warnings.add(new PlayerComparisonWarningResponse(
                "LOW_PLAYER_SAMPLE",
                "WARNING",
                side.name() + " has a small sample in this scope.",
                side.id(),
                null,
                "headline",
                side.eligibleGames(),
                side.minimumGames()));
    }

    /** A minus B, or null when either side has no value: a missing value is never treated as zero. */
    private BigDecimal delta(BigDecimal profileAValue, BigDecimal profileBValue) {
        if (profileAValue == null || profileBValue == null) {
            return null;
        }
        return profileAValue.subtract(profileBValue);
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private ComparisonAccess teamComparisonAccess(
            AuthenticatedActor actor,
            UUID teamAId,
            UUID teamBId,
            AnalyticsFilters filters
    ) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return ComparisonAccess.adminScope();
        }
        if (actor.role() == ProfileRole.ORGANIZER) {
            requireOrganizerTournamentScope(actor, filters.tournamentId());
            return ComparisonAccess.managedTournamentScope();
        }
        if (actor.role() == ProfileRole.PLAYER
                && (lookupRepository.isActiveTeamMember(teamAId, profileId)
                || lookupRepository.isActiveTeamMember(teamBId, profileId))) {
            return ComparisonAccess.publicScope();
        }

        throw new AccessDeniedException("You cannot compare these teams.");
    }

    private ComparisonAccess playerComparisonAccess(
            AuthenticatedActor actor,
            UUID profileAId,
            UUID profileBId,
            AnalyticsFilters filters
    ) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return ComparisonAccess.adminScope();
        }
        if (actor.role() == ProfileRole.ORGANIZER) {
            requireOrganizerTournamentScope(actor, filters.tournamentId());
            return ComparisonAccess.managedTournamentScope();
        }
        if (actor.role() == ProfileRole.PLAYER) {
            Optional<UUID> sharedTeam = sharedTeamScope(
                    lookupRepository.findSharedActiveTeamIds(profileId, profileAId, profileBId),
                    filters.teamId());
            if (sharedTeam.isPresent()) {
                // Teammates may see protected data only from games played for the shared team,
                // never their wider private history (security model 9.4, analytics contract 7).
                return ComparisonAccess.teamScope(sharedTeam.get());
            }
        }
        if (actor.role() == ProfileRole.PLAYER) {
            // Any two players over public tournament games only: the same figures the public analytics pages show
            // (security model 9.4, amended 6 December 2026).
            return ComparisonAccess.publicScope();
        }

        throw new AccessDeniedException("You cannot compare these players.");
    }

    private Optional<UUID> sharedTeamScope(List<UUID> sharedTeamIds, UUID requestedTeamId) {
        List<UUID> teams = safeList(sharedTeamIds);
        if (requestedTeamId != null) {
            return teams.contains(requestedTeamId) ? Optional.of(requestedTeamId) : Optional.empty();
        }
        if (teams.size() > 1) {
            throw new BadRequestException("These players share more than one team; choose a teamId.");
        }

        return teams.stream().findFirst();
    }

    private CandidateSearch playerCandidateSearch(AuthenticatedActor actor, AnalyticsFilters requestedFilters) {
        UUID profileId = actor.requireProfileId();
        AnalyticsFilters filters = new AnalyticsFilters(
                requestedFilters.tournamentId(),
                requestedFilters.teamId(),
                null,
                requestedFilters.heroId(),
                requestedFilters.from(),
                requestedFilters.to(),
                requestedFilters.limit());

        if (actor.isAdmin()) {
            return (query, exact, limit) -> lookupRepository.findAnalyzedPlayerComparisonCandidates(
                    null,
                    query,
                    filters,
                    false,
                    exact,
                    limit);
        }

        if (actor.role() == ProfileRole.ORGANIZER) {
            requireOrganizerTournamentScope(actor, filters.tournamentId());
            return (query, exact, limit) -> lookupRepository.findAnalyzedPlayerComparisonCandidates(
                    null,
                    query,
                    filters,
                    false,
                    exact,
                    limit);
        }

        if (actor.role() == ProfileRole.PLAYER
                && filters.teamId() != null
                && lookupRepository.isActiveTeamMember(filters.teamId(), profileId)) {
            return (query, exact, limit) -> lookupRepository.findActiveTeamPlayerComparisonCandidates(
                    filters.teamId(),
                    profileId,
                    query,
                    exact,
                    limit);
        }

        if (actor.role() == ProfileRole.PLAYER) {
            return (query, exact, limit) -> lookupRepository.findAnalyzedPlayerComparisonCandidates(
                    profileId,
                    query,
                    filters.withTeamId(null),
                    true,
                    exact,
                    limit);
        }

        throw new AccessDeniedException("You cannot search player comparison candidates.");
    }

    private String normalizePlayerSearchQuery(String query) {
        String normalized = query == null ? "" : query.trim().replaceAll("\\s+", " ");
        Matcher openDotaMatcher = OPENDOTA_PLAYER_URL_PATTERN.matcher(normalized);
        if (openDotaMatcher.find()) {
            normalized = openDotaMatcher.group(1);
        }
        if (normalized.length() < MIN_PLAYER_SEARCH_LENGTH) {
            throw new BadRequestException("Player search query must contain at least 2 characters.");
        }

        return normalized;
    }

    private void requireOrganizerTournamentScope(AuthenticatedActor actor, UUID tournamentId) {
        if (tournamentId == null) {
            throw new BadRequestException("Organizer comparisons require tournamentId.");
        }
        if (!tournamentRepository.canManage(tournamentId, actor.requireProfileId(), actor.isAdmin())) {
            throw new AccessDeniedException("Only tournament organizers can compare private tournament analytics.");
        }
    }

    @FunctionalInterface
    private interface CandidateSearch {
        List<AnalyticsLookupRepository.PlayerComparisonCandidate> find(String query, boolean exact, int limit);
    }

    /**
     * The server-derived scope both sides are read from. {@code scope} keeps the V1 access label
     * ("protected"/"public"); {@code kind} names the dataset.
     */
    private record ComparisonAccess(String kind, String scope, boolean publicOnly, UUID scopedTeamId) {

        static ComparisonAccess adminScope() {
            return new ComparisonAccess(SCOPE_ADMIN, ACCESS_SCOPE_PROTECTED, false, null);
        }

        static ComparisonAccess managedTournamentScope() {
            return new ComparisonAccess(SCOPE_MANAGED_TOURNAMENT, ACCESS_SCOPE_PROTECTED, false, null);
        }

        static ComparisonAccess teamScope(UUID teamId) {
            return new ComparisonAccess(SCOPE_SHARED_TEAM, ACCESS_SCOPE_PROTECTED, false, teamId);
        }

        static ComparisonAccess publicScope() {
            return new ComparisonAccess(SCOPE_PUBLIC, ACCESS_SCOPE_PUBLIC, true, null);
        }

        ComparisonScopeResponse scopeResponse(AnalyticsFilters filters) {
            String description = switch (kind) {
                case SCOPE_ADMIN -> "All tournament games (admin).";
                case SCOPE_MANAGED_TOURNAMENT -> "Games in your managed tournament.";
                case SCOPE_SHARED_TEAM -> "Only games played for your shared team.";
                default -> "Public tournament games only.";
            };
            return new ComparisonScopeResponse(kind, scope, filters.teamId(), filters.tournamentId(), description);
        }
    }
}
