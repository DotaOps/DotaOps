package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Coverage;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Filters;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.GameRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Group;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Hero;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Options;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Overview;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.SeriesCounts;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Sides;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Stage;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Team;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Tournament;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.BanRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.GameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.PlayerRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.SeriesRow;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;

/**
 * Tournament Analytics V1 ({@code docs/reference/public-analytics-api.md} section 22, 32. Implementiraj Tournament Analytics V1).
 * Reads the whole public tournament in five statements and applies the filters here, so the numbers come from the
 * tournament's own series and games only and the statement count does not grow with the tournament.
 *
 * <p>Filters: {@code stage}, {@code groupId}, {@code teamId} and the time range pick the series (a series' time is
 * its start, else its scheduled time); the games are those series' games, within the time range by their own time.
 * {@code heroId} narrows the games to the imported games where the hero was picked; the series counts ignore it.
 */
@Service
public class PublicTournamentAnalyticsService {

    static final String RADIANT = "RADIANT";
    static final String DIRE = "DIRE";
    static final int MAX_STAGE_LENGTH = 80;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PublicTournamentAnalyticsRepository repository;

    public PublicTournamentAnalyticsService(PublicTournamentAnalyticsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public PublicTournamentAnalytics analytics(UUID tournamentId, Request request) {
        request.validate();
        Tournament tournament = repository.findTournament(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
        return assemble(
                tournament,
                request,
                repository.findSeries(tournamentId),
                repository.findGames(tournamentId),
                repository.findPlayerRows(tournamentId),
                repository.findBans(tournamentId));
    }

    /** The filters of a request; blank values are no filter. */
    public record Request(
            String stage,
            UUID groupId,
            UUID teamId,
            UUID heroId,
            OffsetDateTime from,
            OffsetDateTime to
    ) {

        public Request {
            stage = stage == null || stage.isBlank() ? null : stage.trim();
        }

        void validate() {
            if (from != null && to != null && from.isAfter(to)) {
                throw new BadRequestException("The start of the time range is after its end.");
            }
            if (stage != null && stage.length() > MAX_STAGE_LENGTH) {
                throw new BadRequestException("The stage is at most " + MAX_STAGE_LENGTH + " characters.");
            }
        }

        boolean inRange(OffsetDateTime at) {
            if (from == null && to == null) {
                return true;
            }
            if (at == null) {
                return false;
            }
            return (from == null || !at.isBefore(from)) && (to == null || !at.isAfter(to));
        }
    }

    static PublicTournamentAnalytics assemble(
            Tournament tournament,
            Request request,
            List<SeriesRow> allSeries,
            List<GameRow> allGames,
            List<PlayerRow> allPlayerRows,
            List<BanRow> allBans
    ) {
        Selection selection = select(request, allSeries, allGames, allPlayerRows);
        List<SeriesRow> series = selection.series();
        List<GameRow> played = selection.played();
        List<GameRow> sample = selection.sample();
        Map<UUID, List<PlayerRow>> rowsByGame = selection.rowsByGame();

        return new PublicTournamentAnalytics(
                tournament,
                new Filters(request.stage(), request.groupId(), request.teamId(), request.heroId(), request.from(),
                        request.to()),
                options(allSeries, allPlayerRows),
                seriesCounts(series),
                coverage(played, selection.states(), sample),
                overview(sample, rowsByGame),
                sides(sample),
                teams(series, selection.seriesById(), played, sample),
                heroes(sample, rowsByGame, allBans),
                stages(series, played, sample));
    }

    /**
     * What a request covers: the series in scope, their played games with each game's state, and the imported games
     * ({@code sample}) every number counts. The insight feed reads the same selection (35. Implementiraj
     * confidence-aware Insight Feed).
     */
    record Selection(
            List<SeriesRow> series,
            Map<UUID, SeriesRow> seriesById,
            List<GameRow> played,
            Map<UUID, String> states,
            List<GameRow> sample,
            Map<UUID, List<PlayerRow>> rowsByGame
    ) {
    }

    static Selection select(
            Request request,
            List<SeriesRow> allSeries,
            List<GameRow> allGames,
            List<PlayerRow> allPlayerRows
    ) {
        Map<UUID, List<PlayerRow>> rowsByGame = new HashMap<>();
        for (PlayerRow row : allPlayerRows) {
            rowsByGame.computeIfAbsent(row.gameId(), ignored -> new ArrayList<>()).add(row);
        }

        // Series and games in scope.
        List<SeriesRow> series = allSeries.stream().filter(row -> seriesInScope(row, request)).toList();
        Map<UUID, SeriesRow> seriesById = new LinkedHashMap<>();
        series.forEach(row -> seriesById.put(row.id(), row));
        List<GameRow> played = new ArrayList<>();
        for (GameRow game : allGames) {
            if (seriesById.containsKey(game.matchId()) && isPlayed(game) && request.inRange(game.playedAt())
                    && (request.heroId() == null || picked(rowsByGame.get(game.id()), request.heroId()))) {
                played.add(game);
            }
        }

        Map<UUID, String> states = new HashMap<>();
        List<GameRow> sample = new ArrayList<>();
        for (GameRow game : played) {
            String state = stateOf(game, rowsByGame.get(game.id()));
            states.put(game.id(), state);
            if (PublicSeriesAnalytics.GAME_IMPORTED.equals(state)) {
                sample.add(game);
            }
        }
        return new Selection(series, seriesById, played, states, sample, rowsByGame);
    }

    private static boolean seriesInScope(SeriesRow row, Request request) {
        if (request.stage() != null && !request.stage().equals(row.stageName())) {
            return false;
        }
        if (request.groupId() != null && !request.groupId().equals(row.groupId())) {
            return false;
        }
        if (request.teamId() != null && !request.teamId().equals(teamId(row.teamA()))
                && !request.teamId().equals(teamId(row.teamB()))) {
            return false;
        }
        return request.inRange(row.at());
    }

    /** A game counts as played once it has a winner, a Dota match id or counted rows; a future game does not. */
    private static boolean isPlayed(GameRow game) {
        return game.counted() || game.dotaMatchId() != null || game.winnerSide() != null || game.winnerTeamId() != null;
    }

    private static boolean picked(List<PlayerRow> rows, UUID heroId) {
        return rows != null && rows.stream().anyMatch(row -> row.hero() != null && heroId.equals(row.hero().id()));
    }

    /** As on the series panel: imported with counted rows, else what the latest import says. */
    private static String stateOf(GameRow game, List<PlayerRow> rows) {
        if (game.counted() && rows != null && !rows.isEmpty()) {
            return PublicSeriesAnalytics.GAME_IMPORTED;
        }
        if ("queued".equals(game.importStatus()) || "processing".equals(game.importStatus())) {
            return PublicSeriesAnalytics.GAME_PENDING;
        }
        if ("error".equals(game.importStatus())) {
            return PublicSeriesAnalytics.GAME_FAILED;
        }
        return PublicSeriesAnalytics.GAME_NOT_IMPORTED;
    }

    // --- options, series and coverage ----------------------------------------------------------------------------

    private static Options options(List<SeriesRow> allSeries, List<PlayerRow> allPlayerRows) {
        Set<String> stages = new LinkedHashSet<>();
        Map<UUID, Group> groups = new LinkedHashMap<>();
        Map<UUID, TeamRef> teams = new HashMap<>();
        for (SeriesRow row : allSeries) {
            if (row.stageName() != null) {
                stages.add(row.stageName());
            }
            if (row.groupId() != null) {
                groups.putIfAbsent(row.groupId(), new Group(row.groupId(), row.groupName(), row.stageName()));
            }
            for (TeamRef team : new TeamRef[] {row.teamA(), row.teamB()}) {
                if (team != null) {
                    teams.putIfAbsent(team.id(), team);
                }
            }
        }
        Map<UUID, HeroRef> heroes = new HashMap<>();
        for (PlayerRow row : allPlayerRows) {
            if (row.hero() != null) {
                heroes.putIfAbsent(row.hero().id(), row.hero());
            }
        }
        return new Options(
                List.copyOf(stages),
                List.copyOf(groups.values()),
                teams.values().stream().sorted(Comparator.comparing(PublicTournamentAnalyticsService::teamName)
                        .thenComparing(TeamRef::id)).toList(),
                heroes.values().stream().sorted(Comparator.comparing(PublicTournamentAnalyticsService::heroName)
                        .thenComparing(HeroRef::id)).toList());
    }

    private static SeriesCounts seriesCounts(List<SeriesRow> series) {
        int finished = 0;
        int live = 0;
        int cancelled = 0;
        for (SeriesRow row : series) {
            switch (row.status()) {
                case "finished" -> finished++;
                case "live" -> live++;
                case "cancelled" -> cancelled++;
                default -> {
                    // scheduled and ready
                }
            }
        }
        return new SeriesCounts(series.size(), finished, live, series.size() - finished - live - cancelled, cancelled);
    }

    private static Coverage coverage(List<GameRow> played, Map<UUID, String> states, List<GameRow> sample) {
        int pending = 0;
        int failed = 0;
        int notImported = 0;
        for (GameRow game : played) {
            switch (states.get(game.id())) {
                case PublicSeriesAnalytics.GAME_PENDING -> pending++;
                case PublicSeriesAnalytics.GAME_FAILED -> failed++;
                case PublicSeriesAnalytics.GAME_NOT_IMPORTED -> notImported++;
                default -> {
                    // imported
                }
            }
        }
        int parsed = (int) sample.stream().filter(GameRow::parsed).count();
        int withDraft = (int) sample.stream().filter(GameRow::hasDraft).count();
        return new Coverage(
                played.size(),
                sample.size(),
                parsed,
                withDraft,
                pending,
                failed,
                notImported,
                rate(sample.size(), played.size()),
                sample.size() < played.size());
    }

    // --- overview and sides ----------------------------------------------------------------------------------------

    private static Overview overview(List<GameRow> sample, Map<UUID, List<PlayerRow>> rowsByGame) {
        List<GameRow> timed = sample.stream().filter(game -> game.durationSeconds() != null).toList();
        Comparator<GameRow> byDuration = Comparator.comparing(GameRow::durationSeconds)
                .thenComparing(game -> game.dotaMatchId() == null ? "" : game.dotaMatchId());
        GameRow shortest = timed.stream().min(byDuration).orElse(null);
        GameRow longest = timed.stream().max(byDuration).orElse(null);

        int killGames = 0;
        int kills = 0;
        for (GameRow game : sample) {
            List<Integer> gameKills = rowsByGame.getOrDefault(game.id(), List.of()).stream()
                    .map(PlayerRow::kills)
                    .filter(Objects::nonNull)
                    .toList();
            if (!gameKills.isEmpty()) {
                killGames++;
                kills += gameKills.stream().mapToInt(Integer::intValue).sum();
            }
        }

        return new Overview(
                sample.size(),
                averageDuration(timed),
                gameRef(shortest),
                gameRef(longest),
                killGames == 0 ? null : kills,
                killGames == 0 ? null : BigDecimal.valueOf(kills).divide(BigDecimal.valueOf(killGames), 2,
                        RoundingMode.HALF_UP));
    }

    private static GameRef gameRef(GameRow game) {
        if (game == null) {
            return null;
        }
        return new GameRef(game.dotaMatchId(), game.matchId(), game.durationSeconds(), game.radiantTeam(),
                game.direTeam(), game.winnerSide());
    }

    private static Sides sides(List<GameRow> sample) {
        int radiant = 0;
        int dire = 0;
        for (GameRow game : sample) {
            if (RADIANT.equals(game.winnerSide())) {
                radiant++;
            } else if (DIRE.equals(game.winnerSide())) {
                dire++;
            }
        }
        return new Sides(radiant + dire, radiant, dire, rate(radiant, radiant + dire));
    }

    // --- teams -----------------------------------------------------------------------------------------------------

    /** The teams of the series in scope, by series wins, game wins and win rate. */
    private static List<Team> teams(
            List<SeriesRow> series,
            Map<UUID, SeriesRow> seriesById,
            List<GameRow> played,
            List<GameRow> sample
    ) {
        Map<UUID, TeamTally> tallies = new LinkedHashMap<>();
        for (SeriesRow row : series) {
            if ("cancelled".equals(row.status())) {
                continue;
            }
            for (TeamRef team : new TeamRef[] {row.teamA(), row.teamB()}) {
                if (team == null) {
                    continue;
                }
                TeamTally tally = tallies.computeIfAbsent(team.id(), ignored -> new TeamTally(team));
                tally.series++;
                if ("finished".equals(row.status()) && row.winnerTeamId() != null) {
                    if (row.winnerTeamId().equals(team.id())) {
                        tally.seriesWins++;
                    } else {
                        tally.seriesLosses++;
                    }
                }
            }
        }

        Set<UUID> sampleIds = new HashSet<>();
        sample.forEach(game -> sampleIds.add(game.id()));
        for (GameRow game : played) {
            SeriesRow row = seriesById.get(game.matchId());
            UUID winner = gameWinner(game);
            for (UUID teamId : gameTeams(game, row)) {
                TeamTally tally = tallies.get(teamId);
                if (tally == null) {
                    continue;
                }
                if (winner != null) {
                    if (winner.equals(teamId)) {
                        tally.wins++;
                    } else {
                        tally.losses++;
                    }
                }
                if (sampleIds.contains(game.id())) {
                    tally.importedGames++;
                    if (game.durationSeconds() != null) {
                        tally.durations.add(game);
                    }
                }
            }
        }

        return tallies.values().stream()
                .map(TeamTally::toTeam)
                .sorted(Comparator.comparingInt(Team::seriesWins).reversed()
                        .thenComparing(Comparator.comparingInt(Team::wins).reversed())
                        .thenComparing(Team::winRate, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(team -> teamName(team.team()))
                        .thenComparing(team -> team.team().id()))
                .toList();
    }

    /** The game's teams: its sides when known, else its series' teams. */
    private static Set<UUID> gameTeams(GameRow game, SeriesRow row) {
        Set<UUID> teams = new LinkedHashSet<>();
        if (game.radiantTeam() != null) {
            teams.add(game.radiantTeam().id());
        }
        if (game.direTeam() != null) {
            teams.add(game.direTeam().id());
        }
        if (teams.size() < 2 && row != null) {
            if (row.teamA() != null) {
                teams.add(row.teamA().id());
            }
            if (row.teamB() != null) {
                teams.add(row.teamB().id());
            }
        }
        return teams;
    }

    /** The winning team: the recorded one, else the team on the winning side. */
    private static UUID gameWinner(GameRow game) {
        if (game.winnerTeamId() != null) {
            return game.winnerTeamId();
        }
        if (RADIANT.equals(game.winnerSide())) {
            return teamId(game.radiantTeam());
        }
        if (DIRE.equals(game.winnerSide())) {
            return teamId(game.direTeam());
        }
        return null;
    }

    private static final class TeamTally {
        private final TeamRef team;
        private final List<GameRow> durations = new ArrayList<>();
        private int series;
        private int seriesWins;
        private int seriesLosses;
        private int wins;
        private int losses;
        private int importedGames;

        TeamTally(TeamRef team) {
            this.team = team;
        }

        Team toTeam() {
            return new Team(team, series, seriesWins, seriesLosses, wins + losses, wins, losses,
                    rate(wins, wins + losses), importedGames, averageDuration(durations));
        }
    }

    // --- heroes ----------------------------------------------------------------------------------------------------

    /** Every hero picked or banned in the sample, by picks plus bans, then picks, then the name. */
    private static List<Hero> heroes(List<GameRow> sample, Map<UUID, List<PlayerRow>> rowsByGame, List<BanRow> allBans) {
        Map<UUID, HeroTally> tallies = new HashMap<>();
        Set<UUID> draftGames = new HashSet<>();
        for (GameRow game : sample) {
            if (game.hasDraft()) {
                draftGames.add(game.id());
            }
            for (PlayerRow row : rowsByGame.getOrDefault(game.id(), List.of())) {
                if (row.hero() == null) {
                    continue;
                }
                HeroTally tally = tallies.computeIfAbsent(row.hero().id(), ignored -> new HeroTally(row.hero()));
                tally.picks++;
                if (Boolean.TRUE.equals(row.won())) {
                    tally.wins++;
                } else if (Boolean.FALSE.equals(row.won())) {
                    tally.losses++;
                }
                if (draftGames.contains(game.id())) {
                    tally.contestedGames.add(game.id());
                }
            }
        }
        for (BanRow ban : allBans) {
            if (ban.hero() == null || !draftGames.contains(ban.gameId())) {
                continue;
            }
            HeroTally tally = tallies.computeIfAbsent(ban.hero().id(), ignored -> new HeroTally(ban.hero()));
            tally.bans++;
            tally.contestedGames.add(ban.gameId());
        }

        int games = sample.size();
        int withDraft = draftGames.size();
        return tallies.values().stream()
                .map(tally -> new Hero(
                        tally.hero,
                        tally.picks,
                        tally.wins,
                        tally.losses,
                        rate(tally.wins, tally.wins + tally.losses),
                        rate(tally.picks, games),
                        tally.bans,
                        rate(tally.bans, withDraft),
                        rate(tally.contestedGames.size(), withDraft)))
                .sorted(Comparator.comparingInt((Hero hero) -> hero.picks() + hero.bans()).reversed()
                        .thenComparing(Comparator.comparingInt(Hero::picks).reversed())
                        .thenComparing(hero -> heroName(hero.hero()))
                        .thenComparing(hero -> hero.hero().id()))
                .toList();
    }

    private static final class HeroTally {
        private final HeroRef hero;
        private final Set<UUID> contestedGames = new HashSet<>();
        private int picks;
        private int wins;
        private int losses;
        private int bans;

        HeroTally(HeroRef hero) {
            this.hero = hero;
        }
    }

    // --- stages ----------------------------------------------------------------------------------------------------

    /** One entry per stage and group of the series in scope, in bracket order. */
    private static List<Stage> stages(List<SeriesRow> series, List<GameRow> played, List<GameRow> sample) {
        record Key(String stage, UUID groupId) {
        }
        Map<Key, List<SeriesRow>> byStage = new LinkedHashMap<>();
        Map<UUID, Key> keyBySeries = new HashMap<>();
        for (SeriesRow row : series) {
            Key key = new Key(row.stageName(), row.groupId());
            byStage.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
            keyBySeries.put(row.id(), key);
        }
        Map<Key, List<GameRow>> playedByStage = new HashMap<>();
        played.forEach(game -> playedByStage.computeIfAbsent(keyBySeries.get(game.matchId()), ignored -> new ArrayList<>())
                .add(game));
        Set<UUID> sampleIds = new HashSet<>();
        sample.forEach(game -> sampleIds.add(game.id()));

        List<Stage> stages = new ArrayList<>();
        byStage.forEach((key, rows) -> {
            List<GameRow> stagePlayed = playedByStage.getOrDefault(key, List.of());
            List<GameRow> stageSample = stagePlayed.stream().filter(game -> sampleIds.contains(game.id())).toList();
            List<SeriesRow> active = rows.stream().filter(row -> !"cancelled".equals(row.status())).toList();
            stages.add(new Stage(
                    key.stage(),
                    key.groupId(),
                    rows.get(0).groupName(),
                    active.size(),
                    (int) active.stream().filter(row -> "finished".equals(row.status())).count(),
                    stagePlayed.size(),
                    stageSample.size(),
                    (int) stageSample.stream().filter(game -> RADIANT.equals(game.winnerSide())).count(),
                    (int) stageSample.stream().filter(game -> DIRE.equals(game.winnerSide())).count(),
                    averageDuration(stageSample.stream().filter(game -> game.durationSeconds() != null).toList())));
        });
        return List.copyOf(stages);
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    /** {@code part / whole} in percent, two decimals half up; null without a whole. */
    static BigDecimal rate(int part, int whole) {
        if (whole <= 0) {
            return null;
        }
        return BigDecimal.valueOf(part).multiply(HUNDRED).divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }

    /** The mean duration in whole seconds, half up; null without a timed game. */
    private static Integer averageDuration(List<GameRow> timed) {
        if (timed.isEmpty()) {
            return null;
        }
        long total = timed.stream().mapToLong(GameRow::durationSeconds).sum();
        return BigDecimal.valueOf(total).divide(BigDecimal.valueOf(timed.size()), 0, RoundingMode.HALF_UP).intValue();
    }

    private static UUID teamId(TeamRef team) {
        return team == null ? null : team.id();
    }

    private static String teamName(TeamRef team) {
        return team.name() == null ? "" : team.name().toLowerCase(java.util.Locale.ROOT);
    }

    private static String heroName(HeroRef hero) {
        return hero.name() == null ? "" : hero.name().toLowerCase(java.util.Locale.ROOT);
    }
}
