package si.um.feri.dotaops.backend.replay;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The season manifest written by {@code tools/replay/manifest.py} (format documented in {@code tools/replay/README.md}).
 * Only the fields the replay needs are read; the rest of the file is ignored.
 */
public record ReplayManifest(
        String seasonId,
        String dataset,
        List<Event> events,
        Map<Long, String> players,
        List<Membership> memberships
) {

    /** The group formats stages.py derives; stored in {@code tournament_groups.settings.format}. */
    public static final List<String> GROUP_FORMATS = List.of("round_robin", "gsl", "swiss");

    public record Event(
            long leagueId,
            String name,
            int loadOrder,
            OffsetDateTime startsAt,
            List<Team> teams,
            List<Series> series,
            /** The groups of the event's group stages (stages.py); empty for an event without them. */
            List<Group> groups,
            Map<Long, List<RosterEntry>> rosters,
            List<String> problems
    ) {
    }

    /**
     * A group of a group stage, derived from who played whom (stages.py).
     *
     * @param format {@code round_robin}, {@code gsl} or {@code swiss}
     */
    public record Group(String name, String stage, String format, int sortOrder, List<Long> teamIds) {
    }

    public record Team(long opendotaTeamId, String name, String tag, String logoUrl) {
    }

    public record Series(
            String key,
            Long seriesId,
            int bestOf,
            List<Long> teamIds,
            Map<Long, Integer> score,
            Long winnerTeamId,
            boolean draw,
            String stage,
            int roundNumber,
            String roundName,
            /** upper, lower, grand_final or third_place in a derived bracket; null elsewhere (manifest.py, bracket.py). */
            String bracketSection,
            /** Per team, the series it came from in a derived bracket; empty for its first series. */
            Map<Long, Source> sources,
            /** The name of the series' group in a group stage; null elsewhere. */
            String group,
            List<Game> games
    ) {

        public int scoreOf(long teamId) {
            return score.getOrDefault(teamId, 0);
        }

        /**
         * A series whose listed games do not decide its best-of, e.g. games missing from OpenDota's league listing.
         * Computed from the score, so a manifest that names a winner for 1-0 in a Bo3 cannot record a series win.
         */
        public boolean incomplete() {
            return !draw && !decided();
        }

        /** The series winner, only when one team reached the majority of the best-of. */
        public Long decidedWinnerTeamId() {
            return decided() ? winnerTeamId : null;
        }

        private boolean decided() {
            return winnerTeamId != null && scoreOf(winnerTeamId) >= (bestOf + 1) / 2;
        }
    }

    /** Where a team in a bracket series came from: the {@code winner} or {@code loser} of an earlier series. */
    public record Source(String type, String seriesKey) {
    }

    public record Game(
            long matchId,
            int gameNumber,
            OffsetDateTime startTime,
            Integer durationSeconds,
            Long radiantTeamId,
            Long direTeamId,
            Boolean radiantWin
    ) {

        public OffsetDateTime endTime() {
            return durationSeconds == null ? startTime : startTime.plusSeconds(durationSeconds);
        }

        public Long winnerTeamId() {
            if (radiantWin == null) {
                return null;
            }

            return radiantWin ? radiantTeamId : direTeamId;
        }
    }

    public record RosterEntry(long accountId, int games, boolean starter) {
    }

    public record Membership(
            long opendotaTeamId,
            long accountId,
            OffsetDateTime joinedAt,
            OffsetDateTime leftAt,
            List<Long> events
    ) {
    }

    public static ReplayManifest read(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return parse(new ObjectMapper().readTree(input));
        }
    }

    public static ReplayManifest parse(String json) throws IOException {
        return parse(new ObjectMapper().readTree(json));
    }

    static ReplayManifest parse(JsonNode root) {
        List<Event> events = new ArrayList<>();
        for (JsonNode event : root.path("events")) {
            events.add(event(event));
        }

        Map<Long, String> players = new LinkedHashMap<>();
        root.path("players").properties().forEach(entry -> players.put(Long.parseLong(entry.getKey()), entry.getValue().asText()));

        List<Membership> memberships = new ArrayList<>();
        for (JsonNode membership : root.path("memberships")) {
            List<Long> leagues = new ArrayList<>();
            membership.path("events").forEach(league -> leagues.add(league.asLong()));
            memberships.add(new Membership(
                    membership.path("opendota_team_id").asLong(),
                    membership.path("account_id").asLong(),
                    time(membership.path("joined_at")),
                    time(membership.path("left_at")),
                    List.copyOf(leagues)));
        }

        return new ReplayManifest(
                required(root, "season_id").asText(),
                required(root, "dataset").asText(),
                List.copyOf(events),
                Map.copyOf(players),
                List.copyOf(memberships));
    }

    private static Event event(JsonNode event) {
        List<Team> teams = new ArrayList<>();
        for (JsonNode team : event.path("teams")) {
            teams.add(new Team(
                    team.path("opendota_team_id").asLong(),
                    team.path("name").asText(),
                    text(team.path("tag")),
                    text(team.path("logo_url"))));
        }

        List<Series> series = new ArrayList<>();
        for (JsonNode item : event.path("series")) {
            series.add(series(item));
        }

        Map<Long, List<RosterEntry>> rosters = new LinkedHashMap<>();
        event.path("rosters").properties().forEach(entry -> {
            List<RosterEntry> rows = new ArrayList<>();
            for (JsonNode row : entry.getValue()) {
                rows.add(new RosterEntry(
                        row.path("account_id").asLong(),
                        row.path("games").asInt(),
                        "starter".equals(row.path("role").asText())));
            }
            rosters.put(Long.parseLong(entry.getKey()), List.copyOf(rows));
        });

        List<String> problems = new ArrayList<>();
        event.path("problems").forEach(problem -> problems.add(problem.asText()));

        List<Group> groups = new ArrayList<>();
        for (JsonNode group : event.path("groups")) {
            groups.add(group(group));
        }

        return new Event(
                required(event, "league_id").asLong(),
                required(event, "name").asText(),
                event.path("load_order").asInt(2),
                time(event.path("starts_at")),
                List.copyOf(teams),
                List.copyOf(series),
                List.copyOf(groups),
                Map.copyOf(rosters),
                List.copyOf(problems));
    }

    private static Group group(JsonNode group) {
        String format = required(group, "format").asText();
        if (!GROUP_FORMATS.contains(format)) {
            throw new IllegalArgumentException("Replay manifest has an unknown group format '%s'.".formatted(format));
        }

        List<Long> teamIds = new ArrayList<>();
        group.path("team_ids").forEach(team -> teamIds.add(team.asLong()));
        int sortOrder = required(group, "sort_order").asInt();
        if (sortOrder < 1) {
            throw new IllegalArgumentException("Replay manifest has a group with sort order %d.".formatted(sortOrder));
        }

        return new Group(
                required(group, "name").asText(),
                required(group, "stage").asText(),
                format,
                sortOrder,
                List.copyOf(teamIds));
    }

    private static Series series(JsonNode series) {
        List<Long> teamIds = new ArrayList<>();
        series.path("team_ids").forEach(team -> teamIds.add(team.asLong()));

        Map<Long, Integer> score = new LinkedHashMap<>();
        series.path("score").properties().forEach(entry -> score.put(Long.parseLong(entry.getKey()), entry.getValue().asInt()));

        List<Game> games = new ArrayList<>();
        for (JsonNode game : series.path("games")) {
            games.add(new Game(
                    required(game, "match_id").asLong(),
                    required(game, "game_number").asInt(),
                    time(game.path("start_time")),
                    game.path("duration").isNumber() ? game.path("duration").asInt() : null,
                    longOrNull(game.path("radiant_team_id")),
                    longOrNull(game.path("dire_team_id")),
                    game.path("radiant_win").isBoolean() ? game.path("radiant_win").asBoolean() : null));
        }

        return new Series(
                required(series, "key").asText(),
                longOrNull(series.path("series_id")),
                required(series, "best_of").asInt(),
                List.copyOf(teamIds),
                Map.copyOf(score),
                longOrNull(series.path("winner_team_id")),
                series.path("draw").asBoolean(false),
                series.path("stage").asText("Main event"),
                series.path("round_number").asInt(1),
                series.path("round_name").asText("Main event"),
                text(series.path("bracket_section")),
                sources(series.path("sources")),
                text(series.path("group")),
                List.copyOf(games));
    }

    private static Map<Long, Source> sources(JsonNode sources) {
        Map<Long, Source> result = new LinkedHashMap<>();
        sources.properties().forEach(entry -> {
            String type = required(entry.getValue(), "type").asText();
            if (!"winner".equals(type) && !"loser".equals(type)) {
                throw new IllegalArgumentException("Replay manifest has an unknown slot source '%s'.".formatted(type));
            }
            result.put(Long.parseLong(entry.getKey()), new Source(type, required(entry.getValue(), "series").asText()));
        });
        return Map.copyOf(result);
    }

    private static JsonNode required(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            throw new IllegalArgumentException("Replay manifest is missing '%s'.".formatted(field));
        }

        return value;
    }

    private static OffsetDateTime time(JsonNode node) {
        return node.isTextual() ? OffsetDateTime.parse(node.asText()) : null;
    }

    private static Long longOrNull(JsonNode node) {
        return node.isNumber() ? node.asLong() : null;
    }

    private static String text(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank() ? node.asText().trim() : null;
    }
}
