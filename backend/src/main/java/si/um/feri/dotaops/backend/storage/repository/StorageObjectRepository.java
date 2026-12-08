package si.um.feri.dotaops.backend.storage.repository;

import java.time.Duration;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads Supabase's {@code storage.objects} to find uploads nothing references (41, #180). Only reads: objects are
 * deleted through the Storage API, which also removes the file.
 */
@Repository
public class StorageObjectRepository {

    private final JdbcTemplate jdbcTemplate;

    public StorageObjectRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** False on a plain Postgres without Supabase Storage, such as CI. */
    public boolean storageSchemaPresent() {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select to_regclass('storage.objects') is not null", Boolean.class));
    }

    /**
     * Avatar objects older than {@code olderThan} that no profile references, by path or by public URL. Only names
     * under {@code profiles/} are considered.
     */
    public List<String> findUnreferencedAvatars(String bucket, String publicUrlPrefix, Duration olderThan, int limit) {
        return jdbcTemplate.queryForList(
                """
                select o.name
                from storage.objects o
                where o.bucket_id = ?
                  and o.name like 'profiles/%'
                  and o.created_at < now() - make_interval(secs => ?)
                  and not exists (
                    select 1
                    from public.profiles p
                    where p.avatar_path = o.name
                       or p.avatar_url = ? || o.name
                  )
                order by o.created_at, o.name
                limit ?
                """,
                String.class,
                bucket,
                olderThan.toSeconds(),
                publicUrlPrefix,
                limit);
    }

    /**
     * Team logo and banner objects older than {@code olderThan} that no team references, by path or by public URL.
     * Only names under {@code teams/} are considered. Disbanded teams still count as references.
     */
    public List<String> findUnreferencedTeamAssets(
            String bucket,
            String publicUrlPrefix,
            Duration olderThan,
            int limit
    ) {
        return jdbcTemplate.queryForList(
                """
                select o.name
                from storage.objects o
                where o.bucket_id = ?
                  and o.name like 'teams/%'
                  and o.created_at < now() - make_interval(secs => ?)
                  and not exists (
                    select 1
                    from public.teams t
                    where t.logo_path = o.name
                       or t.banner_path = o.name
                       or t.logo_url = ? || o.name
                       or t.banner_url = ? || o.name
                  )
                order by o.created_at, o.name
                limit ?
                """,
                String.class,
                bucket,
                olderThan.toSeconds(),
                publicUrlPrefix,
                publicUrlPrefix,
                limit);
    }
}
