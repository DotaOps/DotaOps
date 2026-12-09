package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Coverage;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Game;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.HeroGames;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Player;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Series;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Team;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesGameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesHeader;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesPlayerRow;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;

/**
 * The series panel ({@code docs/reference/public-analytics-api.md} section 21, 34. Implementiraj Match Analytics V1). A series
 * that is missing and one whose tournament is not public both answer "not found". Totals are sums over the counted
 * rows of the series' imported games; a value with no data is null, never zero, and averages are rounded half away
 * from zero to two decimals, as in the stats tables.
 */
@Service
public class PublicSeriesService {

    private static final int FULL_GAME_ROWS = 10;

    private final PublicSeriesRepository publicSeriesRepository;

    public PublicSeriesService(PublicSeriesRepository publicSeriesRepository) {
        this.publicSeriesRepository = publicSeriesRepository;
    }

    @Transactional(readOnly = true)
    public PublicSeriesAnalytics series(UUID matchId) {
        SeriesHeader header = publicSeriesRepository.findSeries(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
        List<SeriesGameRow> gameRows = publicSeriesRepository.findGames(matchId);
        List<SeriesPlayerRow> playerRows = publicSeriesRepository.findPlayerRows(matchId);
        return assemble(header, gameRows, playerRows);
    }

    static PublicSeriesAnalytics assemble(
            SeriesHeader header,
            List<SeriesGameRow> gameRows,
            List<SeriesPlayerRow> playerRows
    ) {
        Series series = header.series();
        Map<UUID, List<SeriesPlayerRow>> rowsByGame = new HashMap<>();
        for (SeriesPlayerRow row : playerRows) {
            rowsByGame.computeIfAbsent(row.gameId(), ignored -> new ArrayList<>()).add(row);
        }

        List<Game> games = new ArrayList<>();
        Set<UUID> importedGames = new HashSet<>();
        int decided = 0;
        int parsed = 0;
        int pending = 0;
        int failed = 0;
        int notImported = 0;
        for (SeriesGameRow row : gameRows) {
            List<SeriesPlayerRow> rows = rowsByGame.getOrDefault(row.id(), List.of());
            String state = stateOf(row, rows);
            switch (state) {
                case PublicSeriesAnalytics.GAME_IMPORTED -> {
                    importedGames.add(row.id());
                    if (row.parsed()) {
                        parsed++;
                    }
                }
                case PublicSeriesAnalytics.GAME_PENDING -> pending++;
                case PublicSeriesAnalytics.GAME_FAILED -> failed++;
                default -> notImported++;
            }
            boolean imported = PublicSeriesAnalytics.GAME_IMPORTED.equals(state);
            if (imported || row.winnerSide() != null || row.winnerTeamId() != null) {
                decided++;
            }
            games.add(new Game(
                    row.gameNumber(),
                    state,
                    imported ? row.dotaMatchId() : null,
                    row.startedAt(),
                    row.durationSeconds(),
                    row.parsed(),
                    complete(row),
                    row.radiantTeam(),
                    row.direTeam(),
                    row.radiantScore(),
                    row.direScore(),
                    row.winnerSide(),
                    row.winnerTeamId(),
                    heroes(rows, true),
                    heroes(rows, false)));
        }

        Coverage coverage = new Coverage(
                series.bestOf(),
                Math.max(series.scoreA() + series.scoreB(), decided),
                importedGames.size(),
                parsed,
                pending,
                failed,
                notImported);

        return new PublicSeriesAnalytics(
                series,
                header.tournament(),
                coverage,
                List.copyOf(games),
                teams(series, gameRows, playerRows),
                players(series, playerRows));
    }

    /** Imported when it has counted rows; otherwise what its latest import says. */
    private static String stateOf(SeriesGameRow row, List<SeriesPlayerRow> rows) {
        if (imported(row, rows)) {
            return PublicSeriesAnalytics.GAME_IMPORTED;
        }
        if ("queued".equals(row.importStatus()) || "processing".equals(row.importStatus())) {
            return PublicSeriesAnalytics.GAME_PENDING;
        }
        if ("error".equals(row.importStatus())) {
            return PublicSeriesAnalytics.GAME_FAILED;
        }
        return PublicSeriesAnalytics.GAME_NOT_IMPORTED;
    }

    /** A game the series panel counts: public with counted player rows (also the insight feed's games). */
    static boolean imported(SeriesGameRow row, List<SeriesPlayerRow> rows) {
        return row.counted() && rows != null && !rows.isEmpty();
    }

    /** A game with all ten player rows. */
    static boolean complete(SeriesGameRow row) {
        return row.playerRows() >= FULL_GAME_ROWS;
    }

    private static List<HeroRef> heroes(List<SeriesPlayerRow> rows, boolean radiant) {
        return rows.stream()
                .filter(row -> row.radiant() == radiant && row.hero() != null)
                .map(SeriesPlayerRow::hero)
                .toList();
    }

    // --- teams -----------------------------------------------------------------------------------------------------

    /** Team A, team B, then any other team in the rows, each with its totals over the imported games. */
    private static List<Team> teams(Series series, List<SeriesGameRow> gameRows, List<SeriesPlayerRow> playerRows) {
        Map<UUID, TeamRef> refs = new LinkedHashMap<>();
        addTeam(refs, series.teamA());
        addTeam(refs, series.teamB());
        for (SeriesGameRow game : gameRows) {
            addTeam(refs, game.radiantTeam());
            addTeam(refs, game.direTeam());
        }

        Map<UUID, List<SeriesPlayerRow>> rowsByTeam = new LinkedHashMap<>();
        for (SeriesPlayerRow row : playerRows) {
            if (row.teamId() != null) {
                rowsByTeam.computeIfAbsent(row.teamId(), ignored -> new ArrayList<>()).add(row);
            }
        }

        List<Team> teams = new ArrayList<>();
        for (Map.Entry<UUID, TeamRef> entry : refs.entrySet()) {
            List<SeriesPlayerRow> rows = rowsByTeam.getOrDefault(entry.getKey(), List.of());
            boolean listed = entry.getKey().equals(id(series.teamA())) || entry.getKey().equals(id(series.teamB()));
            if (rows.isEmpty() && !listed) {
                continue;
            }
            List<SeriesPlayerRow> parsedRows = rows.stream().filter(SeriesPlayerRow::parsed).toList();
            teams.add(new Team(
                    entry.getValue(),
                    distinctGames(rows),
                    wonGames(rows),
                    distinctGames(parsedRows),
                    sumInt(rows, SeriesPlayerRow::kills),
                    sumInt(rows, SeriesPlayerRow::deaths),
                    sumInt(rows, SeriesPlayerRow::assists),
                    average(rows, SeriesPlayerRow::gpm),
                    average(rows, SeriesPlayerRow::xpm),
                    sumInt(rows, SeriesPlayerRow::lastHits),
                    sumInt(rows, SeriesPlayerRow::denies),
                    sumLong(rows, SeriesPlayerRow::heroDamage),
                    sumLong(rows, SeriesPlayerRow::towerDamage),
                    sumLong(rows, SeriesPlayerRow::healing),
                    sumInt(parsedRows, SeriesPlayerRow::observersPlaced),
                    sumInt(parsedRows, SeriesPlayerRow::sentriesPlaced),
                    sumDecimal(parsedRows, SeriesPlayerRow::stunSeconds),
                    sumInt(parsedRows, SeriesPlayerRow::towerKills),
                    sumInt(parsedRows, SeriesPlayerRow::roshanKills),
                    heroGames(rows)));
        }
        return List.copyOf(teams);
    }

    private static void addTeam(Map<UUID, TeamRef> refs, TeamRef team) {
        if (team != null) {
            refs.putIfAbsent(team.id(), team);
        }
    }

    private static UUID id(TeamRef team) {
        return team == null ? null : team.id();
    }

    // --- players ---------------------------------------------------------------------------------------------------

    /** Players by team (A, B, others), then in the order they first appear (game number, slot). */
    private static List<Player> players(Series series, List<SeriesPlayerRow> playerRows) {
        Map<String, List<SeriesPlayerRow>> rowsByPlayer = new LinkedHashMap<>();
        for (SeriesPlayerRow row : playerRows) {
            rowsByPlayer.computeIfAbsent(row.playerKey(), ignored -> new ArrayList<>()).add(row);
        }

        List<Player> players = new ArrayList<>();
        for (List<SeriesPlayerRow> rows : rowsByPlayer.values()) {
            SeriesPlayerRow first = rows.get(0);
            PlayerRef ref = rows.stream().map(SeriesPlayerRow::player).filter(Objects::nonNull).findFirst().orElse(null);
            List<SeriesPlayerRow> parsedRows = rows.stream().filter(SeriesPlayerRow::parsed).toList();
            players.add(new Player(
                    ref,
                    first.teamId(),
                    distinctGames(rows),
                    wonGames(rows),
                    distinctGames(parsedRows),
                    sumInt(rows, SeriesPlayerRow::kills),
                    sumInt(rows, SeriesPlayerRow::deaths),
                    sumInt(rows, SeriesPlayerRow::assists),
                    kda(rows),
                    average(rows, SeriesPlayerRow::gpm),
                    average(rows, SeriesPlayerRow::xpm),
                    average(rows, SeriesPlayerRow::lastHits),
                    average(rows, SeriesPlayerRow::netWorth),
                    sumLong(rows, SeriesPlayerRow::heroDamage),
                    sumLong(rows, SeriesPlayerRow::towerDamage),
                    sumLong(rows, SeriesPlayerRow::healing),
                    sumInt(parsedRows, SeriesPlayerRow::observersPlaced),
                    sumInt(parsedRows, SeriesPlayerRow::sentriesPlaced),
                    sumDecimal(parsedRows, SeriesPlayerRow::stunSeconds),
                    averageDecimal(parsedRows, SeriesPlayerRow::teamfightParticipation, 4),
                    heroGames(rows)));
        }

        UUID teamA = id(series.teamA());
        UUID teamB = id(series.teamB());
        Comparator<Player> byTeam = Comparator.comparingInt(player -> {
            if (player.teamId() != null && player.teamId().equals(teamA)) {
                return 0;
            }
            if (player.teamId() != null && player.teamId().equals(teamB)) {
                return 1;
            }
            return 2;
        });
        // The sort is stable, so first appearance stays the order within a team.
        return players.stream().sorted(byTeam).toList();
    }

    // --- sums ------------------------------------------------------------------------------------------------------

    private static int distinctGames(List<SeriesPlayerRow> rows) {
        return (int) rows.stream().map(SeriesPlayerRow::gameId).distinct().count();
    }

    private static int wonGames(List<SeriesPlayerRow> rows) {
        return (int) rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.won()))
                .map(SeriesPlayerRow::gameId)
                .distinct()
                .count();
    }

    /** Heroes by games, then wins, then name. */
    private static List<HeroGames> heroGames(List<SeriesPlayerRow> rows) {
        Map<UUID, HeroRef> heroes = new LinkedHashMap<>();
        Map<UUID, Set<UUID>> games = new HashMap<>();
        Map<UUID, Set<UUID>> wins = new HashMap<>();
        for (SeriesPlayerRow row : rows) {
            if (row.hero() == null) {
                continue;
            }
            UUID heroId = row.hero().id();
            heroes.putIfAbsent(heroId, row.hero());
            games.computeIfAbsent(heroId, ignored -> new HashSet<>()).add(row.gameId());
            if (Boolean.TRUE.equals(row.won())) {
                wins.computeIfAbsent(heroId, ignored -> new HashSet<>()).add(row.gameId());
            }
        }
        return heroes.values().stream()
                .map(hero -> new HeroGames(
                        hero,
                        games.get(hero.id()).size(),
                        wins.getOrDefault(hero.id(), Set.of()).size()))
                .sorted(Comparator.comparingInt(HeroGames::games).reversed()
                        .thenComparing(Comparator.comparingInt(HeroGames::wins).reversed())
                        .thenComparing(heroGames -> Objects.toString(heroGames.hero().name(), "")))
                .toList();
    }

    private static Integer sumInt(List<SeriesPlayerRow> rows, Function<SeriesPlayerRow, Integer> value) {
        Long sum = sumLong(rows, value);
        return sum == null ? null : Math.toIntExact(sum);
    }

    private static Long sumLong(List<SeriesPlayerRow> rows, Function<SeriesPlayerRow, Integer> value) {
        long sum = 0;
        boolean any = false;
        for (SeriesPlayerRow row : rows) {
            Integer number = value.apply(row);
            if (number != null) {
                sum += number;
                any = true;
            }
        }
        return any ? sum : null;
    }

    private static BigDecimal sumDecimal(List<SeriesPlayerRow> rows, Function<SeriesPlayerRow, BigDecimal> value) {
        BigDecimal sum = null;
        for (SeriesPlayerRow row : rows) {
            BigDecimal number = value.apply(row);
            if (number != null) {
                sum = sum == null ? number : sum.add(number);
            }
        }
        return sum;
    }

    private static BigDecimal average(List<SeriesPlayerRow> rows, Function<SeriesPlayerRow, Integer> value) {
        return averageDecimal(rows, row -> {
            Integer number = value.apply(row);
            return number == null ? null : BigDecimal.valueOf(number);
        }, 2);
    }

    private static BigDecimal averageDecimal(
            List<SeriesPlayerRow> rows,
            Function<SeriesPlayerRow, BigDecimal> value,
            int scale
    ) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (SeriesPlayerRow row : rows) {
            BigDecimal number = value.apply(row);
            if (number != null) {
                sum = sum.add(number);
                count++;
            }
        }
        return count == 0 ? null : sum.divide(BigDecimal.valueOf(count), scale, RoundingMode.HALF_UP);
    }

    /** (kills + assists) / max(deaths, 1), as in the stats tables. */
    private static BigDecimal kda(List<SeriesPlayerRow> rows) {
        Integer kills = sumInt(rows, SeriesPlayerRow::kills);
        Integer assists = sumInt(rows, SeriesPlayerRow::assists);
        Integer deaths = sumInt(rows, SeriesPlayerRow::deaths);
        if (kills == null && assists == null) {
            return null;
        }
        int numerator = (kills == null ? 0 : kills) + (assists == null ? 0 : assists);
        int denominator = Math.max(deaths == null ? 0 : deaths, 1);
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }
}
