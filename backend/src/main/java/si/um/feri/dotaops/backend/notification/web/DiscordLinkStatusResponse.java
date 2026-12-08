package si.um.feri.dotaops.backend.notification.web;

import java.time.OffsetDateTime;

/**
 * The caller's Discord link (#176).
 *
 * @param available   whether Discord notifications are set up on this backend, so an account can be linked
 * @param linked      whether the caller has a linked Discord account
 * @param displayName the linked account's name, or {@code null}
 * @param linkedAt    when it was linked, or {@code null}
 */
public record DiscordLinkStatusResponse(
        boolean available,
        boolean linked,
        String displayName,
        OffsetDateTime linkedAt
) {
}
