package si.um.feri.dotaops.backend.notification.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * What Discord sent the browser back with.
 *
 * @param code  the one-time OAuth code
 * @param state the state this backend issued when the link started
 */
public record CompleteDiscordLinkRequest(
        @NotBlank @Size(max = 512) String code,
        @NotBlank @Size(max = 512) String state
) {
}
