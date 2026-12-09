package si.um.feri.dotaops.backend.analytics.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.PublicTeamVisibility;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

/**
 * Reads one public tournament for Tournament Analytics V1 ({@code docs/reference/public-analytics-api.md} section 22): the
 * tournament, its series, their games with the import state, the counted player rows and the bans of the imported
 * games. Five statements whatever the tournament's size; the filters and totals are applied by
 * {@code PublicTournamentAnalyticsService}, so no statement runs per series, game or team.
 */
@Repository
public class PublicTournamentAnalyticsRepository {

    private static final int RADIANT_SLOT_LIMIT = 128;

    private static final String HERO_COLUMNS = """
              h.id as hero_id,
              h.dota_hero_id as hero_dota_id,
              coalesce(h.localized_name, h.name) as hero_name,
              h.slug as hero_slug,
              h.icon_url as hero_icon_url,
              h.image_url as hero_image_url
            """;

    private final JdbcTemplate jdbcTemplate;

    public PublicTournamentAnalyticsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** The tournament, or empty when it does not exist or is not public (the visibility of the tournament list). */
    public Optional<Tournament> findTournament(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                select t.id, t.slug, t.title, t.status::text as status
                from public.tournaments t
                where t.id = ?
                  and""" + " " + PublicTournamentVisibility.sqlCondition("t"),
                (resultSet, rowNumber) -> new Tournament(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("slug"),
                        resultSet.getString("title"),
                        resultSet.getString("status")),
                tournamentId)
                .stream()
                .findFirst();
    }

    /** Every series of the tournament with its stage, group, teams and result, in bracket order. */
    public List<SeriesRow> findSeries(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                select
                  m.id,
                  m.status::text as status,
                  m.stage_name,
                  m.group_id,
                  tg.name as group_name,
                  tg.sort_order as group_order,
                  m.round_number,
                  coalesce(m.started_at, m.scheduled_at) as series_at,
                  m.winner_team_id,
                  ta.id as a_id, ta.name as a_name, ta.tag as a_tag, """ + PublicTeamVisibility.slug("ta") + """
                   as a_slug, ta.logo_url as a_logo_url,
                  tb.id as b_id, tb.name as b_name, tb.tag as b_tag, """ + PublicTeamVisibility.slug("tb") + """
                   as b_slug, tb.logo_url as b_logo_url
                from public.matches m
                left join public.tournament_groups tg on tg.id = m.group_id
                left join public.teams ta on ta.id = m.team_a_id
                left join public.teams tb on tb.id = m.team_b_id
                where m.tournament_id = ?
                order by m.stage_name nulls first, tg.sort_order nulls first, tg.name, m.round_number, m.bracket_position,
                  m.id
                """,
                (resultSet, rowNumber) -> new SeriesRow(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("status"),
                        resultSet.getString("stage_name"),
                        resultSet.getObject("group_id", UUID.class),
                        resultSet.getString("group_name"),
                        resultSet.getObject("series_at", OffsetDateTime.class),
                        resultSet.getObject("winner_team_id", UUID.class),
                        team(resultSet, "a_"),
                        team(resultSet, "b_")),
                tournamentId);
    }

    /**
     * The games of the tournament's series that are not cancelled, in a series that is not cancelled. A game is
     * imported ({@code counted}) exactly as on the games list: a Dota match id and counted player rows.
     * {@code importStatus} is the status of the game's latest import; {@code hasDraft} says it has draft rows.
     */
    public List<GameRow> findGames(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                select
                  mg.id,
                  mg.match_id,
                  mg.dota_match_id,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  mg.duration_seconds,
                  mg.opendota_parse_version is not null as parsed,
                """ + PublicGamesRepository.winnerSide("mg") + """
                   as winner_side,
                  mg.winner_team_id,
                  rt.id as r_id, rt.name as r_name, rt.tag as r_tag, """ + PublicTeamVisibility.slug("rt") + """
                   as r_slug, rt.logo_url as r_logo_url,
                  dt.id as d_id, dt.name as d_name, dt.tag as d_tag, """ + PublicTeamVisibility.slug("dt") + """
                   as d_slug, dt.logo_url as d_logo_url,
                  (mg.dota_match_id is not null and coalesce(game_rows.counted, 0) > 0) as counted,
                  exists (select 1 from public.match_game_draft d where d.match_game_id = mg.id) as has_draft,
                  imp.status::text as import_status
                from public.match_games mg
                join public.matches m on m.id = mg.match_id
                left join public.teams rt on rt.id = mg.radiant_team_id
                left join public.teams dt on dt.id = mg.dire_team_id
                left join lateral (
                  select count(*) filter (where outcome.won is not null) as counted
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
                where m.tournament_id = ?
                  and m.status <> 'cancelled'
                  and mg.status <> 'cancelled'
                order by mg.match_id, mg.game_number, mg.id
                """,
                (resultSet, rowNumber) -> new GameRow(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("match_id", UUID.class),
                        resultSet.getString("dota_match_id"),
                        resultSet.getObject("played_at", OffsetDateTime.class),
                        (Integer) resultSet.getObject("duration_seconds"),
                        resultSet.getBoolean("parsed"),
                        resultSet.getString("winner_side"),
                        resultSet.getObject("winner_team_id", UUID.class),
                        team(resultSet, "r_"),
                        team(resultSet, "d_"),
                        resultSet.getBoolean("counted"),
                        resultSet.getBoolean("has_draft"),
                        resultSet.getString("import_status")),
                tournamentId);
    }

    /** The counted player rows ({@link PublicStatsRepository#PUBLIC_ROWS}) of the tournament's imported games. */
    public List<PlayerRow> findPlayerRows(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                with counted as (
                  select
                    mp.id as row_id,
                    mg.id as game_id,
                    outcome.won
                """ + PublicStatsRepository.PUBLIC_ROWS + """
                    and mg.dota_match_id is not null
                    and m.tournament_id = ?
                )
                select
                  c.game_id,
                  mp.player_slot,
                  c.won,
                  mp.kills,
                """ + HERO_COLUMNS + """
                from counted c
                join public.match_players mp on mp.id = c.row_id
                left join public.heroes h on h.id = mp.hero_id
                order by c.game_id, mp.player_slot
                """,
                (resultSet, rowNumber) -> new PlayerRow(
                        resultSet.getObject("game_id", UUID.class),
                        resultSet.getInt("player_slot") < RADIANT_SLOT_LIMIT,
                        (Boolean) resultSet.getObject("won"),
                        (Integer) resultSet.getObject("kills"),
                        mapHero(resultSet)),
                tournamentId);
    }

    /** The bans of the tournament's games, by game and draft order; the hero by its id, else by its Dota id. */
    public List<BanRow> findBans(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                select
                  d.match_game_id as game_id,
                """ + HERO_COLUMNS + """
                from public.match_game_draft d
                join public.match_games mg on mg.id = d.match_game_id
                join public.matches m on m.id = mg.match_id
                left join public.heroes h on h.id = coalesce(d.hero_id,
                  (select hd.id from public.heroes hd where hd.dota_hero_id = d.dota_hero_id order by hd.id limit 1))
                where m.tournament_id = ?
                  and d.is_pick = false
                order by d.match_game_id, d.draft_order
                """,
                (resultSet, rowNumber) -> new BanRow(
                        resultSet.getObject("game_id", UUID.class),
                        mapHero(resultSet)),
                tournamentId);
    }

    private static HeroRef mapHero(ResultSet resultSet) throws SQLException {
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

    /** One series; {@code at} is its start, else its scheduled time. */
    public record SeriesRow(
            UUID id,
            String status,
            String stageName,
            UUID groupId,
            String groupName,
            OffsetDateTime at,
            UUID winnerTeamId,
            TeamRef teamA,
            TeamRef teamB
    ) {
    }

    public record GameRow(
            UUID id,
            UUID matchId,
            String dotaMatchId,
            OffsetDateTime playedAt,
            Integer durationSeconds,
            boolean parsed,
            String winnerSide,
            UUID winnerTeamId,
            TeamRef radiantTeam,
            TeamRef direTeam,
            boolean counted,
            boolean hasDraft,
            String importStatus
    ) {
    }

    public record PlayerRow(UUID gameId, boolean radiant, Boolean won, Integer kills, HeroRef hero) {
    }

    public record BanRow(UUID gameId, HeroRef hero) {
    }
}
