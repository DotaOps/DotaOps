package si.um.feri.dotaops.backend.notification.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.common.error.ConflictException;

/**
 * A profile's linked Discord account (#176): a {@code profile_external_accounts} row with provider {@code discord}.
 * A profile has at most one, and a Discord account belongs to at most one profile. It is not a login identity; the
 * bot only sends that account the profile's notifications.
 */
@Repository
public class DiscordAccountRepository {

    private static final String TAKEN = "This Discord account is already connected to another DotaOps profile.";

    private final JdbcTemplate jdbcTemplate;

    public DiscordAccountRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<LinkedDiscordAccount> find(UUID profileId) {
        return jdbcTemplate.query(
                        """
                        select provider_account_id, display_name, coalesce(verified_at, created_at) as linked_at
                        from public.profile_external_accounts
                        where profile_id = ?
                          and provider = 'discord'
                        order by is_primary desc, created_at desc
                        limit 1
                        """,
                        (resultSet, rowNumber) -> new LinkedDiscordAccount(
                                resultSet.getString("provider_account_id"),
                                resultSet.getString("display_name"),
                                resultSet.getObject("linked_at", OffsetDateTime.class)),
                        profileId)
                .stream()
                .findFirst();
    }

    /**
     * Links the Discord account to the profile, replacing the one it had. Linking the same account again only
     * refreshes its name.
     *
     * @throws ConflictException when the Discord account belongs to another profile; nothing changes then
     */
    @Transactional
    public void link(UUID profileId, String discordUserId, String displayName) {
        List<UUID> owners = jdbcTemplate.queryForList(
                """
                select profile_id
                from public.profile_external_accounts
                where provider = 'discord'
                  and provider_account_id = ?
                for update
                """,
                UUID.class,
                discordUserId);
        if (owners.stream().anyMatch(owner -> !profileId.equals(owner))) {
            throw new ConflictException(TAKEN);
        }

        jdbcTemplate.update(
                """
                delete from public.profile_external_accounts
                where profile_id = ?
                  and provider = 'discord'
                  and provider_account_id <> ?
                """,
                profileId,
                discordUserId);

        int written = jdbcTemplate.update(
                """
                insert into public.profile_external_accounts (
                  profile_id,
                  provider,
                  provider_account_id,
                  display_name,
                  is_primary,
                  is_login_identity,
                  verified_at
                )
                values (?, 'discord', ?, ?, true, false, now())
                on conflict (provider, provider_account_id) do update
                set
                  display_name = excluded.display_name,
                  is_primary = true,
                  verified_at = now(),
                  updated_at = now()
                where public.profile_external_accounts.profile_id = excluded.profile_id
                """,
                profileId,
                discordUserId,
                displayName);
        if (written != 1) {
            // Another profile linked the account between the check and the write; the delete rolls back with this.
            throw new ConflictException(TAKEN);
        }
    }

    /** Removes the profile's Discord link. Returns how many rows went: 0 when there was none. */
    @Transactional
    public int unlink(UUID profileId) {
        return jdbcTemplate.update(
                """
                delete from public.profile_external_accounts
                where profile_id = ?
                  and provider = 'discord'
                """,
                profileId);
    }

    /**
     * @param discordUserId Discord's id of the account
     * @param displayName   the account's name when it was linked
     * @param linkedAt      when it was linked, or last linked again
     */
    public record LinkedDiscordAccount(String discordUserId, String displayName, OffsetDateTime linkedAt) {
    }
}
