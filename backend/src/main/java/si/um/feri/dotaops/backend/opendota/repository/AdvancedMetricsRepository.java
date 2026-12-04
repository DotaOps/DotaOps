package si.um.feri.dotaops.backend.opendota.repository;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.DraftEntry;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Objective;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerMetrics;

/**
 * Writes a game's advanced metrics (V39, #170). Runs inside the import's transaction after the player rows exist.
 * Every value is replaced, never merged, so reimporting a game gives the same rows and an unparsed reimport clears
 * values that a parsed payload once supplied.
 */
@Repository
public class AdvancedMetricsRepository {

    private final JdbcTemplate jdbcTemplate;

    public AdvancedMetricsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void write(UUID matchGameId, AdvancedMatchData advanced) {
        if (matchGameId == null) {
            return;
        }

        jdbcTemplate.update(
                """
                update public.match_games
                set opendota_parse_version = ?,
                    analytics_normalizer_version = ?,
                    first_blood_seconds = ?,
                    updated_at = now()
                where id = ?
                """,
                advanced.parseVersion(),
                AdvancedMatchData.NORMALIZER_VERSION,
                advanced.firstBloodSeconds(),
                matchGameId);

        writePlayers(matchGameId, advanced);
        writeDraft(matchGameId, advanced);
        writeObjectives(matchGameId, advanced);
    }

    private void writePlayers(UUID matchGameId, AdvancedMatchData advanced) {
        for (Integer playerSlot : jdbcTemplate.queryForList(
                "select player_slot from public.match_players where match_game_id = ?",
                Integer.class,
                matchGameId)) {
            PlayerMetrics metrics = advanced.player(playerSlot);
            jdbcTemplate.update(
                    """
                    update public.match_players
                    set position = ?,
                        position_confidence = ?,
                        lane = ?,
                        lane_role = ?,
                        is_roaming = ?,
                        last_hits_10 = ?,
                        denies_10 = ?,
                        gold_10 = ?,
                        xp_10 = ?,
                        lane_efficiency_pct = ?,
                        observers_placed = ?,
                        sentries_placed = ?,
                        observers_killed = ?,
                        sentries_killed = ?,
                        camps_stacked = ?,
                        stun_seconds = ?,
                        teamfight_participation = ?,
                        tower_kills = ?,
                        roshan_kills = ?,
                        firstblood_claimed = ?,
                        benchmarks = coalesce(cast(? as jsonb), '{}'::jsonb),
                        updated_at = now()
                    where match_game_id = ?
                      and player_slot = ?
                    """,
                    metrics.position(),
                    metrics.positionConfidence(),
                    metrics.lane(),
                    metrics.laneRole(),
                    metrics.roaming(),
                    metrics.lastHits10(),
                    metrics.denies10(),
                    metrics.gold10(),
                    metrics.xp10(),
                    metrics.laneEfficiencyPct(),
                    metrics.observersPlaced(),
                    metrics.sentriesPlaced(),
                    metrics.observersKilled(),
                    metrics.sentriesKilled(),
                    metrics.campsStacked(),
                    metrics.stunSeconds(),
                    metrics.teamfightParticipation(),
                    metrics.towerKills(),
                    metrics.roshanKills(),
                    metrics.firstbloodClaimed(),
                    metrics.benchmarksJson(),
                    matchGameId,
                    playerSlot);
        }
    }

    private void writeDraft(UUID matchGameId, AdvancedMatchData advanced) {
        jdbcTemplate.update("delete from public.match_game_draft where match_game_id = ?", matchGameId);
        for (DraftEntry entry : advanced.draft()) {
            jdbcTemplate.update(
                    """
                    insert into public.match_game_draft (
                      match_game_id, draft_order, is_pick, team_side, dota_hero_id, hero_id
                    )
                    select ?, ?, ?, ?, ?, (select h.id from public.heroes h where h.dota_hero_id = ?)
                    """,
                    matchGameId,
                    entry.order(),
                    entry.pick(),
                    entry.teamSide(),
                    entry.dotaHeroId(),
                    entry.dotaHeroId());
        }
    }

    private void writeObjectives(UUID matchGameId, AdvancedMatchData advanced) {
        jdbcTemplate.update("delete from public.match_game_objectives where match_game_id = ?", matchGameId);
        for (Objective objective : advanced.objectives()) {
            jdbcTemplate.update(
                    """
                    insert into public.match_game_objectives (
                      match_game_id, seq, time_seconds, objective, team_side, player_slot, detail
                    )
                    values (?, ?, ?, ?, ?, ?, ?)
                    """,
                    matchGameId,
                    objective.seq(),
                    objective.timeSeconds(),
                    objective.objective(),
                    objective.teamSide(),
                    objective.playerSlot(),
                    objective.detail());
        }
    }
}
