package si.um.feri.dotaops.backend.analytics.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TournamentRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics.Series;
import si.um.feri.dotaops.backend.tournament.domain.PublicTeamVisibility;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

/**
 * Reads one public series for the series panel ({@code docs/reference/public-analytics-api.md} section 21): the series, its
 * games with their import state, and the counted player rows of its imported games. Three statements whatever the
 * series' size; the totals are summed by {@code PublicSeriesService}. Account ids are read only to keep an unlinked
 * player's games together and never leave this class.
 */
@Repository
public class PublicSeriesRepository {

    private static final int RADIANT_SLOT_LIMIT = 128;

    private final JdbcTemplate jdbcTemplate;

    public PublicSeriesRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** The series and its tournament, or empty when the series does not exist or its tournament is not public. */
    public Optional<SeriesHeader> findSeries(UUID matchId) {
        return jdbcTemplate.query(
                """
                select
                  m.id,
                  m.status::text as status,
                  m.stage_name,
                  m.round_name,
                  m.round_number,
                  m.series_number,
                  m.best_of,
                  m.scheduled_at,
                  m.started_at,
                  m.finished_at,
                  m.score_a,
                  m.score_b,
                  m.winner_team_id,
                  t.id as tournament_id,
                  t.slug as tournament_slug,
                  t.title as tournament_title,
                  ta.id as a_id, ta.name as a_name, ta.tag as a_tag, """ + PublicTeamVisibility.slug("ta") + """
                   as a_slug, ta.logo_url as a_logo_url,
                  tb.id as b_id, tb.name as b_name, tb.tag as b_tag, """ + PublicTeamVisibility.slug("tb") + """
                   as b_slug, tb.logo_url as b_logo_url
                from public.matches m
                join public.tournaments t on t.id = m.tournament_id
                left join public.teams ta on ta.id = m.team_a_id
                left join public.teams tb on tb.id = m.team_b_id
                where m.id = ?
                  and """ + " " + PublicTournamentVisibility.sqlCondition("t"),
                (resultSet, rowNumber) -> new SeriesHeader(
                        new Series(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getString("status"),
                                resultSet.getString("stage_name"),
                                resultSet.getString("round_name"),
                                (Integer) resultSet.getObject("round_number"),
                                (Integer) resultSet.getObject("series_number"),
                                resultSet.getInt("best_of"),
                                resultSet.getObject("scheduled_at", OffsetDateTime.class),
                                resultSet.getObject("started_at", OffsetDateTime.class),
                                resultSet.getObject("finished_at", OffsetDateTime.class),
                                team(resultSet, "a_"),
                                team(resultSet, "b_"),
                                resultSet.getInt("score_a"),
                                resultSet.getInt("score_b"),
                                resultSet.getObject("winner_team_id", UUID.class)),
                        new TournamentRef(
                                resultSet.getObject("tournament_id", UUID.class),
                                resultSet.getString("tournament_slug"),
                                resultSet.getString("tournament_title"))),
                matchId)
                .stream()
                .findFirst();
    }

    /**
     * The series' games that are not cancelled, by game number. A game is public ({@code counted}) exactly as on the
     * games list: a Dota match id, counted player rows and a series that is not cancelled. {@code importStatus} is the
     * status of the game's latest import.
     */
    public List<SeriesGameRow> findGames(UUID matchId) {
        return jdbcTemplate.query(
                """
                select
                  mg.id,
                  mg.game_number,
                  mg.dota_match_id,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  mg.duration_seconds,
                  mg.opendota_parse_version is not null as parsed,
                  mg.radiant_score,
                  mg.dire_score,
                """ + PublicGamesRepository.winnerSide("mg") + """
                   as winner_side,
                  mg.winner_team_id,
                  rt.id as r_id, rt.name as r_name, rt.tag as r_tag, """ + PublicTeamVisibility.slug("rt") + """
                   as r_slug, rt.logo_url as r_logo_url,
                  dt.id as d_id, dt.name as d_name, dt.tag as d_tag, """ + PublicTeamVisibility.slug("dt") + """
                   as d_slug, dt.logo_url as d_logo_url,
                  (mg.dota_match_id is not null and m.status <> 'cancelled' and coalesce(game_rows.counted, 0) > 0) as counted,
                  coalesce(game_rows.total, 0) as player_rows,
                  imp.status::text as import_status
                from public.match_games mg
                join public.matches m on m.id = mg.match_id
                left join public.teams rt on rt.id = mg.radiant_team_id
                left join public.teams dt on dt.id = mg.dire_team_id
                left join lateral (
                  select count(*) as total, count(*) filter (where outcome.won is not null) as counted
                  from public.match_players mp
                """ + AnalyticsRepository.ROW_OUTCOME_JOIN + """
                  where mp.match_game_id = mg.id
                ) game_rows on true
                left join lateral (
                  select mi.status
                  from public.match_imports mi
                  where mi.match_game_id = mg.id
                  order by mi.updated_at desc, mi.created_at desc
                  limit 1
                ) imp on true
                where mg.match_id = ?
                  and mg.status <> 'cancelled'
                order by mg.game_number, mg.id
                """,
                (resultSet, rowNumber) -> new SeriesGameRow(
                        resultSet.getObject("id", UUID.class),
                        (Integer) resultSet.getObject("game_number"),
                        resultSet.getString("dota_match_id"),
                        resultSet.getObject("played_at", OffsetDateTime.class),
                        (Integer) resultSet.getObject("duration_seconds"),
                        resultSet.getBoolean("parsed"),
                        (Integer) resultSet.getObject("radiant_score"),
                        (Integer) resultSet.getObject("dire_score"),
                        resultSet.getString("winner_side"),
                        resultSet.getObject("winner_team_id", UUID.class),
                        team(resultSet, "r_"),
                        team(resultSet, "d_"),
                        resultSet.getBoolean("counted"),
                        resultSet.getInt("player_rows"),
                        resultSet.getString("import_status")),
                matchId);
    }

    /**
     * The counted player rows of the series' public games ({@link PublicStatsRepository#PUBLIC_ROWS}), by game number
     * and slot. A row without a team takes its side's team. {@code playerKey} groups a player's rows: the profile,
     * else the account, else the row itself.
     */
    public List<SeriesPlayerRow> findPlayerRows(UUID matchId) {
        return jdbcTemplate.query(
                """
                with counted as (
                  select
                    mp.id as row_id,
                    mg.id as game_id,
                    mg.game_number,
                    mg.opendota_parse_version is not null as parsed,
                    outcome.won,
                    coalesce(mp.team_id, case
                      when mp.player_slot < 128 then mg.radiant_team_id
                      else mg.dire_team_id
                    end) as side_team_id
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                    and mg.dota_match_id is not null
                    and m.id = ?
                )
                select
                  c.game_id,
                  c.parsed,
                  c.won,
                  c.side_team_id,
                  mp.player_slot,
                  coalesce(mp.profile_id::text, 'account:' || mp.steam_account_id, 'row:' || mp.id::text) as player_key,
                  mp.kills,
                  mp.deaths,
                  mp.assists,
                  mp.gold_per_min,
                  mp.xp_per_min,
                  mp.last_hits,
                  mp.denies,
                  mp.net_worth,
                  mp.hero_damage,
                  mp.tower_damage,
                  mp.hero_healing,
                  mp.observers_placed,
                  mp.sentries_placed,
                  mp.stun_seconds,
                  mp.teamfight_participation,
                  mp.tower_kills,
                  mp.roshan_kills,
                """ + PublicGamesRepository.HERO_AND_PROFILE_COLUMNS + """
                from counted c
                join public.match_players mp on mp.id = c.row_id
                left join public.heroes h on h.id = mp.hero_id
                left join public.profiles pr on pr.id = mp.profile_id
                order by c.game_number, c.game_id, mp.player_slot
                """,
                (resultSet, rowNumber) -> new SeriesPlayerRow(
                        resultSet.getObject("game_id", UUID.class),
                        resultSet.getBoolean("parsed"),
                        (Boolean) resultSet.getObject("won"),
                        resultSet.getObject("side_team_id", UUID.class),
                        resultSet.getInt("player_slot") < RADIANT_SLOT_LIMIT,
                        resultSet.getString("player_key"),
                        PublicGamesRepository.mapPlayerRef(resultSet),
                        PublicGamesRepository.mapHero(resultSet),
                        (Integer) resultSet.getObject("kills"),
                        (Integer) resultSet.getObject("deaths"),
                        (Integer) resultSet.getObject("assists"),
                        (Integer) resultSet.getObject("gold_per_min"),
                        (Integer) resultSet.getObject("xp_per_min"),
                        (Integer) resultSet.getObject("last_hits"),
                        (Integer) resultSet.getObject("denies"),
                        (Integer) resultSet.getObject("net_worth"),
                        (Integer) resultSet.getObject("hero_damage"),
                        (Integer) resultSet.getObject("tower_damage"),
                        (Integer) resultSet.getObject("hero_healing"),
                        (Integer) resultSet.getObject("observers_placed"),
                        (Integer) resultSet.getObject("sentries_placed"),
                        resultSet.getBigDecimal("stun_seconds"),
                        resultSet.getBigDecimal("teamfight_participation"),
                        (Integer) resultSet.getObject("tower_kills"),
                        (Integer) resultSet.getObject("roshan_kills")),
                matchId);
    }

    private static TeamRef team(ResultSet resultSet, String prefix) throws SQLException {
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

    public record SeriesHeader(Series series, TournamentRef tournament) {
    }

    /** One game of the series; {@code counted} when it is public, {@code playerRows} counts all its rows. */
    public record SeriesGameRow(
            UUID id,
            Integer gameNumber,
            String dotaMatchId,
            OffsetDateTime startedAt,
            Integer durationSeconds,
            boolean parsed,
            Integer radiantScore,
            Integer direScore,
            String winnerSide,
            UUID winnerTeamId,
            TeamRef radiantTeam,
            TeamRef direTeam,
            boolean counted,
            int playerRows,
            String importStatus
    ) {
    }

    /** One counted player row; {@code playerKey} is internal and never returned. */
    public record SeriesPlayerRow(
            UUID gameId,
            boolean parsed,
            Boolean won,
            UUID teamId,
            boolean radiant,
            String playerKey,
            PlayerRef player,
            HeroRef hero,
            Integer kills,
            Integer deaths,
            Integer assists,
            Integer gpm,
            Integer xpm,
            Integer lastHits,
            Integer denies,
            Integer netWorth,
            Integer heroDamage,
            Integer towerDamage,
            Integer healing,
            Integer observersPlaced,
            Integer sentriesPlaced,
            BigDecimal stunSeconds,
            BigDecimal teamfightParticipation,
            Integer towerKills,
            Integer roshanKills
    ) {
    }
}
