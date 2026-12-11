package si.um.feri.dotaops.backend.notification.service;

import java.nio.charset.StandardCharsets;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.web.NotificationInboxItem;

/**
 * Turns an outbox row into an email and a Discord message (#176). Both carry the row's title and message, as the
 * in-app inbox shows them, and one link: to the organizer's registrations for a new application, to the tournament
 * for a decision or a scheduled match, and to the inbox otherwise.
 *
 * <p>Titles and messages hold team and tournament names, which users choose. They are escaped for each format: HTML
 * in the email body, line breaks in the subject, markdown in Discord.
 */
@Component
public class NotificationMessageComposer {

    static final int DISCORD_TITLE_LIMIT = 256;
    static final int DISCORD_DESCRIPTION_LIMIT = 4096;
    private static final int SUBJECT_LIMIT = 200;
    private static final String FOOTER = "DotaOps sent you this message because you have an account there.";

    private final String frontendBaseUrl;

    public NotificationMessageComposer(NotificationChannelProperties properties) {
        this.frontendBaseUrl = properties.frontendBaseUrl();
    }

    public EmailMessage email(NotificationOutbox notification) {
        Link link = link(notification);
        String title = singleLine(notification.title());
        String text = notification.message() + "\n\n" + link.label() + ": " + link.url() + "\n\n" + FOOTER + "\n";
        return new EmailMessage(truncate("DotaOps: " + title, SUBJECT_LIMIT), text, html(title, notification, link));
    }

    public DiscordMessage discord(NotificationOutbox notification) {
        Link link = link(notification);
        String linkLine = "\n\n[" + link.label() + "](" + link.url() + ")";
        String message = truncate(escapeMarkdown(notification.message()),
                DISCORD_DESCRIPTION_LIMIT - linkLine.length());
        return new DiscordMessage(
                truncate(singleLine(notification.title()), DISCORD_TITLE_LIMIT),
                message + linkLine,
                link.url());
    }

    Link link(NotificationOutbox notification) {
        NotificationInboxItem.Target target = NotificationInboxItem.from(notification).target();
        String tournament = target.tournamentSlug() != null
                ? target.tournamentSlug()
                : target.tournamentId() == null ? null : target.tournamentId().toString();

        switch (notification.type()) {
            case TEAM_APPLICATION_SUBMITTED:
                if (target.tournamentId() != null && target.tournamentSlug() != null) {
                    return new Link(
                            frontendBaseUrl + "/organizator?tournamentId=" + target.tournamentId()
                                    + "&slug=" + target.tournamentSlug() + "&view=registrations",
                            "Review applications");
                }
                break;
            case TEAM_APPLICATION_APPROVED, TEAM_APPLICATION_REJECTED:
                if (tournament != null) {
                    return new Link(frontendBaseUrl + "/turnirji/" + tournament, "Open tournament");
                }
                break;
            case MATCH_SCHEDULED:
                if (tournament != null) {
                    return new Link(frontendBaseUrl + "/turnirji/" + tournament, "View schedule");
                }
                break;
            default:
                break;
        }

        return new Link(frontendBaseUrl + "/obvestila", "Open notifications");
    }

    private String html(String title, NotificationOutbox notification, Link link) {
        return """
                <!doctype html>
                <html lang="en">
                <body style="margin:0;padding:24px;background:#f4f4f5;font-family:Arial,Helvetica,sans-serif;color:#18181b">
                <table role="presentation" width="100%%" style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:8px">
                <tr><td style="padding:24px">
                <p style="margin:0 0 8px;font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:#71717a">DotaOps</p>
                <h1 style="margin:0 0 12px;font-size:20px">%s</h1>
                <p style="margin:0 0 20px;font-size:15px;line-height:1.5">%s</p>
                <p style="margin:0 0 20px"><a href="%s" style="display:inline-block;padding:10px 16px;background:#18181b;color:#ffffff;text-decoration:none;border-radius:6px;font-size:14px">%s</a></p>
                <p style="margin:0;font-size:12px;color:#71717a">%s</p>
                </td></tr>
                </table>
                </body>
                </html>
                """.formatted(
                escapeHtml(title),
                escapeHtml(notification.message()).replace("\n", "<br>"),
                escapeHtml(link.url()),
                escapeHtml(link.label()),
                escapeHtml(FOOTER));
    }

    private static String escapeHtml(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value, StandardCharsets.UTF_8.name());
    }

    /** Discord renders markdown in an embed's description; a backslash before each marker shows it as typed. */
    static String escapeMarkdown(String value) {
        if (value == null) {
            return "";
        }

        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if ("\\*_~`|>[]()#".indexOf(character) >= 0) {
                escaped.append('\\');
            }
            escaped.append(character);
        }
        return escaped.toString();
    }

    /** A header value must stay on one line: control characters become spaces. */
    static String singleLine(String value) {
        return value == null ? "" : value.replaceAll("\\p{Cntrl}+", " ").trim();
    }

    private static String truncate(String value, int limit) {
        if (value.length() <= limit) {
            return value;
        }

        // Not in the middle of an escape or a surrogate pair.
        int end = limit - 1;
        while (end > 0 && (value.charAt(end - 1) == '\\' || Character.isHighSurrogate(value.charAt(end - 1)))) {
            end--;
        }
        return value.substring(0, end) + "…";
    }

    /** @param html the same content as {@code text}, for clients that show HTML */
    public record EmailMessage(String subject, String text, String html) {
    }

    /** One embed: {@code url} makes the title a link, and the description ends with the same link. */
    public record DiscordMessage(String title, String description, String url) {
    }

    record Link(String url, String label) {
    }
}
