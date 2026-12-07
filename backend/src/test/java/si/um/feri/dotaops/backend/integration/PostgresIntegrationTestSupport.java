package si.um.feri.dotaops.backend.integration;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class PostgresIntegrationTestSupport {

    private static final List<String> SUPABASE_ROLES = List.of("anon", "authenticated", "service_role");

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    protected <T> T asAuthenticated(UUID authUserId, Supplier<T> operation) {
        return asRole("authenticated", authUserId, operation);
    }

    protected <T> T asServiceRole(Supplier<T> operation) {
        return asRole("service_role", null, operation);
    }

    protected <T> T asBackend(Supplier<T> operation) {
        return new TransactionTemplate(transactionManager).execute(status -> operation.get());
    }

    /** Runs the operation in a transaction that is always rolled back, so nothing it writes stays in the database. */
    protected <T> T inRolledBackTransaction(Supplier<T> operation) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            try {
                return operation.get();
            } finally {
                status.setRollbackOnly();
            }
        });
    }

    /**
     * Calls a private helper the way an RLS policy does for this user: as the backend role, with the JWT subject set.
     * Browser roles have no USAGE on the private schema since V50, so they cannot name the helper themselves.
     */
    protected <T> T asPolicyHelperFor(UUID authUserId, Supplier<T> operation) {
        return inRolledBackTransaction(() -> {
            jdbcTemplate.queryForObject(
                    "select set_config('request.jwt.claim.sub', ?, true)",
                    String.class,
                    authUserId.toString());
            return operation.get();
        });
    }

    protected <T> T asAuthenticatedWithTemporaryGrant(
            UUID authUserId,
            String grantSql,
            Supplier<T> operation
    ) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            jdbcTemplate.execute(grantSql);

            try {
                jdbcTemplate.execute("set local role authenticated");
                jdbcTemplate.queryForObject(
                        "select set_config('request.jwt.claim.sub', ?, true)",
                        String.class,
                        authUserId.toString());
                return operation.get();
            } finally {
                status.setRollbackOnly();
            }
        });
    }

    protected <T> T asRole(String role, UUID authUserId, Supplier<T> operation) {
        if (!SUPABASE_ROLES.contains(role)) {
            throw new IllegalArgumentException("Unsupported test role: " + role);
        }

        return asBackend(() -> {
            jdbcTemplate.execute("set local role " + role);
            if (authUserId == null) {
                jdbcTemplate.queryForObject(
                        "select set_config('request.jwt.claim.sub', '', true)",
                        String.class);
            } else {
                jdbcTemplate.queryForObject(
                        "select set_config('request.jwt.claim.sub', ?, true)",
                        String.class,
                        authUserId.toString());
            }

            return operation.get();
        });
    }

    protected void seedAuthUser(UUID authUserId) {
        jdbcTemplate.update(
                """
                insert into auth.users (id, email)
                values (?, ?)
                on conflict (id) do nothing
                """,
                authUserId,
                authUserId + "@integration.test");
    }

    /**
     * The ids of the first {@code count} heroes by Dota hero id. A fresh database (CI) holds only the heroes other
     * tests left behind, so placeholder heroes with Dota ids from 8001 fill the gap; in a rolled-back transaction they
     * go away with it.
     */
    protected List<UUID> heroIds(int count) {
        Integer existing = jdbcTemplate.queryForObject("select count(*) from public.heroes", Integer.class);
        if (existing == null || existing < count) {
            jdbcTemplate.update(
                    """
                    insert into public.heroes (dota_hero_id, name, localized_name)
                    select n, 'npc_dota_hero_placeholder_' || n, 'Placeholder ' || n
                    from generate_series(8001, 8000 + ?) as n
                    on conflict do nothing
                    """,
                    count);
        }
        return jdbcTemplate.queryForList(
                "select id from public.heroes order by dota_hero_id limit ?", UUID.class, count);
    }

    protected UUID upsertProfile(UUID authUserId, String role) {
        seedAuthUser(authUserId);
        String nickname = "it_" + uniqueSuffix();

        return jdbcTemplate.queryForObject(
                """
                insert into public.profiles (auth_user_id, nickname, display_name, role)
                values (?, ?, ?, ?::public.dotaops_user_role)
                on conflict (auth_user_id) do update
                set nickname = excluded.nickname,
                    display_name = excluded.display_name,
                    role = excluded.role,
                    updated_at = now()
                returning id
                """,
                UUID.class,
                authUserId,
                nickname,
                nickname,
                role);
    }

    /**
     * Fills every game of {@code tournamentId} that has player rows up to ten (#170: team metrics count only complete
     * games). The added rows are unmatched players with no profile, team or hero, so they change no team, player or
     * hero figure; they reuse the game's import and take free player slots.
     */
    protected void completeLineups(UUID tournamentId) {
        jdbcTemplate.update(
                """
                insert into public.match_players (match_import_id, match_id, match_game_id, player_slot, is_radiant)
                select g.import_id, g.match_id, g.id, free.slot, free.slot < 128
                from (
                  select
                    mg.id,
                    mg.match_id,
                    (select mp.match_import_id from public.match_players mp
                     where mp.match_game_id = mg.id order by mp.player_slot limit 1) as import_id,
                    (select count(*) from public.match_players mp where mp.match_game_id = mg.id) as row_count
                  from public.match_games mg
                  join public.matches m on m.id = mg.match_id
                  where m.tournament_id = ?
                ) g
                cross join lateral (
                  select slot
                  from generate_series(0, 255) slot
                  where not exists (
                    select 1 from public.match_players used
                    where (used.match_game_id = g.id or used.match_import_id = g.import_id)
                      and used.player_slot = slot
                  )
                  order by slot
                  limit greatest(10 - g.row_count, 0)
                ) free
                where g.row_count between 1 and 9
                """,
                tournamentId);
    }

    protected static String uniqueSuffix() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    protected static String uniqueSteamId64() {
        long value = Math.abs(UUID.randomUUID().getLeastSignificantBits() % 10_000_000_000L);
        return "7656119" + String.format("%010d", value);
    }
}
