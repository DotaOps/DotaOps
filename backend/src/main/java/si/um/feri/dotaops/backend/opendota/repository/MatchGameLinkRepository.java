package si.um.feri.dotaops.backend.opendota.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.opendota.domain.LinkedMatchGame;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides.SideSource;

/** Games of a tournament series and the OpenDota imports linked to them (#157). */
@Repository
public class MatchGameLinkRepository {

    private final JdbcTemplate jdbcTemplate;

    public MatchGameLinkRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<LinkedMatchGame> findByMatchId(UUID matchId) {
        return jdbcTemplate.query(
                selectSql() + """
                where mg.match_id = ?
                order by mg.game_number asc
                """,
                this::mapGame,
                matchId);
    }

    public Optional<LinkedMatchGame> findByMatchIdAndGameNumber(UUID matchId, int gameNumber) {
        return jdbcTemplate.query(
                        selectSql() + """
                        where mg.match_id = ?
                          and mg.game_number = ?
                        """,
                        this::mapGame,
                        matchId,
                        gameNumber)
                .stream()
                .findFirst();
    }

    /** The game row carrying this Dota match id, wherever it is linked (or standalone). */
    public Optional<GameOwner> findGameByDotaMatchId(String dotaMatchId) {
        return jdbcTemplate.query(
                        """
                        select id, match_id, game_number
                        from public.match_games
                        where dota_match_id = ?
                        """,
                        (resultSet, rowNumber) -> new GameOwner(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getObject("match_id", UUID.class),
                                resultSet.getInt("game_number")),
                        dotaMatchId)
                .stream()
                .findFirst();
    }

    public int nextGameNumber(UUID matchId, int bestOf) {
        Integer next = jdbcTemplate.queryForObject(
                """
                select min(slot.game_number)
                from generate_series(1, ?) as slot(game_number)
                where not exists (
                  select 1 from public.match_games mg
                  where mg.match_id = ? and mg.game_number = slot.game_number and mg.dota_match_id is not null
                )
                """,
                Integer.class,
                bestOf,
                matchId);
        return next == null ? bestOf + 1 : next;
    }

    public UUID insertGame(UUID matchId, int gameNumber, String dotaMatchId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games (match_id, game_number, status, import_status, dota_match_id)
                values (?, ?, 'scheduled', 'queued', ?)
                returning id
                """,
                UUID.class,
                matchId,
                gameNumber,
                dotaMatchId);
    }

    /** Puts the Dota match id on an existing game of the series that has none yet. */
    public void setDotaMatchId(UUID gameId, String dotaMatchId) {
        jdbcTemplate.update(
                "update public.match_games set dota_match_id = ?, updated_at = now() where id = ? and dota_match_id is null",
                dotaMatchId,
                gameId);
    }

    /**
     * Moves a standalone game (imported before anyone linked it) into the series. Its import follows through the
     * {@code match_imports_sync_match_game} trigger once the import's {@code match_id} is refreshed.
     */
    public void attachStandaloneGame(UUID gameId, UUID matchId, int gameNumber) {
        jdbcTemplate.update(
                """
                update public.match_games
                set match_id = ?, game_number = ?, updated_at = now()
                where id = ?
                  and match_id is null
                """,
                matchId,
                gameNumber,
                gameId);
        jdbcTemplate.update(
                "update public.match_imports set match_id = ?, updated_at = now() where match_game_id = ?",
                matchId,
                gameId);
    }

    /** Records the organizer's pick; the next import attempt checks it against the payload. */
    public void setExplicitSides(UUID gameId, UUID radiantTeamId, UUID direTeamId) {
        jdbcTemplate.update(
                """
                update public.match_games
                set radiant_team_id = ?,
                    dire_team_id = ?,
                    side_source = 'organizer',
                    updated_at = now()
                where id = ?
                """,
                radiantTeamId,
                direTeamId,
                gameId);
    }

    /** Removes a game from the series together with its import and player rows (foreign keys cascade). */
    public void deleteGame(UUID gameId) {
        jdbcTemplate.update("delete from public.match_games where id = ?", gameId);
    }

    private String selectSql() {
        return """
                select
                  mg.id as game_id,
                  mg.match_id,
                  mg.game_number,
                  mg.dota_match_id,
                  mg.status::text as game_status,
                  mg.radiant_team_id,
                  mg.dire_team_id,
                  mg.winner_team_id,
                  mg.side_source,
                  mg.duration_seconds,
                  mg.started_at,
                  mi.id as import_id,
                  mi.status::text as import_status,
                  mi.error_code,
                  mi.error_message,
                  mi.attempt_count,
                  mi.next_attempt_at,
                  mi.updated_at as import_updated_at
                from public.match_games mg
                left join public.match_imports mi on mi.match_game_id = mg.id
                """;
    }

    private LinkedMatchGame mapGame(ResultSet resultSet, int rowNumber) throws SQLException {
        String sideSource = resultSet.getString("side_source");
        String importStatus = resultSet.getString("import_status");
        String errorCode = resultSet.getString("error_code");
        UUID importId = resultSet.getObject("import_id", UUID.class);

        return new LinkedMatchGame(
                resultSet.getObject("game_id", UUID.class),
                resultSet.getObject("match_id", UUID.class),
                resultSet.getInt("game_number"),
                resultSet.getString("dota_match_id"),
                resultSet.getString("game_status"),
                resultSet.getObject("radiant_team_id", UUID.class),
                resultSet.getObject("dire_team_id", UUID.class),
                resultSet.getObject("winner_team_id", UUID.class),
                sideSource == null ? null : SideSource.fromDatabaseValue(sideSource),
                (Integer) resultSet.getObject("duration_seconds"),
                resultSet.getObject("started_at", OffsetDateTime.class),
                importId == null
                        ? null
                        : new LinkedMatchGame.ImportState(
                                importId,
                                MatchImportStatus.fromDatabaseValue(importStatus),
                                errorCode == null ? null : OpenDotaErrorCode.valueOf(errorCode),
                                resultSet.getString("error_message"),
                                resultSet.getInt("attempt_count"),
                                resultSet.getObject("next_attempt_at", OffsetDateTime.class),
                                resultSet.getObject("import_updated_at", OffsetDateTime.class)));
    }

    public record GameOwner(UUID gameId, UUID matchId, int gameNumber) {
    }
}
