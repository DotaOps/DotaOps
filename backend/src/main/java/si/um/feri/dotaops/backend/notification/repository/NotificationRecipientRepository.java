package si.um.feri.dotaops.backend.notification.repository;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Where a profile can be reached outside the app (#176). Read when a notification is queued and again when it is
 * sent; an address is never copied into the outbox row, whose payload its recipient and the audit log can read.
 */
@Repository
public class NotificationRecipientRepository {

    private final JdbcTemplate jdbcTemplate;

    public NotificationRecipientRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * The email of the profile's auth user and its linked Discord account, each {@code null} when there is none. A
     * profile that signs in only with Steam has no auth user and so no email.
     */
    public NotificationContact findContact(UUID profileId) {
        return jdbcTemplate.query(
                        """
                        select
                          (
                            select nullif(btrim(u.email), '')
                            from auth.users u
                            where u.id = p.auth_user_id
                          ) as email,
                          (
                            select a.provider_account_id
                            from public.profile_external_accounts a
                            where a.profile_id = p.id
                              and a.provider = 'discord'
                            order by a.is_primary desc, a.created_at desc
                            limit 1
                          ) as discord_user_id
                        from public.profiles p
                        where p.id = ?
                        """,
                        (resultSet, rowNumber) -> new NotificationContact(
                                resultSet.getString("email"),
                                resultSet.getString("discord_user_id")),
                        profileId)
                .stream()
                .findFirst()
                .orElse(NotificationContact.NONE);
    }

    /**
     * @param email         the address of the profile's auth user, or {@code null}
     * @param discordUserId the id of the linked Discord account, or {@code null}
     */
    public record NotificationContact(String email, String discordUserId) {

        public static final NotificationContact NONE = new NotificationContact(null, null);
    }
}
