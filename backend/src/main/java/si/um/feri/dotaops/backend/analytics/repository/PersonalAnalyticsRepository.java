package si.um.feri.dotaops.backend.analytics.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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

    public List<PersonalGameFact> findGameFacts(UUID profileId, AnalyticsFilters filters) {
        return findGames(profileId, filters, true, this::mapFact);
    }

    /** Heroes and Insights compare a hero with the whole population, so the hero filter is applied later. */
    public List<HeroGameFact> findHeroGameFacts(UUID profileId, AnalyticsFilters filters) {
        return findGames(profileId, filters, false, this::mapHeroFact);
    }

    private <T> List<T> findGames(UUID profileId, AnalyticsFilters filters, boolean withHero, RowMapper<T> mapper) {
        List<Object> parameters = new ArrayList<>();
        String sql = gamesQuery(profileId, filters, withHero, parameters);
        return jdbcTemplate.query(sql, mapper, parameters.toArray());
    }

    public record HistoryRow(PersonalGameFact game, int total, int withDetails) {
    }

    /** Page after merging the two sources. Totals and rows come from the same database snapshot. */
    public List<HistoryRow> history(UUID profileId, int page, int size) {
        List<Object> parameters = new ArrayList<>();
        String games = gamesQuery(profileId, new AnalyticsFilters(null, null, profileId, null, size), true, parameters);
        String sql = """
                select g.*, count(*) over () as total, count(match_game_id) over () as with_details
                from (%s) g
                where won is not null and dota_match_id is not null
                order by played_at desc nulls last, game_key desc
                limit ? offset ?
                """.formatted(games);
        parameters.add(size);
        parameters.add((long) page * size);
        return jdbcTemplate.query(sql, (rs, i) -> new HistoryRow(mapFact(rs, i),
                rs.getInt("total"), rs.getInt("with_details")), parameters.toArray());
    }

    private static String gamesQuery(UUID profileId, AnalyticsFilters filters, boolean withHero, List<Object> parameters) {
        parameters.add(profileId);
        String scope = scopeClauses(filters, withHero, parameters);
        String detailed = """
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
                  h.slug as hero_slug,
                  coalesce(h.icon_url, h.image_url) as hero_icon_url,
                  coalesce(h.is_active, false) as hero_active,
                  coalesce(mp.team_side, case mp.is_radiant when true then 'RADIANT' when false then 'DIRE' end)
                    as side,
                  outcome.won,
                  mp.kills, mp.deaths, mp.assists, mp.last_hits, mp.denies,
                  mp.gold_per_min, mp.xp_per_min, mp.net_worth, mp.hero_damage,
                  mp.tower_damage, mp.hero_healing, mp.level,
                  coalesce(mg.duration_seconds, mp.duration_seconds) as duration_seconds,
                  mg.opendota_parse_version is not null as parsed
                """ + OWN_GAMES_FROM + scope + ONE_ROW_PER_GAME;
        if (filters.teamId() != null || filters.tournamentId() != null) {
            return detailed;
        }

        parameters.add(profileId);
        String heroClause = "";
        if (withHero && filters.heroId() != null) {
            heroClause = " and h.id = ?";
            parameters.add(filters.heroId());
        }
        return "(" + detailed + ") union all " + HISTORY + heroClause;
    }

    // Only the currently linked account. A complete player row takes precedence, including when a
    // tournament game was cancelled or filtered out. A queued import without a player row does not.
    private static final String HISTORY = """
            select ph.id, null::uuid, ph.dota_match_id, ph.played_at, true,
                   null::text, null::text, h.id, ph.dota_hero_id, h.localized_name, h.slug,
                   coalesce(h.icon_url, h.image_url), coalesce(h.is_active, false),
                   case when ph.radiant then 'RADIANT' else 'DIRE' end, ph.won,
                   ph.kills, ph.deaths, ph.assists, ph.last_hits, ph.denies,
                   ph.gold_per_min, ph.xp_per_min, ph.net_worth, ph.hero_damage,
                   ph.tower_damage, ph.hero_healing, ph.level, ph.duration_seconds, false
            from public.personal_match_history ph
            join public.profiles p on p.id = ph.profile_id
            left join public.heroes h on h.dota_hero_id = ph.dota_hero_id
            where ph.profile_id = ?
              and (p.opendota_account_id = ph.account_id
                or (coalesce(p.opendota_account_id, 0) = 0 and p.steam_id = (76561197960265728 + ph.account_id)::text))
              and not exists (
                select 1
                from public.match_players mp
                left join public.match_games mg on mg.id = mp.match_game_id
                left join public.matches m on m.id = coalesce(mg.match_id, mp.match_id)
                where mp.profile_id = ph.profile_id
                  and ltrim(coalesce(mg.dota_match_id, m.dota_match_id), '0') = ph.dota_match_id
              )
            """;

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
                resultSet.getObject("last_hits", Integer.class),
                resultSet.getObject("denies", Integer.class),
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
