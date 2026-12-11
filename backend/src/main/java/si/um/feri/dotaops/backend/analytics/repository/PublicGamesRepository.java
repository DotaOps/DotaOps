package si.um.feri.dotaops.backend.analytics.repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Build;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.DraftEntry;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Items;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Kill;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Objective;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Player;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.PlayerLaning;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Purchase;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Series;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.SeriesGame;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.SkillUpgrade;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Teamfight;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Timeline;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Vision;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameLaning;
import si.um.feri.dotaops.backend.analytics.domain.PublicGamePage;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.AbilityRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.ItemRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PatchRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.SeriesRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TournamentRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameSummary;
import si.um.feri.dotaops.backend.analytics.repository.PublicStatsRepository.Sql;
import si.um.feri.dotaops.backend.tournament.domain.PublicTeamVisibility;

/**
 * The public games list and game page of the public analytics plan, phase 3 ({@code docs/reference/public-analytics-api.md}
 * sections 10-14). A game is public exactly when the stats tables count it ({@link PublicStatsRepository#PUBLIC_ROWS})
 * and it has a Dota match id; any other game is not found. Only public fields are read: no account ids, payloads or
 * import data. The signed-in player's own game page ({@link #findOwnGame}) is built by the same code.
 */
@Repository
public class PublicGamesRepository {

    /** Kills and deaths "at 10" are those before 10:00 of game time. */
    static final int LANING_END_SECONDS = 600;

    private static final int RADIANT_SLOT_LIMIT = 128;
    private static final int FIRST_FULL_NORMALIZER = 3;
    private static final List<String> MAIN_ITEM_SLOTS = List.of("item_0", "item_1", "item_2", "item_3", "item_4", "item_5");
    private static final List<String> BACKPACK_ITEM_SLOTS = List.of("backpack_0", "backpack_1", "backpack_2");
    private static final String NEUTRAL_ITEM_SLOT = "item_neutral";
    private static final List<String> BUILDING_OBJECTIVES = List.of("tower", "barracks", "ancient");

    /**
     * The header columns of a game ({@code mg}, {@code m}, {@code t}, the teams {@code rt} and {@code dt} and the
     * patch {@code pa}); read by {@link #mapHeader}.
     */
    private static final String GAME_COLUMNS = """
              mg.id as game_id,
              mg.dota_match_id,
              mg.game_number,
              coalesce(mg.started_at, m.started_at) as played_at,
              mg.duration_seconds,
              mg.patch_id,
              pa.name as patch_name,
              mg.opendota_parse_version,
              mg.analytics_normalizer_version,
              t.id as tournament_id,
              t.slug as tournament_slug,
              t.title as tournament_title,
              m.id as series_id,
              m.stage_name,
              m.round_name,
              m.round_number,
              m.series_number,
              m.best_of,
              rt.id as radiant_team_id,
              rt.name as radiant_team_name,
              rt.tag as radiant_team_tag,
              """ + PublicTeamVisibility.slug("rt") + """
                   as radiant_team_slug,
              rt.logo_url as radiant_team_logo_url,
              dt.id as dire_team_id,
              dt.name as dire_team_name,
              dt.tag as dire_team_tag,
              """ + PublicTeamVisibility.slug("dt") + """
                   as dire_team_slug,
              dt.logo_url as dire_team_logo_url,
              mg.radiant_score,
              mg.dire_score,
            """ + winnerSide("mg") + " as winner_side\n";

    /** The game page's extra header columns, after {@link #GAME_COLUMNS}; read by {@link #findGamePage}. */
    private static final String GAME_PAGE_COLUMNS = """
              , mg.match_id,
              mg.first_blood_seconds,
              mg.radiant_gold_adv,
              mg.radiant_xp_adv
            """;

    /** Joins the header of the games in CTE {@code pg} (column {@code game_id}). */
    private static final String GAME_FROM = """
              from pg
              join public.match_games mg on mg.id = pg.game_id
              join public.matches m on m.id = mg.match_id
              join public.tournaments t on t.id = m.tournament_id
              left join public.teams rt on rt.id = mg.radiant_team_id
              left join public.teams dt on dt.id = mg.dire_team_id
              left join public.patches pa on pa.dota_patch_id = mg.patch_id
            """;

    /** A player row's hero ({@code h}) and linked profile ({@code pr}); read by {@link #mapHero} and {@link #mapPlayerRef}. */
    static final String HERO_AND_PROFILE_COLUMNS = """
              h.id as hero_id,
              h.dota_hero_id as hero_dota_id,
              coalesce(h.localized_name, h.name) as hero_name,
              h.slug as hero_slug,
              h.icon_url as hero_icon_url,
              h.image_url as hero_image_url,
              pr.id as profile_id,
              coalesce(nullif(btrim(pr.display_name), ''), pr.nickname) as player_name
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PublicGamesRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * One page of public games, newest first, with each side's player rows. The outer query always returns one row,
     * so the total is known even for a page past the end.
     */
    public PublicGamePage findGames(PublicGameQuery query) {
        Sql sql = new Sql();
        sql.append("""
                with pg as (
                  select mg.id as game_id
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                    and mg.dota_match_id is not null
                """);
        if (query.tournamentId() != null) {
            sql.append("    and m.tournament_id = ?\n", query.tournamentId());
        }
        if (query.seriesId() != null) {
            sql.append("    and m.id = ?\n", query.seriesId());
        }
        if (query.from() != null) {
            sql.append("    and coalesce(mg.started_at, m.started_at) >= ?\n", query.from());
        }
        if (query.to() != null) {
            sql.append("    and coalesce(mg.started_at, m.started_at) < ?\n", query.to());
        }
        if (query.patchId() != null) {
            sql.append("    and mg.patch_id = ?\n", query.patchId());
        }
        sql.append("  group by mg.id\n  having true\n");
        if (query.teamId() != null) {
            sql.append("    and bool_or(mp.team_id = ?)\n", query.teamId());
        }
        if (query.profileId() != null) {
            sql.append("    and bool_or(mp.profile_id = ?)\n", query.profileId());
        }
        if (query.heroId() != null) {
            sql.append("    and bool_or(mp.hero_id = ?)\n", query.heroId());
        }
        sql.append("""
                )
                , listed as (
                  select
                """ + GAME_COLUMNS + GAME_FROM + """
                )
                select
                  total.row_count as total_elements,
                  pick.*,
                  pl.player_slot,
                """ + HERO_AND_PROFILE_COLUMNS + """
                from (select count(*) as row_count from listed) total
                left join lateral (
                  select * from listed
                  order by played_at desc nulls last, dota_match_id::numeric desc
                  limit ? offset ?
                ) pick on true
                left join public.match_players pl on pl.match_game_id = pick.game_id
                left join public.heroes h on h.id = pl.hero_id
                left join public.profiles pr on pr.id = pl.profile_id
                order by pick.played_at desc nulls last, pick.dota_match_id::numeric desc, pl.player_slot
                """, query.size(), query.offset());

        long[] totalElements = {0};
        Map<UUID, GameHeader> headers = new LinkedHashMap<>();
        Map<UUID, List<PublicGameSummary.SidePlayer>> radiantPlayers = new HashMap<>();
        Map<UUID, List<PublicGameSummary.SidePlayer>> direPlayers = new HashMap<>();
        sql.query(jdbcTemplate, (resultSet, rowNumber) -> {
            totalElements[0] = resultSet.getLong("total_elements");
            UUID gameId = resultSet.getObject("game_id", UUID.class);
            if (gameId == null) {
                return null;
            }
            if (!headers.containsKey(gameId)) {
                headers.put(gameId, mapHeader(resultSet));
                radiantPlayers.put(gameId, new ArrayList<>());
                direPlayers.put(gameId, new ArrayList<>());
            }
            Integer slot = (Integer) resultSet.getObject("player_slot");
            if (slot != null) {
                PublicGameSummary.SidePlayer player =
                        new PublicGameSummary.SidePlayer(slot, mapHero(resultSet), mapPlayerRef(resultSet));
                (slot < RADIANT_SLOT_LIMIT ? radiantPlayers : direPlayers).get(gameId).add(player);
            }
            return null;
        });

        List<PublicGameSummary> items = new ArrayList<>();
        headers.forEach((gameId, header) -> items.add(new PublicGameSummary(
                header.dotaMatchId(),
                header.gameNumber(),
                header.startedAt(),
                header.durationSeconds(),
                header.patch(),
                header.parsed(),
                header.tournament(),
                header.series(),
                new PublicGameSummary.Side(header.radiantTeam(), header.radiantScore(),
                        List.copyOf(radiantPlayers.get(gameId))),
                new PublicGameSummary.Side(header.direTeam(), header.direScore(),
                        List.copyOf(direPlayers.get(gameId))),
                header.winnerSide())));

        return new PublicGamePage(List.copyOf(items), totalElements[0], query);
    }

    /** The game page of a public game, or empty when the game does not exist or is not public. */
    public Optional<PublicGameDetail> findGame(String dotaMatchId) {
        return findGamePage(
                """
                with pg as (
                  select distinct mg.id as game_id
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                    and mg.dota_match_id = ?
                )
                select
                """ + GAME_COLUMNS + GAME_PAGE_COLUMNS + """
                  , true as public_game
                """ + GAME_FROM,
                AnalyticsRepository.ROW_OUTCOME_JOIN,
                null,
                dotaMatchId);
    }

    /**
     * The game page of a game in which the profile has a player row, the player's own game page
     * ({@code docs/reference/own-game-api.md}): standalone games ("Import my recent matches", replay uploads) and
     * tournament games alike, unless the game or its series is cancelled. Only the player's own row names its player.
     * The tournament, the series and the team page slugs are kept only when the game is also public, so the page
     * links to nothing private. Empty when the game does not exist or the profile did not play in it.
     */
    public Optional<PublicGameDetail> findOwnGame(String dotaMatchId, UUID profileId) {
        return findGamePage(
                """
                with pg as (
                  select mg.id as game_id
                  from public.match_games mg
                  left join public.matches m on m.id = mg.match_id
                  where mg.dota_match_id = ?
                    and mg.status <> 'cancelled'
                    and (m.id is null or m.status <> 'cancelled')
                    and exists (
                      select 1 from public.match_players own_row
                      where own_row.match_game_id = mg.id and own_row.profile_id = ?
                    )
                )
                select
                """ + GAME_COLUMNS + GAME_PAGE_COLUMNS + """
                  , exists (
                      select 1
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                        and mg.id = pg.game_id
                    ) as public_game
                  from pg
                  join public.match_games mg on mg.id = pg.game_id
                  left join public.matches m on m.id = mg.match_id
                  left join public.tournaments t on t.id = m.tournament_id
                  left join public.teams rt on rt.id = mg.radiant_team_id
                  left join public.teams dt on dt.id = mg.dire_team_id
                  left join public.patches pa on pa.dota_patch_id = mg.patch_id
                """,
                "cross join lateral (select " + PersonalAnalyticsRepository.OWN_GAME_OUTCOME + " as won) outcome\n",
                profileId,
                dotaMatchId,
                profileId);
    }

    /**
     * Builds a game page from a header query that selects {@link #GAME_COLUMNS}, {@link #GAME_PAGE_COLUMNS} and
     * {@code public_game}. {@code outcomeJoin} decides each player's {@code won}; with {@code ownerProfileId} only
     * that profile's rows name their player.
     */
    private Optional<PublicGameDetail> findGamePage(String headerSql, String outcomeJoin, UUID ownerProfileId,
            Object... arguments) {
        List<HeaderRow> headers = jdbcTemplate.query(
                headerSql,
                (resultSet, rowNumber) -> new HeaderRow(
                        mapHeader(resultSet),
                        resultSet.getObject("match_id", UUID.class),
                        (Integer) resultSet.getObject("first_blood_seconds"),
                        integers(resultSet.getArray("radiant_gold_adv")),
                        integers(resultSet.getArray("radiant_xp_adv")),
                        (Integer) resultSet.getObject("opendota_parse_version"),
                        resultSet.getObject("analytics_normalizer_version") == null
                                ? null
                                : resultSet.getInt("analytics_normalizer_version"),
                        resultSet.getBoolean("public_game")),
                arguments);
        if (headers.isEmpty()) {
            return Optional.empty();
        }

        HeaderRow row = headers.getFirst();
        GameHeader header = row.header();
        UUID gameId = header.gameId();
        boolean full = header.parsed()
                && row.normalizerVersion() != null
                && row.normalizerVersion() >= FIRST_FULL_NORMALIZER;

        List<Kill> kills = full ? findKills(gameId) : null;
        List<PlayerRow> playerRows = findPlayers(gameId, outcomeJoin, ownerProfileId);
        Map<Integer, TimelineRow> timelines = full ? findTimelines(gameId) : Map.of();
        Map<UUID, HeroAverages> heroAverages = findHeroAverages(gameId);
        Catalog catalog = findCatalog(gameId);

        List<Player> players = new ArrayList<>();
        List<PublicGameLaning.Entry> laneEntries = new ArrayList<>();
        for (PlayerRow playerRow : playerRows) {
            players.add(toPlayer(playerRow, kills, timelines.get(playerRow.slot()),
                    playerRow.hero() == null ? null : heroAverages.get(playerRow.hero().id()), catalog));
            laneEntries.add(new PublicGameLaning.Entry(
                    playerRow.slot(), playerRow.lane(), playerRow.isRoaming(), playerRow.gold10(), playerRow.xp10()));
        }

        Timeline timeline = full
                ? new Timeline(
                        row.radiantGoldAdv() == null ? List.of() : row.radiantGoldAdv(),
                        row.radiantXpAdv() == null ? List.of() : row.radiantXpAdv(),
                        kills,
                        findTeamfights(gameId),
                        null)
                : null;

        // A game outside the public dataset (only reached through the own game page) links to no public page.
        boolean publicGame = row.publicGame();
        return Optional.of(new PublicGameDetail(
                header.dotaMatchId(),
                header.gameNumber(),
                header.startedAt(),
                header.durationSeconds(),
                header.patch(),
                header.parsed(),
                full ? PublicGameDetail.STATE_FULL : PublicGameDetail.STATE_PARTIAL,
                publicGame ? header.tournament() : null,
                publicGame ? findSeries(header.series(), row.seriesId(), gameId) : null,
                new PublicGameDetail.Side(publicGame ? header.radiantTeam() : withoutPage(header.radiantTeam()),
                        header.radiantScore()),
                new PublicGameDetail.Side(publicGame ? header.direTeam() : withoutPage(header.direTeam()),
                        header.direScore()),
                header.winnerSide(),
                row.firstBloodSeconds(),
                findDraft(gameId),
                List.copyOf(players),
                findObjectives(gameId),
                timeline,
                header.parsed() ? PublicGameLaning.of(laneEntries) : null));
    }

    // --- game page parts -------------------------------------------------------------------------------------------

    /** Every game of the series that is not cancelled; only games with a page carry their Dota match id. */
    private Series findSeries(SeriesRef series, UUID seriesId, UUID currentGameId) {
        List<SeriesGame> games = jdbcTemplate.query(
                """
                select
                  sg.id,
                  sg.game_number,
                  sg.dota_match_id,
                """ + winnerSide("sg") + """
                   as winner_side,
                  exists (
                    select 1
                    from public.match_players mp
                    join public.match_games mg on mg.id = mp.match_game_id
                """ + AnalyticsRepository.ROW_OUTCOME_JOIN + """
                    where mg.id = sg.id and outcome.won is not null
                  ) as has_page
                from public.match_games sg
                where sg.match_id = ? and sg.status <> 'cancelled'
                order by sg.game_number, sg.id
                """,
                (resultSet, rowNumber) -> {
                    UUID id = resultSet.getObject("id", UUID.class);
                    return new SeriesGame(
                            (Integer) resultSet.getObject("game_number"),
                            resultSet.getBoolean("has_page") ? resultSet.getString("dota_match_id") : null,
                            resultSet.getString("winner_side"),
                            id.equals(currentGameId));
                },
                seriesId);
        return new Series(
                series.id(),
                series.stageName(),
                series.roundName(),
                series.roundNumber(),
                series.seriesNumber(),
                series.bestOf(),
                List.copyOf(games));
    }

    private List<DraftEntry> findDraft(UUID gameId) {
        return jdbcTemplate.query(
                """
                select
                  d.draft_order,
                  d.is_pick,
                  d.team_side,
                  d.dota_hero_id,
                  h.id as hero_id,
                  h.dota_hero_id as hero_dota_id,
                  coalesce(h.localized_name, h.name) as hero_name,
                  h.slug as hero_slug,
                  h.icon_url as hero_icon_url,
                  h.image_url as hero_image_url
                from public.match_game_draft d
                left join public.heroes h on h.id = d.hero_id
                where d.match_game_id = ?
                order by d.draft_order
                """,
                (resultSet, rowNumber) -> new DraftEntry(
                        resultSet.getInt("draft_order"),
                        resultSet.getBoolean("is_pick"),
                        resultSet.getString("team_side"),
                        (Integer) resultSet.getObject("dota_hero_id"),
                        mapHero(resultSet)),
                gameId);
    }

    private List<Objective> findObjectives(UUID gameId) {
        return jdbcTemplate.query(
                """
                select time_seconds, objective, team_side, player_slot, detail
                from public.match_game_objectives
                where match_game_id = ?
                order by seq
                """,
                (resultSet, rowNumber) -> {
                    String objective = resultSet.getString("objective");
                    return new Objective(
                            resultSet.getInt("time_seconds"),
                            objective,
                            resultSet.getString("team_side"),
                            (Integer) resultSet.getObject("player_slot"),
                            BUILDING_OBJECTIVES.contains(objective) ? resultSet.getString("detail") : null);
                },
                gameId);
    }

    private List<Kill> findKills(UUID gameId) {
        return jdbcTemplate.query(
                """
                select time_seconds, killer_slot, victim_slot
                from public.match_game_kills
                where match_game_id = ?
                order by seq
                """,
                (resultSet, rowNumber) -> new Kill(
                        resultSet.getInt("time_seconds"),
                        resultSet.getInt("killer_slot"),
                        (Integer) resultSet.getObject("victim_slot")),
                gameId);
    }

    private List<Teamfight> findTeamfights(UUID gameId) {
        return jdbcTemplate.query(
                """
                select start_seconds, end_seconds, last_death_seconds, deaths,
                  radiant_gold_delta, dire_gold_delta, radiant_xp_delta, dire_xp_delta
                from public.match_game_teamfights
                where match_game_id = ?
                order by seq
                """,
                (resultSet, rowNumber) -> new Teamfight(
                        resultSet.getInt("start_seconds"),
                        resultSet.getInt("end_seconds"),
                        (Integer) resultSet.getObject("last_death_seconds"),
                        resultSet.getInt("deaths"),
                        (Integer) resultSet.getObject("radiant_gold_delta"),
                        (Integer) resultSet.getObject("dire_gold_delta"),
                        (Integer) resultSet.getObject("radiant_xp_delta"),
                        (Integer) resultSet.getObject("dire_xp_delta")),
                gameId);
    }

    /** The rows by slot; with {@code ownerProfileId}, other profiles' rows show no player. */
    private List<PlayerRow> findPlayers(UUID gameId, String outcomeJoin, UUID ownerProfileId) {
        return jdbcTemplate.query(
                """
                select
                  mp.player_slot,
                  mp.team_id,
                  outcome.won,
                  mp.position,
                  mp.position_confidence,
                  mp.lane,
                  mp.lane_role,
                  mp.is_roaming,
                  mp.level,
                  mp.kills,
                  mp.deaths,
                  mp.assists,
                  mp.last_hits,
                  mp.denies,
                  mp.gold_per_min,
                  mp.xp_per_min,
                  mp.net_worth,
                  mp.hero_damage,
                  mp.tower_damage,
                  mp.hero_healing,
                  mp.items::text as items,
                  mp.observers_placed,
                  mp.sentries_placed,
                  mp.observers_killed,
                  mp.sentries_killed,
                  mp.camps_stacked,
                  mp.stun_seconds,
                  mp.teamfight_participation,
                  mp.tower_kills,
                  mp.roshan_kills,
                  mp.firstblood_claimed,
                  mp.gold_10,
                  mp.xp_10,
                  mp.last_hits_10,
                  mp.denies_10,
                  mp.lane_efficiency_pct,
                """ + HERO_AND_PROFILE_COLUMNS + """
                from public.match_players mp
                join public.match_games mg on mg.id = mp.match_game_id
                """ + outcomeJoin + """
                left join public.heroes h on h.id = mp.hero_id
                left join public.profiles pr on pr.id = mp.profile_id
                where mp.match_game_id = ?
                order by mp.player_slot, mp.id
                """,
                (resultSet, rowNumber) -> new PlayerRow(
                        resultSet.getInt("player_slot"),
                        mapHero(resultSet),
                        ownedPlayerRef(mapPlayerRef(resultSet), ownerProfileId),
                        resultSet.getObject("team_id", UUID.class),
                        (Boolean) resultSet.getObject("won"),
                        smallint(resultSet, "position"),
                        resultSet.getString("position_confidence"),
                        smallint(resultSet, "lane"),
                        resultSet.getString("lane_role"),
                        (Boolean) resultSet.getObject("is_roaming"),
                        (Integer) resultSet.getObject("level"),
                        (Integer) resultSet.getObject("kills"),
                        (Integer) resultSet.getObject("deaths"),
                        (Integer) resultSet.getObject("assists"),
                        (Integer) resultSet.getObject("last_hits"),
                        (Integer) resultSet.getObject("denies"),
                        (Integer) resultSet.getObject("gold_per_min"),
                        (Integer) resultSet.getObject("xp_per_min"),
                        (Integer) resultSet.getObject("net_worth"),
                        (Integer) resultSet.getObject("hero_damage"),
                        (Integer) resultSet.getObject("tower_damage"),
                        (Integer) resultSet.getObject("hero_healing"),
                        resultSet.getString("items"),
                        new Vision(
                                (Integer) resultSet.getObject("observers_placed"),
                                (Integer) resultSet.getObject("sentries_placed"),
                                (Integer) resultSet.getObject("observers_killed"),
                                (Integer) resultSet.getObject("sentries_killed"),
                                (Integer) resultSet.getObject("camps_stacked"),
                                resultSet.getBigDecimal("stun_seconds"),
                                resultSet.getBigDecimal("teamfight_participation"),
                                (Integer) resultSet.getObject("tower_kills"),
                                (Integer) resultSet.getObject("roshan_kills"),
                                (Boolean) resultSet.getObject("firstblood_claimed")),
                        (Integer) resultSet.getObject("gold_10"),
                        (Integer) resultSet.getObject("xp_10"),
                        (Integer) resultSet.getObject("last_hits_10"),
                        (Integer) resultSet.getObject("denies_10"),
                        smallint(resultSet, "lane_efficiency_pct")),
                gameId);
    }

    /** Timeline rows by slot: gold at minute 5 (the sixth entry of {@code gold_t}), purchases and skill order. */
    private Map<Integer, TimelineRow> findTimelines(UUID gameId) {
        Map<Integer, TimelineRow> timelines = new HashMap<>();
        jdbcTemplate.query(
                """
                select player_slot, gold_t[6] as gold_5, purchase_times, purchase_item_keys, ability_upgrade_ids
                from public.match_player_timelines
                where match_game_id = ?
                """,
                (resultSet, rowNumber) -> {
                    Array keys = resultSet.getArray("purchase_item_keys");
                    timelines.put(resultSet.getInt("player_slot"), new TimelineRow(
                            (Integer) resultSet.getObject("gold_5"),
                            integers(resultSet.getArray("purchase_times")),
                            keys == null ? null : Arrays.asList((String[]) keys.getArray()),
                            integers(resultSet.getArray("ability_upgrade_ids"))));
                    return null;
                },
                gameId);
        return timelines;
    }

    /**
     * Mean gold and last hits at minute 10 over every counted public row (no filters) of each hero in the game, two
     * decimals; heroes without a value are absent.
     */
    private Map<UUID, HeroAverages> findHeroAverages(UUID gameId) {
        Map<UUID, HeroAverages> averages = new HashMap<>();
        jdbcTemplate.query(
                """
                select
                  mp.hero_id,
                  round(avg(mp.gold_10), 2) as avg_gold_10,
                  round(avg(mp.last_hits_10), 2) as avg_last_hits_10
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                    and mp.hero_id in (
                      select game_row.hero_id from public.match_players game_row
                      where game_row.match_game_id = ? and game_row.hero_id is not null
                    )
                group by mp.hero_id
                """,
                (resultSet, rowNumber) -> {
                    averages.put(resultSet.getObject("hero_id", UUID.class), new HeroAverages(
                            resultSet.getBigDecimal("avg_gold_10"),
                            resultSet.getBigDecimal("avg_last_hits_10")));
                    return null;
                },
                gameId);
        return averages;
    }

    /** The catalog rows that the game's final items, purchases and skill order refer to. */
    private Catalog findCatalog(UUID gameId) {
        Map<Integer, ItemRef> itemsById = new HashMap<>();
        Map<String, ItemRef> itemsByKey = new HashMap<>();
        jdbcTemplate.query(
                """
                select it.dota_item_id, it.key, it.name, it.cost, it.image_url
                from public.items it
                where it.dota_item_id in (
                    select slot.value::integer
                    from public.match_players mp
                    cross join lateral jsonb_each_text(mp.items) slot
                    where mp.match_game_id = ? and slot.value ~ '^[0-9]{1,9}$'
                  )
                  or it.key in (
                    select unnest(tl.purchase_item_keys)
                    from public.match_player_timelines tl
                    where tl.match_game_id = ?
                  )
                """,
                (resultSet, rowNumber) -> {
                    ItemRef item = new ItemRef(
                            resultSet.getInt("dota_item_id"),
                            resultSet.getString("key"),
                            resultSet.getString("name"),
                            (Integer) resultSet.getObject("cost"),
                            resultSet.getString("image_url"));
                    itemsById.put(item.id(), item);
                    itemsByKey.put(item.key(), item);
                    return null;
                },
                gameId,
                gameId);

        Map<Integer, AbilityRef> abilities = new HashMap<>();
        jdbcTemplate.query(
                """
                select ab.dota_ability_id, ab.key, ab.name, ab.is_talent, ab.image_url
                from public.abilities ab
                where ab.dota_ability_id in (
                  select unnest(tl.ability_upgrade_ids)
                  from public.match_player_timelines tl
                  where tl.match_game_id = ?
                )
                """,
                (resultSet, rowNumber) -> {
                    AbilityRef ability = new AbilityRef(
                            resultSet.getInt("dota_ability_id"),
                            resultSet.getString("key"),
                            resultSet.getString("name"),
                            resultSet.getBoolean("is_talent"),
                            resultSet.getString("image_url"));
                    abilities.put(ability.id(), ability);
                    return null;
                },
                gameId);
        return new Catalog(itemsById, itemsByKey, abilities);
    }

    // --- assembling a player ---------------------------------------------------------------------------------------

    private Player toPlayer(PlayerRow row, List<Kill> kills, TimelineRow timeline, HeroAverages heroAverages,
            Catalog catalog) {
        Integer kills10 = null;
        Integer deaths10 = null;
        if (kills != null) {
            int killed = 0;
            int died = 0;
            for (Kill kill : kills) {
                if (kill.timeSeconds() >= LANING_END_SECONDS) {
                    continue;
                }
                if (kill.killerSlot() == row.slot()) {
                    killed++;
                }
                if (kill.victimSlot() != null && kill.victimSlot() == row.slot()) {
                    died++;
                }
            }
            kills10 = killed;
            deaths10 = died;
        }

        BigDecimal heroAvgGold10 = heroAverages == null ? null : heroAverages.gold10();
        BigDecimal heroAvgLastHits10 = heroAverages == null ? null : heroAverages.lastHits10();
        PlayerLaning laning = new PlayerLaning(
                timeline == null ? null : timeline.gold5(),
                row.gold10(),
                row.xp10(),
                row.lastHits10(),
                row.denies10(),
                kills10,
                deaths10,
                row.laneEfficiencyPct(),
                heroAvgGold10,
                minus(row.gold10(), heroAvgGold10),
                heroAvgLastHits10,
                minus(row.lastHits10(), heroAvgLastHits10));

        return new Player(
                row.slot(),
                row.slot() < RADIANT_SLOT_LIMIT ? "RADIANT" : "DIRE",
                row.hero(),
                row.player(),
                row.teamId(),
                row.won(),
                row.position(),
                row.positionConfidence(),
                row.lane(),
                row.laneRole(),
                row.isRoaming(),
                row.level(),
                row.kills(),
                row.deaths(),
                row.assists(),
                row.lastHits(),
                row.denies(),
                row.gpm(),
                row.xpm(),
                row.netWorth(),
                row.heroDamage(),
                row.towerDamage(),
                row.healing(),
                items(row.itemsJson(), catalog),
                row.vision(),
                laning,
                timeline == null ? null : build(timeline, catalog));
    }

    private Items items(String itemsJson, Catalog catalog) {
        if (itemsJson == null) {
            return null;
        }
        JsonNode slots;
        try {
            slots = objectMapper.readTree(itemsJson);
        } catch (Exception exception) {
            return null;
        }
        if (slots == null || !slots.isObject() || !hasAnySlot(slots)) {
            return null;
        }
        List<ItemRef> main = new ArrayList<>();
        for (String slot : MAIN_ITEM_SLOTS) {
            main.add(itemInSlot(slots, slot, catalog));
        }
        List<ItemRef> backpack = new ArrayList<>();
        for (String slot : BACKPACK_ITEM_SLOTS) {
            backpack.add(itemInSlot(slots, slot, catalog));
        }
        return new Items(
                Collections.unmodifiableList(main),
                Collections.unmodifiableList(backpack),
                itemInSlot(slots, NEUTRAL_ITEM_SLOT, catalog));
    }

    /** An object without any of the ten slot keys (the column default {@code {}}) means no item data. */
    private static boolean hasAnySlot(JsonNode slots) {
        if (slots.has(NEUTRAL_ITEM_SLOT)) {
            return true;
        }
        for (String slot : MAIN_ITEM_SLOTS) {
            if (slots.has(slot)) {
                return true;
            }
        }
        for (String slot : BACKPACK_ITEM_SLOTS) {
            if (slots.has(slot)) {
                return true;
            }
        }
        return false;
    }

    /** The item in a slot; null for an empty slot (missing, not an integer, or not positive). */
    private static ItemRef itemInSlot(JsonNode slots, String slot, Catalog catalog) {
        JsonNode value = slots.get(slot);
        if (value == null || !value.canConvertToInt() || !value.isIntegralNumber() || value.intValue() <= 0) {
            return null;
        }
        int id = value.intValue();
        ItemRef known = catalog.itemsById().get(id);
        return known != null ? known : new ItemRef(id, null, null, null, null);
    }

    private static Build build(TimelineRow timeline, Catalog catalog) {
        List<Purchase> purchases = new ArrayList<>();
        if (timeline.purchaseTimes() != null && timeline.purchaseKeys() != null) {
            for (int index = 0; index < timeline.purchaseTimes().size(); index++) {
                String key = timeline.purchaseKeys().get(index);
                ItemRef known = catalog.itemsByKey().get(key);
                purchases.add(new Purchase(
                        timeline.purchaseTimes().get(index),
                        known != null ? known : new ItemRef(null, key, null, null, null)));
            }
        }
        List<SkillUpgrade> skillOrder = new ArrayList<>();
        if (timeline.abilityIds() != null) {
            for (int index = 0; index < timeline.abilityIds().size(); index++) {
                int id = timeline.abilityIds().get(index);
                AbilityRef known = catalog.abilities().get(id);
                skillOrder.add(new SkillUpgrade(
                        index + 1,
                        known != null ? known : new AbilityRef(id, null, null, null, null)));
            }
        }
        return new Build(List.copyOf(purchases), List.copyOf(skillOrder));
    }

    private static BigDecimal minus(Integer value, BigDecimal average) {
        return value == null || average == null ? null : BigDecimal.valueOf(value).subtract(average);
    }

    // --- mapping ---------------------------------------------------------------------------------------------------

    /**
     * The winner's side of game {@code alias}: the stored side, else the side whose team is the winner, else null.
     */
    static String winnerSide(String alias) {
        return """
                coalesce(%1$s.winner_side, case
                    when %1$s.winner_team_id is null then null
                    when %1$s.winner_team_id = %1$s.radiant_team_id then 'RADIANT'
                    when %1$s.winner_team_id = %1$s.dire_team_id then 'DIRE'
                  end)""".formatted(alias);
    }

    private static GameHeader mapHeader(ResultSet resultSet) throws SQLException {
        Integer patchId = (Integer) resultSet.getObject("patch_id");
        return new GameHeader(
                resultSet.getObject("game_id", UUID.class),
                resultSet.getString("dota_match_id"),
                (Integer) resultSet.getObject("game_number"),
                resultSet.getObject("played_at", OffsetDateTime.class),
                (Integer) resultSet.getObject("duration_seconds"),
                patchId == null ? null : new PatchRef(patchId, resultSet.getString("patch_name")),
                resultSet.getObject("opendota_parse_version") != null,
                new TournamentRef(
                        resultSet.getObject("tournament_id", UUID.class),
                        resultSet.getString("tournament_slug"),
                        resultSet.getString("tournament_title")),
                new SeriesRef(
                        resultSet.getObject("series_id", UUID.class),
                        resultSet.getString("stage_name"),
                        resultSet.getString("round_name"),
                        (Integer) resultSet.getObject("round_number"),
                        (Integer) resultSet.getObject("series_number"),
                        (Integer) resultSet.getObject("best_of")),
                mapTeam(resultSet, "radiant_team_"),
                (Integer) resultSet.getObject("radiant_score"),
                mapTeam(resultSet, "dire_team_"),
                (Integer) resultSet.getObject("dire_score"),
                resultSet.getString("winner_side"));
    }

    private static TeamRef mapTeam(ResultSet resultSet, String prefix) throws SQLException {
        UUID id = resultSet.getObject(prefix + "id", UUID.class);
        if (id == null) {
            return null;
        }
        return new TeamRef(
                id,
                resultSet.getString(prefix + "name"),
                resultSet.getString(prefix + "tag"),
                resultSet.getString(prefix + "slug"),
                resultSet.getString(prefix + "logo_url"));
    }

    static HeroRef mapHero(ResultSet resultSet) throws SQLException {
        UUID id = resultSet.getObject("hero_id", UUID.class);
        if (id == null) {
            return null;
        }
        return new HeroRef(
                id,
                (Integer) resultSet.getObject("hero_dota_id"),
                resultSet.getString("hero_name"),
                resultSet.getString("hero_slug"),
                resultSet.getString("hero_icon_url"),
                resultSet.getString("hero_image_url"));
    }

    static PlayerRef mapPlayerRef(ResultSet resultSet) throws SQLException {
        UUID id = resultSet.getObject("profile_id", UUID.class);
        return id == null ? null : new PlayerRef(id, resultSet.getString("player_name"));
    }

    /** The player of a row; on an own game page ({@code ownerProfileId} set) only the owner is named. */
    private static PlayerRef ownedPlayerRef(PlayerRef player, UUID ownerProfileId) {
        if (ownerProfileId == null || player == null) {
            return player;
        }
        return ownerProfileId.equals(player.profileId()) ? player : null;
    }

    /** The team without its page: its slug is the link, and a game outside the public dataset links nowhere. */
    private static TeamRef withoutPage(TeamRef team) {
        return team == null ? null : new TeamRef(team.id(), team.name(), team.tag(), null, team.logoUrl());
    }

    private static Integer smallint(ResultSet resultSet, String column) throws SQLException {
        Object value = resultSet.getObject(column);
        return value == null ? null : ((Number) value).intValue();
    }

    private static List<Integer> integers(Array array) throws SQLException {
        if (array == null) {
            return null;
        }
        return Arrays.asList((Integer[]) array.getArray());
    }

    private record GameHeader(
            UUID gameId,
            String dotaMatchId,
            Integer gameNumber,
            OffsetDateTime startedAt,
            Integer durationSeconds,
            PatchRef patch,
            boolean parsed,
            TournamentRef tournament,
            SeriesRef series,
            TeamRef radiantTeam,
            Integer radiantScore,
            TeamRef direTeam,
            Integer direScore,
            String winnerSide
    ) {
    }

    private record HeaderRow(
            GameHeader header,
            UUID seriesId,
            Integer firstBloodSeconds,
            List<Integer> radiantGoldAdv,
            List<Integer> radiantXpAdv,
            Integer parseVersion,
            Integer normalizerVersion,
            boolean publicGame
    ) {
    }

    private record PlayerRow(
            int slot,
            HeroRef hero,
            PlayerRef player,
            UUID teamId,
            Boolean won,
            Integer position,
            String positionConfidence,
            Integer lane,
            String laneRole,
            Boolean isRoaming,
            Integer level,
            Integer kills,
            Integer deaths,
            Integer assists,
            Integer lastHits,
            Integer denies,
            Integer gpm,
            Integer xpm,
            Integer netWorth,
            Integer heroDamage,
            Integer towerDamage,
            Integer healing,
            String itemsJson,
            Vision vision,
            Integer gold10,
            Integer xp10,
            Integer lastHits10,
            Integer denies10,
            Integer laneEfficiencyPct
    ) {
    }

    private record TimelineRow(Integer gold5, List<Integer> purchaseTimes, List<String> purchaseKeys,
            List<Integer> abilityIds) {
    }

    private record HeroAverages(BigDecimal gold10, BigDecimal lastHits10) {
    }

    private record Catalog(Map<Integer, ItemRef> itemsById, Map<String, ItemRef> itemsByKey,
            Map<Integer, AbilityRef> abilities) {
    }
}
