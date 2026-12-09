package si.um.feri.dotaops.backend.analytics.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.domain.PersonalGameFact;

/**
 * The one population query behind the personal snapshot, recent form (#163, #164) and Hero Analytics V2. Unlike
 * {@link AnalyticsRepository} it reads standalone games ({@code match_games.match_id} null) too, because the actor
 * reads only their own rows here (docs/reference/analytics-source-and-scope.md, section 4).
 */
@Repository
public class PersonalAnalyticsRepository {

    static final String OWN_GAME_OUTCOME = """
            case
              when mg.id is null then mp.is_winner
              when mg.winner_team_id is null and mg.match_id is not null then null
              when mg.winner_team_id is null or mp.team_id is null then mp.is_winner
              else mg.winner_team_id = mp.team_id
            end
            """;

    private final JdbcTemplate jdbcTemplate;

    public PersonalAnalyticsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * The player's own non-cancelled games, one row per game, unknown outcomes and missing played-at times included:
     * the population of the snapshot, the form and Hero Analytics V2. Followed by the team, tournament and hero
     * clauses and the order.
     */
    private static final String OWN_GAMES_FROM = """
            from public.match_players mp
            left join public.match_games mg on mg.id = mp.match_game_id
            left join public.matches m
              on m.id = case when mg.id is null then mp.match_id else mg.match_id end
            left join public.tournaments t on t.id = m.tournament_id
            left join public.teams team on team.id = mp.team_id
            left join public.heroes h on h.id = mp.hero_id
            cross join lateral (select %s as won) outcome
            where mp.profile_id = ?
              and coalesce(mg.id, m.id) is not null
              and (mg.id is null or mg.status <> 'cancelled')
              and (m.id is null or m.status <> 'cancelled')
            """.formatted(OWN_GAME_OUTCOME);

    private static final String ONE_ROW_PER_GAME = """

            order by coalesce(mg.id, m.id), mp.id
            """;

    /**
     * Every non-cancelled game in which the profile has a player row and that matches the team, tournament and hero
     * filters, one row per game, unknown outcomes and missing played-at times included. The time range is not applied
     * here: the service applies it, so it can still count the games it could not place in time.
     */
    public List<PersonalGameFact> findGameFacts(UUID profileId, AnalyticsFilters filters) {
        List<Object> parameters = new ArrayList<>();
        parameters.add(profileId);
        String scope = scopeClauses(filters, true, parameters);
        return jdbcTemplate.query(
                """
                select distinct on (coalesce(mg.id, m.id))
                  coalesce(mg.id, m.id) as game_key,
                  mg.id as match_game_id,
                  coalesce(mg.dota_match_id, m.dota_match_id) as dota_match_id,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  m.id is null as standalone,
                  t.title as tournament_name,
                  team.name as team_name,
                  mp.hero_id,
                  coalesce(h.dota_hero_id, mp.dota_hero_id) as dota_hero_id,
                  h.localized_name as hero_name,
                  coalesce(h.icon_url, h.image_url) as hero_icon_url,
                  coalesce(mp.team_side, case mp.is_radiant when true then 'RADIANT' when false then 'DIRE' end)
                    as side,
                  outcome.won,
                  mp.kills,
                  mp.deaths,
                  mp.assists,
                  mp.gold_per_min,
                  mp.xp_per_min,
                  mp.hero_damage,
                  coalesce(mg.duration_seconds, mp.duration_seconds) as duration_seconds,
                  mg.opendota_parse_version is not null as parsed
                """ + OWN_GAMES_FROM + scope + ONE_ROW_PER_GAME,
                this::mapFact,
                parameters.toArray());
    }

    /**
     * The same population as {@link #findGameFacts} for Hero Analytics V2, with the per-game values the hero view
     * compares. The hero filter is not applied here: the player's baseline is every hero in the scope, so the service
     * narrows to the hero itself.
     */
    public List<HeroGameFact> findHeroGameFacts(UUID profileId, AnalyticsFilters filters) {
        List<Object> parameters = new ArrayList<>();
        parameters.add(profileId);
        String scope = scopeClauses(filters, false, parameters);
        return jdbcTemplate.query(
                """
                select distinct on (coalesce(mg.id, m.id))
                  coalesce(mg.id, m.id) as game_key,
                  mg.id as match_game_id,
                  coalesce(mg.dota_match_id, m.dota_match_id) as dota_match_id,
                  coalesce(mg.started_at, m.started_at) as played_at,
                  m.id is null as standalone,
                  t.title as tournament_name,
                  mp.hero_id,
                  coalesce(h.dota_hero_id, mp.dota_hero_id) as dota_hero_id,
                  h.localized_name as hero_name,
                  h.slug as hero_slug,
                  coalesce(h.icon_url, h.image_url) as hero_icon_url,
                  coalesce(h.is_active, false) as hero_active,
                  outcome.won,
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
                  mp.level,
                  coalesce(mg.duration_seconds, mp.duration_seconds) as duration_seconds,
                  mg.opendota_parse_version is not null as parsed
                """ + OWN_GAMES_FROM + scope + ONE_ROW_PER_GAME,
                this::mapHeroFact,
                parameters.toArray());
    }

    /** One catalog hero by its internal id, active or not; empty when the id is not in the catalog. */
    public Optional<CatalogHero> findCatalogHero(UUID heroId) {
        return jdbcTemplate.query(
                        """
                        select id, dota_hero_id, localized_name, slug, coalesce(icon_url, image_url) as icon_url,
                          is_active
                        from public.heroes
                        where id = ?
                        """,
                        (resultSet, rowNumber) -> new CatalogHero(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getObject("dota_hero_id", Integer.class),
                                resultSet.getString("localized_name"),
                                resultSet.getString("slug"),
                                resultSet.getString("icon_url"),
                                resultSet.getBoolean("is_active")),
                        heroId)
                .stream()
                .findFirst();
    }

    private static String scopeClauses(AnalyticsFilters filters, boolean withHero, List<Object> parameters) {
        List<String> clauses = new ArrayList<>();
        if (filters.teamId() != null) {
            clauses.add("m.id is not null and mp.team_id = ?");
            parameters.add(filters.teamId());
        }
        if (filters.tournamentId() != null) {
            clauses.add("m.tournament_id = ?");
            parameters.add(filters.tournamentId());
        }
        if (withHero && filters.heroId() != null) {
            clauses.add("mp.hero_id = ?");
            parameters.add(filters.heroId());
        }

        return clauses.isEmpty() ? "" : "  and " + String.join(" and ", clauses);
    }

    /** The actor's own imports (the set {@code GET /api/me/match-imports} lists) by whether they are pending or failed. */
    public ImportCounts countOwnImports(UUID profileId) {
        return jdbcTemplate.queryForObject(
                """
                select
                  count(*) filter (where mi.status in ('queued', 'processing'))::integer as pending,
                  count(*) filter (where mi.status = 'error')::integer as failed
                from public.match_imports mi
                where mi.requested_by = ?
                   or exists (
                     select 1
                     from public.match_players mp
                     where mp.match_import_id = mi.id
                       and mp.profile_id = ?
                   )
                """,
                (resultSet, rowNumber) -> new ImportCounts(resultSet.getInt("pending"), resultSet.getInt("failed")),
                profileId,
                profileId);
    }

    private PersonalGameFact mapFact(ResultSet resultSet, int rowNumber) throws SQLException {
        return new PersonalGameFact(
                resultSet.getObject("game_key", UUID.class),
                resultSet.getObject("match_game_id", UUID.class),
                resultSet.getString("dota_match_id"),
                resultSet.getObject("played_at", OffsetDateTime.class),
                resultSet.getBoolean("standalone"),
                resultSet.getString("tournament_name"),
                resultSet.getString("team_name"),
                resultSet.getObject("hero_id", UUID.class),
                resultSet.getObject("dota_hero_id", Integer.class),
                resultSet.getString("hero_name"),
                resultSet.getString("hero_icon_url"),
                resultSet.getString("side"),
                resultSet.getObject("won", Boolean.class),
                resultSet.getInt("kills"),
                resultSet.getInt("deaths"),
                resultSet.getInt("assists"),
                resultSet.getObject("gold_per_min", Integer.class),
                resultSet.getObject("xp_per_min", Integer.class),
                resultSet.getObject("hero_damage", Integer.class),
                resultSet.getObject("duration_seconds", Integer.class),
                resultSet.getBoolean("parsed"));
    }

    private HeroGameFact mapHeroFact(ResultSet resultSet, int rowNumber) throws SQLException {
        return new HeroGameFact(
                resultSet.getObject("game_key", UUID.class),
                resultSet.getObject("match_game_id", UUID.class),
                resultSet.getString("dota_match_id"),
                resultSet.getObject("played_at", OffsetDateTime.class),
                resultSet.getBoolean("standalone"),
                resultSet.getString("tournament_name"),
                resultSet.getObject("hero_id", UUID.class),
                resultSet.getObject("dota_hero_id", Integer.class),
                resultSet.getString("hero_name"),
                resultSet.getString("hero_slug"),
                resultSet.getString("hero_icon_url"),
                resultSet.getBoolean("hero_active"),
                resultSet.getObject("won", Boolean.class),
                resultSet.getInt("kills"),
                resultSet.getInt("deaths"),
                resultSet.getInt("assists"),
                resultSet.getInt("last_hits"),
                resultSet.getInt("denies"),
                resultSet.getObject("gold_per_min", Integer.class),
                resultSet.getObject("xp_per_min", Integer.class),
                resultSet.getObject("net_worth", Integer.class),
                resultSet.getObject("hero_damage", Integer.class),
                resultSet.getObject("tower_damage", Integer.class),
                resultSet.getObject("hero_healing", Integer.class),
                resultSet.getObject("level", Integer.class),
                resultSet.getObject("duration_seconds", Integer.class),
                resultSet.getBoolean("parsed"));
    }

    /** A catalog hero; {@code active} is false for a hero the catalog no longer lists as current. */
    public record CatalogHero(UUID id, Integer dotaHeroId, String name, String slug, String iconUrl, boolean active) {
    }

    public record ImportCounts(int pending, int failed) {
    }
}
