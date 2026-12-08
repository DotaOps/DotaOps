package si.um.feri.dotaops.backend.notification.web;

/** @param authorizationUrl Discord's consent page for this link; the browser goes there next */
public record DiscordLinkStartResponse(String authorizationUrl) {
}
