package si.um.feri.dotaops.backend.integration;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Reply;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Linking a Discord account (37. Implementiraj email in Discord notification providerja) through the API, on a real
 * database and against a fake of Discord: a signed-in user starts a link, finishes it with the code Discord returned,
 * sees it on their profile and removes it. A link belongs to the profile that started it, a Discord account to one
 * profile, and nothing of the user's Discord token is stored.
 */
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class DiscordLinkIntegrationTest extends NotificationChannelsIntegrationSupport {

    private static final String USER_ACCESS_TOKEN = "user-access-token-from-discord";

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void aSignedInUserLinksSeesAndRemovesTheirDiscordAccount() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "player");
            String me = bearer(authUserId);
            String discordUserId = uniqueDiscordUserId();
            DISCORD.respond(request -> workingDiscord(request, discordUserId, "Čuki"));

            mockMvc.perform(get("/api/me/discord").header("Authorization", me))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.available").value(true))
                    .andExpect(jsonPath("$.data.linked").value(false))
                    .andExpect(jsonPath("$.data.displayName").doesNotExist());

            String state = start(me);
            assertThat(DISCORD.requests()).as("starting a link calls nobody").isEmpty();

            mockMvc.perform(post("/api/me/discord/link/complete").header("Authorization", me)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("code-from-discord", state)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.linked").value(true))
                    .andExpect(jsonPath("$.data.displayName").value("Čuki"))
                    .andExpect(jsonPath("$.data.linkedAt").exists())
                    // The page needs the name, not Discord's id of the account.
                    .andExpect(jsonPath("$.data.discordUserId").doesNotExist())
                    .andExpect(jsonPath("$.data.providerAccountId").doesNotExist());

            assertThat(DISCORD.requests()).extracting(Request::path).containsExactly(
                    "/oauth2/token", "/users/@me", "/guilds/" + GUILD_ID + "/members/" + discordUserId);

            Map<String, Object> stored = jdbcTemplate.queryForMap(
                    """
                    select provider::text as provider, provider_account_id, display_name, is_primary,
                           is_login_identity, verified_at is not null as verified, metadata::text as metadata,
                           profile_url
                    from public.profile_external_accounts
                    where profile_id = ?
                    """,
                    profileId);
            assertThat(stored)
                    .containsEntry("provider", "discord")
                    .containsEntry("provider_account_id", discordUserId)
                    .containsEntry("display_name", "Čuki")
                    .containsEntry("is_primary", true)
                    // The link is for messages only: nobody signs in to DotaOps with it.
                    .containsEntry("is_login_identity", false)
                    .containsEntry("verified", true)
                    .containsEntry("metadata", "{}");
            assertThat(stored.toString()).doesNotContain(USER_ACCESS_TOKEN);
            // A Discord link is not a Steam identity: the trigger that copies a primary Steam account leaves it alone.
            assertThat(jdbcTemplate.queryForObject(
                    "select steam_id from public.profiles where id = ?", String.class, profileId)).isNull();

            // The bot greets the account it can now reach: one Discord row, queued with the link, nothing in the inbox.
            List<Map<String, Object>> queued = notificationRows(profileId);
            assertThat(queued).hasSize(1);
            assertThat(queued.get(0))
                    .containsEntry("channel", "discord")
                    .containsEntry("type", "system")
                    .containsEntry("status", "queued")
                    .containsEntry("title", "Discord connected");
            assertThat(queued.get(0).toString()).doesNotContain(discordUserId);

            mockMvc.perform(get("/api/me/discord").header("Authorization", me))
                    .andExpect(jsonPath("$.data.linked").value(true))
                    .andExpect(jsonPath("$.data.displayName").value("Čuki"));

            mockMvc.perform(delete("/api/me/discord").header("Authorization", me))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.linked").value(false));
            assertThat(discordRows(profileId)).isZero();
            // Removing a link that is not there is not an error.
            mockMvc.perform(delete("/api/me/discord").header("Authorization", me))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.linked").value(false));
        });
    }

    /**
     * Link CSRF: an attacker starts a link, approves it with their own Discord account and gets the victim to open
     * the callback. The state names the attacker's profile, so the victim's signed-in request links nothing.
     */
    @Test
    void aLinkStartedByAnotherUserCannotBeFinishedInThisUsersSession() {
        rolledBack(() -> {
            UUID attacker = UUID.randomUUID();
            UUID victim = UUID.randomUUID();
            upsertProfile(attacker, "player");
            UUID victimProfileId = upsertProfile(victim, "player");
            DISCORD.respond(request -> workingDiscord(request, uniqueDiscordUserId(), "Attacker"));
            String attackersState = start(bearer(attacker));

            mockMvc.perform(post("/api/me/discord/link/complete").header("Authorization", bearer(victim))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("attackers-code", attackersState)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message", startsWith("This Discord link has expired or was started")));

            assertThat(discordRows(victimProfileId)).isZero();
            assertThat(DISCORD.requests()).as("Discord is not asked about a link that is not the caller's").isEmpty();
        });
    }

    @Test
    void aStateThatWasNotIssuedHereLinksNothing() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "player");
            DISCORD.respond(request -> workingDiscord(request, uniqueDiscordUserId(), "Čuki"));

            for (String state : List.of("made-up", "abc.def", profileId + ":9999999999:x.sig")) {
                mockMvc.perform(post("/api/me/discord/link/complete").header("Authorization", bearer(authUserId))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body("code-from-discord", state)))
                        .andExpect(status().isBadRequest());
            }

            assertThat(discordRows(profileId)).isZero();
            assertThat(DISCORD.requests()).isEmpty();
        });
    }

    /** One Discord account, one profile: the bot's message must reach the person the notification is for. */
    @Test
    void aDiscordAccountLinkedToOneProfileCannotBeLinkedToAnother() {
        rolledBack(() -> {
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            UUID firstProfileId = upsertProfile(first, "player");
            UUID secondProfileId = upsertProfile(second, "player");
            String discordUserId = uniqueDiscordUserId();
            DISCORD.respond(request -> workingDiscord(request, discordUserId, "Čuki"));

            complete(first, "first-code").andExpect(status().isOk());
            complete(second, "second-code")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message")
                            .value("This Discord account is already connected to another DotaOps profile."));

            assertThat(discordRows(firstProfileId)).isOne();
            assertThat(discordRows(secondProfileId)).isZero();
            // The refused link queues no welcome message to an account the second profile does not own.
            assertThat(notificationRows(secondProfileId)).isEmpty();

            // Linking it again from the profile that has it only refreshes the name, and greets the user again.
            DISCORD.respond(request -> workingDiscord(request, discordUserId, "Čuki 2"));
            complete(first, "third-code")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.displayName").value("Čuki 2"));
            assertThat(discordRows(firstProfileId)).isOne();
            assertThat(notificationRows(firstProfileId)).hasSize(2);
        });
    }

    @Test
    void linkingAnotherAccountReplacesTheOneTheProfileHad() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "player");
            String oldAccount = uniqueDiscordUserId();
            String newAccount = uniqueDiscordUserId();

            DISCORD.respond(request -> workingDiscord(request, oldAccount, "Stari"));
            complete(authUserId, "first-code").andExpect(status().isOk());
            DISCORD.respond(request -> workingDiscord(request, newAccount, "Novi"));
            complete(authUserId, "second-code")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.displayName").value("Novi"));

            assertThat(jdbcTemplate.queryForList(
                    "select provider_account_id from public.profile_external_accounts where profile_id = ?",
                    String.class, profileId)).containsExactly(newAccount);
        });
    }

    /** A code Discord does not accept (used twice, made up) is the user's to redo; Discord being down is not. */
    @Test
    void discordsAnswerDecidesBetweenABadRequestAndUnavailable() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "player");

            DISCORD.respond(request -> FakeHttpApi.json(400, "{\"error\":\"invalid_grant\"}"));
            complete(authUserId, "used-code")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message")
                            .value("Discord did not accept this sign-in. Start the link again."));

            DISCORD.respond(request -> FakeHttpApi.json(503, "upstream connect error"));
            complete(authUserId, "code-from-discord")
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("PROVIDER_UNAVAILABLE"))
                    .andExpect(jsonPath("$.message")
                            .value("Discord is temporarily unavailable. Try again later."));

            // The bot cannot add the user to the server, so it could never message them: no link is kept.
            String discordUserId = uniqueDiscordUserId();
            DISCORD.respond(request -> request.path().startsWith("/guilds/")
                    ? FakeHttpApi.json(403, "{\"message\":\"Missing Permissions\",\"code\":50013}")
                    : workingDiscord(request, discordUserId, "Čuki"));
            complete(authUserId, "code-from-discord").andExpect(status().isServiceUnavailable());

            assertThat(discordRows(profileId)).isZero();
            assertThat(notificationRows(profileId)).isEmpty();
        });
    }

    @Test
    void aRequestWithoutACodeOrAStateIsRefused() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            upsertProfile(authUserId, "player");

            for (String content : List.of("{}", body(" ", "state"), body("code", ""), body("c".repeat(513), "state"))) {
                mockMvc.perform(post("/api/me/discord/link/complete").header("Authorization", bearer(authUserId))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(content))
                        .andExpect(status().isBadRequest());
            }
            assertThat(DISCORD.requests()).isEmpty();
        });
    }

    @Test
    void signedOutVisitorsGetNothing() throws Exception {
        mockMvc.perform(get("/api/me/discord")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/me/discord/link")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/me/discord/link/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("code", "state")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/me/discord")).andExpect(status().isUnauthorized());
        assertThat(DISCORD.requests()).isEmpty();
    }

    /** Starts a link and returns the state Discord would hand back to the frontend. */
    private String start(String bearer) throws Exception {
        MvcResult started = mockMvc.perform(post("/api/me/discord/link").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authorizationUrl", startsWith("https://discord.example/oauth2/authorize?")))
                .andReturn();
        String url = objectMapper.readTree(started.getResponse().getContentAsString())
                .path("data").path("authorizationUrl").asText();
        var query = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
        assertThat(query.getFirst("client_id")).isEqualTo(CLIENT_ID);
        assertThat(url).doesNotContain(CLIENT_SECRET).doesNotContain(BOT_TOKEN);
        return query.getFirst("state");
    }

    private ResultActions complete(UUID authUserId, String code) throws Exception {
        String bearer = bearer(authUserId);
        return mockMvc.perform(post("/api/me/discord/link/complete").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(code, start(bearer))));
    }

    private String body(String code, String state) throws Exception {
        return objectMapper.writeValueAsString(Map.of("code", code, "state", state));
    }

    private int discordRows(UUID profileId) {
        return jdbcTemplate.queryForObject(
                """
                select count(*)
                from public.profile_external_accounts
                where profile_id = ?
                  and provider = 'discord'
                """,
                Integer.class,
                profileId);
    }

    private List<Map<String, Object>> notificationRows(UUID profileId) {
        return jdbcTemplate.queryForList(
                """
                select channel::text as channel, type::text as type, status::text as status, title, message,
                       payload::text as payload, event_key
                from public.notification_outbox
                where recipient_profile_id = ?
                order by created_at, id
                """,
                profileId);
    }

    private static Reply workingDiscord(Request request, String discordUserId, String name) {
        if ("/oauth2/token".equals(request.path())) {
            return FakeHttpApi.json(200, "{\"access_token\":\"" + USER_ACCESS_TOKEN
                    + "\",\"token_type\":\"Bearer\",\"expires_in\":604800,\"scope\":\"identify guilds.join\"}");
        }
        if ("/users/@me".equals(request.path())) {
            return FakeHttpApi.json(200, "{\"id\":\"" + discordUserId + "\",\"username\":\"cuki_dota\","
                    + "\"global_name\":\"" + name + "\"}");
        }
        if (request.path().equals("/guilds/" + GUILD_ID + "/members/" + discordUserId)) {
            return FakeHttpApi.json(201, "{\"user\":{\"id\":\"" + discordUserId + "\"}}");
        }
        return FakeHttpApi.json(404, "{\"message\":\"404: Not Found\",\"code\":0}");
    }
}
