package si.um.feri.dotaops.backend.opendota.service;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OpenDotaClientTest {

    private static final long ACCOUNT_ID = 39734273L;
    private static final long MATCH_ID = 7894561230L;

    @Test
    void fetchPlayerParsesOpenDotaProfileResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/players/" + ACCOUNT_ID))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "profile": {
                            "account_id": 39734273,
                            "personaname": "Dota Player",
                            "avatarfull": "https://cdn.example.test/avatar.png",
                            "profileurl": "https://steamcommunity.com/profiles/76561198000000001/"
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        var profile = client.fetchPlayer(ACCOUNT_ID);

        assertThat(profile).isPresent();
        assertThat(profile.orElseThrow().accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(profile.orElseThrow().personaName()).isEqualTo("Dota Player");
        assertThat(profile.orElseThrow().avatarUrl()).isEqualTo("https://cdn.example.test/avatar.png");
        server.verify();
    }

    @Test
    void fetchPlayerReturnsEmptyOnRateLimit() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/players/" + ACCOUNT_ID))
                .andExpect(method(GET))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThat(client.fetchPlayer(ACCOUNT_ID)).isEmpty();
        server.verify();
    }

    @Test
    void fetchRecentMatchesParsesBasicMatchFields() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/players/" + ACCOUNT_ID + "/matches?limit=2"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        [
                          {
                            "match_id": 7740000001,
                            "start_time": 1778544000,
                            "hero_id": 1,
                            "player_slot": 0,
                            "radiant_win": true
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        var matches = client.fetchRecentMatches(ACCOUNT_ID, 2);

        assertThat(matches).hasSize(1);
        assertThat(matches.getFirst().matchId()).isEqualTo(7740000001L);
        assertThat(matches.getFirst().heroId()).isEqualTo(1);
        assertThat(matches.getFirst().radiantWin()).isTrue();
        server.verify();
    }

    @Test
    void historyHasNoRecentLimitAndIncludesBothSidesWithoutInventingStats() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);
        server.expect(request -> {
            assertThat(request.getURI().getPath()).isEqualTo("/api/players/" + ACCOUNT_ID + "/matches");
            assertThat(request.getURI().getQuery()).contains("significant=0", "project=hero_id",
                    "project=kills", "project=gold_per_min", "project=xp_per_min").doesNotContain("limit=");
        }).andRespond(withSuccess("""
                [
                  {"match_id":9000000001,"player_slot":128,"radiant_win":false,"kills":1,"deaths":0,
                   "assists":5,"hero_id":4,"gold_per_min":503,"start_time":1700000000},
                  {"match_id":9000000001,"player_slot":128,"radiant_win":false,"kills":1,"deaths":0,"assists":5},
                  {"match_id":9000000000,"player_slot":1,"radiant_win":false,"kills":0,"deaths":2,"assists":0},
                  {"match_id":8999999999,"player_slot":1,"kills":0,"deaths":2,"assists":0},
                  {"match_id":8999999998,"player_slot":1,"radiant_win":true,"deaths":2,"assists":0},
                  {"match_id":-1}
                ]
                """, MediaType.APPLICATION_JSON));

        var history = client.fetchPlayerHistory(ACCOUNT_ID);
        assertThat(history.games()).hasSize(2);
        assertThat(history.skipped()).isEqualTo(3);
        var dire = history.games().getFirst();
        assertThat(dire.matchId()).isEqualTo(9000000001L);
        assertThat(dire.radiant()).isFalse();
        assertThat(dire.won()).isTrue();
        assertThat(dire.goldPerMin()).isEqualTo(503);
        assertThat(dire.xpPerMin()).isNull();
        assertThat(history.games().getLast().won()).isFalse();
        server.verify();
    }

    @Test
    void emptyHistoryIsDifferentFromAnInvalidResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);
        server.expect(method(GET)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(method(GET)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchPlayerHistory(ACCOUNT_ID).games()).isEmpty();
        assertThatThrownBy(() -> client.fetchPlayerHistory(ACCOUNT_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        server.verify();
    }

    @Test
    void fetchMatchReturnsRawMatchPayload() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "match_id": 7894561230,
                          "duration": 1900,
                          "start_time": 1778544000,
                          "radiant_win": true,
                          "game_mode": 22,
                          "lobby_type": 7,
                          "radiant_score": 42,
                          "dire_score": 31,
                          "players": [
                            {
                              "account_id": 39734273,
                              "player_slot": 0,
                              "hero_id": 1,
                              "kills": 8,
                              "last_hits": 120,
                              "gold_per_min": 500,
                              "xp_per_min": 600,
                              "hero_damage": 20000,
                              "tower_damage": 1200,
                              "hero_healing": 300,
                              "item_0": 50,
                              "item_1": 63,
                              "item_2": 147,
                              "item_3": 0,
                              "item_4": 0,
                              "item_5": 0,
                              "backpack_0": 36,
                              "backpack_1": 0,
                              "backpack_2": 0,
                              "item_neutral": 674
                            }
                          ],
                          "unknown_field": "ignored"
                        }
                        """, MediaType.APPLICATION_JSON));

        var match = client.fetchMatch(MATCH_ID);

        assertThat(match.matchId()).isEqualTo(MATCH_ID);
        assertThat(match.duration()).isEqualTo(1900);
        assertThat(match.radiantWin()).isTrue();
        assertThat(match.gameMode()).isEqualTo(22);
        assertThat(match.lobbyType()).isEqualTo(7);
        assertThat(match.radiantScore()).isEqualTo(42);
        assertThat(match.direScore()).isEqualTo(31);
        assertThat(match.players()).hasSize(1);
        assertThat(match.players().getFirst().accountId()).isEqualTo(ACCOUNT_ID);
        assertThat(match.players().getFirst().goldPerMin()).isEqualTo(500);
        assertThat(match.players().getFirst().item0()).isEqualTo(50);
        assertThat(match.players().getFirst().backpack0()).isEqualTo(36);
        assertThat(match.players().getFirst().itemNeutral()).isEqualTo(674);
        assertThat(match.rawPayload().path("match_id").asLong()).isEqualTo(MATCH_ID);
        server.verify();
    }

    @Test
    void fetchMatchAddsApiKeyWhenConfigured() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(
                new OpenDotaProperties("https://opendota.example.test/api", "server-only-key"),
                builder,
                1);

        server.expect(requestTo("https://opendota.example.test/api/matches/" + MATCH_ID + "?api_key=server-only-key"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "match_id": 7894561230,
                          "players": []
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.fetchMatch(MATCH_ID).matchId()).isEqualTo(MATCH_ID);
        server.verify();
    }

    @Test
    void fetchHeroesParsesOpenDotaHeroList() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/heroes"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        [
                          {
                            "id": 1,
                            "name": "npc_dota_hero_antimage",
                            "localized_name": "Anti-Mage",
                            "roles": ["Carry", "Escape"],
                            "unknown_field": "ignored"
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        var heroes = client.fetchHeroes();

        assertThat(heroes).hasSize(1);
        assertThat(heroes.getFirst().id()).isEqualTo(1);
        assertThat(heroes.getFirst().name()).isEqualTo("npc_dota_hero_antimage");
        assertThat(heroes.getFirst().localizedName()).isEqualTo("Anti-Mage");
        assertThat(heroes.getFirst().roles()).containsExactly("Carry", "Escape");
        server.verify();
    }

    @Test
    void fetchHeroesAddsApiKeyWhenConfigured() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(
                new OpenDotaProperties("https://opendota.example.test/api", "server-only-key"),
                builder,
                1);

        server.expect(requestTo("https://opendota.example.test/api/heroes?api_key=server-only-key"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        [
                          {
                            "id": 1,
                            "name": "npc_dota_hero_antimage",
                            "localized_name": "Anti-Mage",
                            "roles": []
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.fetchHeroes()).hasSize(1);
        server.verify();
    }

    @Test
    void fetchHeroesMapsInvalidJsonToInvalidProviderResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/heroes"))
                .andExpect(method(GET))
                .andRespond(withSuccess("not-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(client::fetchHeroes)
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        server.verify();
    }

    @Test
    void fetchConstantsReadsTheConstantsEndpoints() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/constants/item_ids"))
                .andExpect(method(GET))
                .andRespond(withSuccess("{\"1\": \"blink\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.opendota.com/api/constants/patch"))
                .andExpect(method(GET))
                .andRespond(withSuccess("[{\"name\": \"7.39\", \"id\": 59}]", MediaType.APPLICATION_JSON));

        assertThat(client.fetchObjectConstant("item_ids").path("1").asText()).isEqualTo("blink");
        assertThat(client.fetchPatchConstant()).hasSize(1);
        server.verify();
    }

    @Test
    void fetchConstantsRejectTheWrongShape() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/constants/items"))
                .andExpect(method(GET))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.opendota.com/api/constants/patch"))
                .andExpect(method(GET))
                .andRespond(withSuccess("not-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchObjectConstant("items"))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        assertThatThrownBy(client::fetchPatchConstant)
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        server.verify();
    }

    @Test
    void fetchHeroesRetriesServerErrorsThenReturnsProviderUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(properties(), builder, 2);

        for (int attempt = 0; attempt < 2; attempt++) {
            server.expect(requestTo("https://api.opendota.com/api/heroes"))
                    .andExpect(method(GET))
                    .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        }

        assertThatThrownBy(client::fetchHeroes)
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.PROVIDER_UNAVAILABLE));
        server.verify();
    }

    @Test
    void fetchMatchMapsNotFoundToClientExceptionWithoutRetry() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.MATCH_NOT_FOUND));
        server.verify();
    }

    @Test
    void fetchMatchMapsErrorPayloadToNotFound() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "error": "match not found"
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.MATCH_NOT_FOUND));
        server.verify();
    }

    @Test
    void fetchMatchRetriesRateLimitWithRetryAfterThenReturnsRateLimited() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        List<Duration> sleeps = new ArrayList<>();
        OpenDotaClient client = client(properties(), builder, 2, sleeps);

        for (int attempt = 0; attempt < 2; attempt++) {
            server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                    .andExpect(method(GET))
                    .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "2"));
        }

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.RATE_LIMITED));
        assertThat(sleeps).containsExactly(Duration.ofSeconds(2));
        server.verify();
    }

    @Test
    void longProviderRetryWindowIsReturnedToTheWorkerWithoutSleeping() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        List<Duration> sleeps = new ArrayList<>();
        OpenDotaClient client = client(properties(), builder, 3, sleeps);
        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "240"));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID)).isInstanceOfSatisfying(
                OpenDotaClientException.class, failure -> {
                    assertThat(failure.errorCode()).isEqualTo(OpenDotaErrorCode.RATE_LIMITED);
                    assertThat(failure.retryAfter()).isEqualTo(Duration.ofMinutes(4));
                });
        assertThat(sleeps).isEmpty();
        server.verify();
    }

    @Test
    void matchPayloadMustBelongToTheRequestedGame() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(properties(), builder, 2, new ArrayList<>());
        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andRespond(withSuccess("{\"match_id\":" + (MATCH_ID + 1) + ",\"players\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID)).isInstanceOfSatisfying(
                OpenDotaClientException.class, failure -> assertThat(failure.errorCode())
                        .isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        server.verify();
    }

    @Test
    void fetchMatchRetriesServerErrorsThenReturnsProviderUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        for (int attempt = 0; attempt < 3; attempt++) {
            server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                    .andExpect(method(GET))
                    .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        }

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.PROVIDER_UNAVAILABLE));
        server.verify();
    }

    @Test
    void fetchMatchMapsTimeoutToProviderTimeout() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(properties(), builder, 1);

        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.PROVIDER_TIMEOUT));
        server.verify();
    }

    @Test
    void fetchMatchMapsInvalidJsonToInvalidProviderResponse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenDotaClient client = client(builder);

        server.expect(requestTo("https://api.opendota.com/api/matches/" + MATCH_ID))
                .andExpect(method(GET))
                .andRespond(withSuccess("not-json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchMatch(MATCH_ID))
                .isInstanceOfSatisfying(OpenDotaClientException.class, exception ->
                        assertThat(exception.errorCode()).isEqualTo(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE));
        server.verify();
    }

    private static OpenDotaClient client(RestClient.Builder builder) {
        return client(properties(), builder, 3);
    }

    private static OpenDotaClient client(OpenDotaProperties properties, RestClient.Builder builder, int maxAttempts) {
        return client(properties, builder, maxAttempts, new ArrayList<>());
    }

    private static OpenDotaClient client(
            OpenDotaProperties properties,
            RestClient.Builder builder,
            int maxAttempts,
            List<Duration> sleeps
    ) {
        return new OpenDotaClient(
                properties,
                integrationProperties(maxAttempts),
                builder,
                duration -> sleeps.add(duration));
    }

    private static OpenDotaProperties properties() {
        return new OpenDotaProperties("https://api.opendota.com/api", "");
    }

    private static IntegrationHttpProperties integrationProperties(int maxAttempts) {
        return new IntegrationHttpProperties(
                null,
                new IntegrationHttpProperties.Client(
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5),
                        new IntegrationHttpProperties.Retry(maxAttempts, Duration.ZERO)));
    }
}
