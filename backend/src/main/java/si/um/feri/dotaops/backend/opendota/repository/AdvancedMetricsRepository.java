package si.um.feri.dotaops.backend.opendota.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.DraftEntry;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.GameTimeline;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Kill;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Objective;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerMetrics;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerTimeline;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Teamfight;

/**
 * Writes a game's advanced metrics (V39, #170) and its game-page data (V42). Runs inside the import's transaction
 * after the player rows exist. Every value is replaced, never merged, so reimporting a game gives the same rows and
 * an unparsed reimport clears values that a parsed payload once supplied.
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
                    patch_id = ?,
                    radiant_gold_adv = cast(? as integer[]),
                    radiant_xp_adv = cast(? as integer[]),
                    updated_at = now()
                where id = ?
                """,
                advanced.parseVersion(),
                AdvancedMatchData.NORMALIZER_VERSION,
                advanced.firstBloodSeconds(),
                advanced.patchId(),
                integers(advanced.timeline().radiantGoldAdv()),
                integers(advanced.timeline().radiantXpAdv()),
                matchGameId);

        writePlayers(matchGameId, advanced);
        writeDraft(matchGameId, advanced);
        writeObjectives(matchGameId, advanced);
        writeTimelines(matchGameId, advanced.timeline());
        writeKills(matchGameId, advanced.timeline());
        writeTeamfights(matchGameId, advanced.timeline());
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

    /** One row per player row of the game that has timeline data; players without a row in the game are skipped. */
    private void writeTimelines(UUID matchGameId, GameTimeline timeline) {
        jdbcTemplate.update("delete from public.match_player_timelines where match_game_id = ?", matchGameId);
        List<Object[]> rows = new ArrayList<>();
        timeline.playersBySlot().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    PlayerTimeline player = entry.getValue();
                    rows.add(new Object[] {
                            integers(player.goldT()),
                            integers(player.xpT()),
                            integers(player.lhT()),
                            integers(player.dnT()),
                            integers(player.purchaseTimes()),
                            player.purchaseItemKeys() == null ? null : player.purchaseItemKeys().toArray(String[]::new),
                            integers(player.abilityUpgradeIds()),
                            matchGameId,
                            entry.getKey()});
                });
        jdbcTemplate.batchUpdate(
                """
                insert into public.match_player_timelines (
                  match_player_id, match_game_id, player_slot,
                  gold_t, xp_t, lh_t, dn_t, purchase_times, purchase_item_keys, ability_upgrade_ids
                )
                select mp.id, mp.match_game_id, mp.player_slot,
                       cast(? as integer[]), cast(? as integer[]), cast(? as integer[]), cast(? as integer[]),
                       cast(? as integer[]), cast(? as text[]), cast(? as integer[])
                from public.match_players mp
                where mp.match_game_id = ?
                  and mp.player_slot = ?
                """,
                rows);
    }

    /** The victim slot is the player of this game on the killed hero; null when no player matches its name. */
    private void writeKills(UUID matchGameId, GameTimeline timeline) {
        jdbcTemplate.update("delete from public.match_game_kills where match_game_id = ?", matchGameId);
        List<Object[]> rows = new ArrayList<>();
        for (Kill kill : timeline.kills()) {
            rows.add(new Object[] {
                    matchGameId, kill.seq(), kill.timeSeconds(), kill.killerSlot(), matchGameId, kill.victimHeroName()});
        }
        jdbcTemplate.batchUpdate(
                """
                insert into public.match_game_kills (match_game_id, seq, time_seconds, killer_slot, victim_slot)
                values (?, ?, ?, ?, (
                  select min(mp.player_slot)
                  from public.match_players mp
                  join public.heroes h on h.dota_hero_id = mp.dota_hero_id
                  where mp.match_game_id = ?
                    and h.name = ?))
                """,
                rows);
    }

    private void writeTeamfights(UUID matchGameId, GameTimeline timeline) {
        jdbcTemplate.update("delete from public.match_game_teamfights where match_game_id = ?", matchGameId);
        List<Object[]> rows = new ArrayList<>();
        for (Teamfight fight : timeline.teamfights()) {
            rows.add(new Object[] {
                    matchGameId,
                    fight.seq(),
                    fight.startSeconds(),
                    fight.endSeconds(),
                    fight.lastDeathSeconds(),
                    fight.deaths(),
                    fight.radiantGoldDelta(),
                    fight.direGoldDelta(),
                    fight.radiantXpDelta(),
                    fight.direXpDelta()});
        }
        jdbcTemplate.batchUpdate(
                """
                insert into public.match_game_teamfights (
                  match_game_id, seq, start_seconds, end_seconds, last_death_seconds, deaths,
                  radiant_gold_delta, dire_gold_delta, radiant_xp_delta, dire_xp_delta
                )
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                rows);
    }

    private static Integer[] integers(List<Integer> values) {
        return values == null ? null : values.toArray(Integer[]::new);
    }
}
