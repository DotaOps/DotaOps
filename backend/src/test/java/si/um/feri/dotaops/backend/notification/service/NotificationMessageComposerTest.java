package si.um.feri.dotaops.backend.notification.service;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.service.NotificationMessageComposer.DiscordMessage;
import si.um.feri.dotaops.backend.notification.service.NotificationMessageComposer.EmailMessage;

import static org.assertj.core.api.Assertions.assertThat;

/** #176: the email and the Discord message of each notification type, and what a user-chosen name cannot do. */
class NotificationMessageComposerTest {

    private static final UUID NOTIFICATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TOURNAMENT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID MATCH_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-08T12:00:00Z");
    private static final String SITE = "https://dotaops.example";

    private final NotificationMessageComposer composer = new NotificationMessageComposer(
            new NotificationChannelProperties(SITE + "/", null, null));

    @Test
    void aNewApplicationLinksTheOrganizerToTheRegistrations() {
        NotificationOutbox notification = notification(
                NotificationType.TEAM_APPLICATION_SUBMITTED,
                "New team application",
                "Team Radiant Five applied to the tournament Mid Wars Open.",
                Map.of("tournamentId", TOURNAMENT_ID.toString(), "tournamentSlug", "mid-wars-open"));

        EmailMessage email = composer.email(notification);
        DiscordMessage discord = composer.discord(notification);

        String url = SITE + "/organizator?tournamentId=" + TOURNAMENT_ID + "&slug=mid-wars-open&view=registrations";
        assertThat(email.subject()).isEqualTo("DotaOps: New team application");
        assertThat(email.text())
                .startsWith("Team Radiant Five applied to the tournament Mid Wars Open.")
                .contains("Review applications: " + url)
                .contains("DotaOps sent you this message because you have an account there.");
        assertThat(email.html())
                .startsWith("<!doctype html>\n<html lang=\"en\">")
                .contains("<h1 style=\"margin:0 0 12px;font-size:20px\">New team application</h1>")
                .contains("href=\"" + url.replace("&", "&amp;") + "\"")
                .contains(">Review applications</a>");
        assertThat(discord.title()).isEqualTo("New team application");
        assertThat(discord.url()).isEqualTo(url);
        assertThat(discord.description())
                .isEqualTo("Team Radiant Five applied to the tournament Mid Wars Open.\n\n[Review applications](" + url
                        + ")");
    }

    @Test
    void aDecisionLinksTheCaptainToTheTournament() {
        for (NotificationType type : new NotificationType[] {
                NotificationType.TEAM_APPLICATION_APPROVED, NotificationType.TEAM_APPLICATION_REJECTED}) {
            NotificationOutbox notification = notification(type, "Team approved", "Message.",
                    Map.of("tournamentId", TOURNAMENT_ID.toString(), "tournamentSlug", "mid-wars-open"));

            assertThat(composer.link(notification).url()).isEqualTo(SITE + "/turnirji/mid-wars-open");
            assertThat(composer.link(notification).label()).isEqualTo("Open tournament");
        }
    }

    /** A scheduled match carries no slug in its payload; the tournament page also opens by id. */
    @Test
    void aScheduledMatchLinksToTheTournamentById() {
        NotificationOutbox notification = notification(NotificationType.MATCH_SCHEDULED, "Match scheduled",
                "Your team Radiant Five has a match scheduled in the tournament Mid Wars Open.",
                Map.of("tournamentId", TOURNAMENT_ID.toString(), "matchId", MATCH_ID.toString()));

        assertThat(composer.link(notification).url()).isEqualTo(SITE + "/turnirji/" + TOURNAMENT_ID);
        assertThat(composer.link(notification).label()).isEqualTo("View schedule");
        assertThat(composer.email(notification).subject()).isEqualTo("DotaOps: Match scheduled");
    }

    /** A payload value that is not an id or a slug never reaches a link. */
    @Test
    void aPayloadWithoutAValidTargetLinksToTheInbox() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED, "Team approved",
                "Message.",
                Map.of("tournamentId", "not-a-uuid", "tournamentSlug", "../../admin?x=<script>"));

        assertThat(composer.link(notification).url()).isEqualTo(SITE + "/obvestila");
        assertThat(composer.link(notification).label()).isEqualTo("Open notifications");
        assertThat(composer.email(notification).html()).doesNotContain("script").doesNotContain("admin");
        assertThat(composer.discord(notification).url()).isEqualTo(SITE + "/obvestila");
    }

    @Test
    void aNameCannotAddHtmlToTheEmail() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED,
                "Team <b>approved</b>",
                "Your team <img src=x onerror=alert(1)> was approved for the tournament \"A&B\".\nSecond line.",
                Map.of());

        EmailMessage email = composer.email(notification);

        assertThat(email.html())
                .doesNotContain("<img")
                .doesNotContain("<b>")
                .contains("&lt;img src=x onerror=alert(1)&gt;")
                .contains("&quot;A&amp;B&quot;.<br>Second line.")
                .contains("Team &lt;b&gt;approved&lt;/b&gt;");
        // The plain part is not HTML, so it stays as typed.
        assertThat(email.text()).contains("<img src=x onerror=alert(1)>");
    }

    /** A line break in a title would end the Subject header and start another one. */
    @Test
    void aTitleCannotBreakTheSubjectLine() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED,
                "Team approved\r\nBcc: someone@example.test", "Message.", Map.of());

        assertThat(composer.email(notification).subject())
                .isEqualTo("DotaOps: Team approved Bcc: someone@example.test")
                .doesNotContain("\r")
                .doesNotContain("\n");
        assertThat(composer.discord(notification).title()).doesNotContain("\n");
    }

    @Test
    void aLongTitleIsCutToTheSubjectAndEmbedLimits() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED, "N".repeat(400),
                "Message.", Map.of());

        assertThat(composer.email(notification).subject()).hasSize(200).endsWith("…");
        assertThat(composer.discord(notification).title())
                .hasSize(NotificationMessageComposer.DISCORD_TITLE_LIMIT)
                .endsWith("…");
    }

    /** Discord renders markdown in a description: a team name must not become a link, a mention or a heading. */
    @Test
    void aNameCannotAddMarkdownToTheDiscordMessage() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED, "Team approved",
                "Your team [click](https://evil.example) **bold** `code` was approved.", Map.of());

        assertThat(composer.discord(notification).description())
                .startsWith("Your team \\[click\\]\\(https://evil.example\\) \\*\\*bold\\*\\* \\`code\\` was "
                        + "approved.")
                .endsWith("\n\n[Open notifications](" + SITE + "/obvestila)");
    }

    @Test
    void markdownEscapingCoversEveryMarker() {
        assertThat(NotificationMessageComposer.escapeMarkdown("a*b_c~d`e|f>g[h]i(j)k#l\\m"))
                .isEqualTo("a\\*b\\_c\\~d\\`e\\|f\\>g\\[h\\]i\\(j\\)k\\#l\\\\m");
        assertThat(NotificationMessageComposer.escapeMarkdown(null)).isEmpty();
        assertThat(NotificationMessageComposer.escapeMarkdown("Team Čuki 5")).isEqualTo("Team Čuki 5");
    }

    /** The link must survive a long message, and a cut must not leave half an escape behind. */
    @Test
    void aLongDiscordMessageIsCutButKeepsItsLink() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED, "Team approved",
                "*".repeat(5000), Map.of());

        String description = composer.discord(notification).description();
        String linkLine = "\n\n[Open notifications](" + SITE + "/obvestila)";

        assertThat(description.length()).isLessThanOrEqualTo(NotificationMessageComposer.DISCORD_DESCRIPTION_LIMIT);
        assertThat(description).endsWith("…" + linkLine);
        String cut = description.substring(0, description.length() - linkLine.length() - 1);
        assertThat(cut).matches("(\\\\\\*)+");
    }

    @Test
    void theFrontendAddressIsUsedWithoutATrailingSlash() {
        NotificationOutbox notification = notification(NotificationType.TEAM_APPLICATION_APPROVED, "Team approved",
                "Message.", Map.of());

        assertThat(composer.link(notification).url()).isEqualTo("https://dotaops.example/obvestila");
        assertThat(new NotificationMessageComposer(NotificationChannelProperties.defaults()).link(notification).url())
                .isEqualTo("http://localhost:3000/obvestila");
    }

    private static NotificationOutbox notification(
            NotificationType type,
            String title,
            String message,
            Map<String, Object> payload
    ) {
        return new NotificationOutbox(
                NOTIFICATION_ID,
                PROFILE_ID,
                type,
                NotificationChannel.EMAIL,
                title,
                message,
                payload,
                NotificationStatus.PROCESSING,
                0,
                null,
                NOW,
                null,
                null,
                NOW,
                NOW);
    }
}
