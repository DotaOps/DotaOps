package si.um.feri.dotaops.backend.opendota.repository;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.opendota.domain.PlayerMatchHistory;

@Repository
public class PlayerMatchHistoryRepository {

    private static final int BATCH_SIZE = 500;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper mapper = new ObjectMapper();

    public PlayerMatchHistoryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** One bound parameter per batch of normalized games. No raw payload is retained. */
    @Transactional
    public void save(UUID profileId, long accountId, List<PlayerMatchHistory.Game> games) {
        for (int start = 0; start < games.size(); start += BATCH_SIZE) {
            var batch = games.subList(start, Math.min(start + BATCH_SIZE, games.size()));
            jdbcTemplate.update(UPSERT, profileId, accountId, encode(batch));
        }
    }

    private String encode(List<PlayerMatchHistory.Game> batch) {
        try {
            return mapper.writeValueAsString(batch);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not encode player history.", e);
        }
    }

    private static final String UPSERT = """
            insert into public.personal_match_history as old (
                profile_id, account_id, dota_match_id, played_at, dota_hero_id, radiant, won,
                kills, deaths, assists, gold_per_min, xp_per_min, last_hits, denies, net_worth,
                hero_damage, tower_damage, hero_healing, level, duration_seconds
            )
            select ?, ?, "matchId"::text, to_timestamp("startTime"), nullif("heroId", 0), radiant, won,
                   kills, deaths, assists, "goldPerMin", "xpPerMin", "lastHits", denies, "netWorth",
                   "heroDamage", "towerDamage", "heroHealing", level, nullif(duration, 0)
            from jsonb_to_recordset(cast(? as jsonb)) as game(
                "matchId" bigint, "startTime" bigint, "heroId" integer, radiant boolean, won boolean,
                kills integer, deaths integer, assists integer, "goldPerMin" integer, "xpPerMin" integer,
                "lastHits" integer, denies integer, "netWorth" integer, "heroDamage" integer,
                "towerDamage" integer, "heroHealing" integer, level integer, duration integer
            )
            on conflict (profile_id, account_id, dota_match_id) do update set
                played_at = coalesce(excluded.played_at, old.played_at),
                dota_hero_id = coalesce(excluded.dota_hero_id, old.dota_hero_id),
                radiant = excluded.radiant, won = excluded.won,
                kills = excluded.kills, deaths = excluded.deaths, assists = excluded.assists,
                gold_per_min = coalesce(excluded.gold_per_min, old.gold_per_min),
                xp_per_min = coalesce(excluded.xp_per_min, old.xp_per_min),
                last_hits = coalesce(excluded.last_hits, old.last_hits),
                denies = coalesce(excluded.denies, old.denies),
                net_worth = coalesce(excluded.net_worth, old.net_worth),
                hero_damage = coalesce(excluded.hero_damage, old.hero_damage),
                tower_damage = coalesce(excluded.tower_damage, old.tower_damage),
                hero_healing = coalesce(excluded.hero_healing, old.hero_healing),
                level = coalesce(excluded.level, old.level),
                duration_seconds = coalesce(excluded.duration_seconds, old.duration_seconds)
            where (old.played_at, old.dota_hero_id, old.radiant, old.won, old.kills, old.deaths, old.assists,
                   old.gold_per_min, old.xp_per_min, old.last_hits, old.denies, old.net_worth, old.hero_damage,
                   old.tower_damage, old.hero_healing, old.level, old.duration_seconds)
               is distinct from
                  (excluded.played_at, excluded.dota_hero_id, excluded.radiant, excluded.won, excluded.kills,
                   excluded.deaths, excluded.assists, excluded.gold_per_min, excluded.xp_per_min,
                   excluded.last_hits, excluded.denies, excluded.net_worth, excluded.hero_damage,
                   excluded.tower_damage, excluded.hero_healing, excluded.level, excluded.duration_seconds)
            """;
}
