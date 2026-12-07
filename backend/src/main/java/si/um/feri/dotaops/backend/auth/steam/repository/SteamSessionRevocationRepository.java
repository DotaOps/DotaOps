package si.um.feri.dotaops.backend.auth.steam.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Steam session cookies revoked by logout (#147, V49). */
@Repository
public class SteamSessionRevocationRepository {

    private final JdbcTemplate jdbcTemplate;

    public SteamSessionRevocationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean isRevoked(UUID sessionId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select exists (select 1 from private.steam_session_revocations where session_id = ?)",
                Boolean.class,
                sessionId));
    }

    /** Revokes the session until it would have expired, and drops rows whose cookies have expired anyway. */
    public void revoke(UUID sessionId, UUID profileId, Instant expiresAt) {
        jdbcTemplate.update("delete from private.steam_session_revocations where expires_at < now()");
        jdbcTemplate.update(
                """
                insert into private.steam_session_revocations (session_id, profile_id, expires_at)
                values (?, ?, ?)
                on conflict (session_id) do nothing
                """,
                sessionId,
                profileId,
                Timestamp.from(expiresAt));
    }
}
