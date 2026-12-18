package si.um.feri.dotaops.backend.opendota.service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaHeroResponse;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaMatchSummary;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaPlayerProfile;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawPlayerResponse;
import si.um.feri.dotaops.backend.opendota.domain.PlayerMatchHistory;

@Component
public class OpenDotaClient {
    private static final Duration MAX_INLINE_RETRY_DELAY = Duration.ofSeconds(5);
    private static final Duration MAX_RETRY_AFTER = Duration.ofDays(1);

    private static final Logger LOGGER = LoggerFactory.getLogger(OpenDotaClient.class);

    private final OpenDotaProperties properties;
    private final IntegrationHttpProperties.Retry retry;
    private final RestClient restClient;
    private final RetrySleeper retrySleeper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public OpenDotaClient(
            OpenDotaProperties properties,
            IntegrationHttpProperties integrationHttpProperties,
            @Qualifier("openDotaRestClientBuilder") RestClient.Builder restClientBuilder
    ) {
        this(properties, integrationHttpProperties, restClientBuilder, duration -> Thread.sleep(duration.toMillis()));
    }

    OpenDotaClient(
            OpenDotaProperties properties,
            IntegrationHttpProperties integrationHttpProperties,
            RestClient.Builder restClientBuilder,
            RetrySleeper retrySleeper
    ) {
        this.properties = properties;
        this.retry = integrationHttpProperties.opendota().retry();
        this.restClient = restClientBuilder.build();
        this.retrySleeper = retrySleeper;
    }

    public Optional<OpenDotaPlayerProfile> fetchPlayer(long accountId) {
        try {
            String body = restClient.get()
                    .uri(uri("/players/{accountId}", accountId))
                    .retrieve()
                    .body(String.class);
            JsonNode profile = objectMapper.readTree(body).path("profile");
            if (profile.isMissingNode() || profile.isNull()) {
                return Optional.empty();
            }

            return Optional.of(new OpenDotaPlayerProfile(
                    profile.path("account_id").asLong(accountId),
                    blankToNull(profile.path("personaname").asText(null)),
                    blankToNull(profile.path("avatarfull").asText(null)),
                    blankToNull(profile.path("profileurl").asText(null))));
        } catch (RestClientException exception) {
            LOGGER.warn("OpenDota player fetch failed for account {}.", accountId);
            return Optional.empty();
        } catch (Exception exception) {
            LOGGER.warn("OpenDota player payload could not be parsed for account {}.", accountId);
            return Optional.empty();
        }
    }

    public OpenDotaRawMatchResponse fetchMatch(long matchId) {
        if (matchId <= 0) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.MATCH_NOT_FOUND,
                    "OpenDota match id must be positive.");
        }

        return parseMatch(matchId, fetchMatchBodyWithRetry(matchId));
    }

    /**
     * Parses an OpenDota {@code /matches/{id}} body. Shared by live fetches and the replay cache, so a
     * cached payload goes through exactly the same validation as a fresh one.
     */
    public OpenDotaRawMatchResponse parseMatch(long matchId, String body) {
        try {
            JsonNode match = objectMapper.readTree(body);
            if (!match.isObject()) {
                throw invalidResponse(matchId, "OpenDota match response must be a JSON object.");
            }

            if (match.hasNonNull("error")) {
                throw new OpenDotaClientException(
                        OpenDotaErrorCode.MATCH_NOT_FOUND,
                        "OpenDota match was not found.");
            }

            JsonNode matchIdValue = match.path("match_id");
            Long providerMatchId = matchIdValue.isIntegralNumber() && matchIdValue.canConvertToLong()
                    ? Long.valueOf(matchIdValue.longValue())
                    : matchIdValue.isTextual() ? Long.valueOf(matchIdValue.textValue()) : null;
            if (providerMatchId == null || providerMatchId != matchId) {
                throw invalidResponse(matchId, "OpenDota returned a different or missing match id.");
            }

            return rawMatch(match);
        } catch (Exception exception) {
            if (exception instanceof OpenDotaClientException clientException) {
                throw clientException;
            }

            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota match response could not be parsed.",
                    exception);
        }
    }

    public List<OpenDotaHeroResponse> fetchHeroes() {
        return parseHeroes(fetchBodyWithRetry(uri("/heroes")));
    }

    /**
     * Fetches an OpenDota constants body that is a JSON object ({@code items}, {@code item_ids}, {@code abilities},
     * {@code ability_ids}). Only the shape is checked here; {@link CatalogSyncService} validates the entries.
     */
    public JsonNode fetchObjectConstant(String name) {
        JsonNode constant = fetchConstant(name);
        if (!constant.isObject()) {
            throw invalidResponse("OpenDota constants/%s response must be a JSON object.".formatted(name));
        }
        return constant;
    }

    /** Fetches OpenDota's patch list ({@code /constants/patch}), a JSON array. */
    public JsonNode fetchPatchConstant() {
        JsonNode constant = fetchConstant("patch");
        if (!constant.isArray()) {
            throw invalidResponse("OpenDota constants/patch response must be a JSON array.");
        }
        return constant;
    }

    private JsonNode fetchConstant(String name) {
        String body = fetchBodyWithRetry(uri("/constants/" + name));
        try {
            JsonNode constant = body == null ? null : objectMapper.readTree(body);
            if (constant == null) {
                throw invalidResponse("OpenDota constants/%s response was empty.".formatted(name));
            }
            return constant;
        } catch (OpenDotaClientException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota constants/%s response could not be parsed.".formatted(name),
                    exception);
        }
    }

    /** Parses an OpenDota {@code /heroes} body, fetched live or read from the replay cache. */
    public List<OpenDotaHeroResponse> parseHeroes(String body) {
        try {
            JsonNode heroes = objectMapper.readTree(body);
            if (!heroes.isArray()) {
                throw invalidResponse("OpenDota heroes response must be a JSON array.");
            }

            List<OpenDotaHeroResponse> result = new ArrayList<>();
            for (JsonNode hero : heroes) {
                OpenDotaHeroResponse response = objectMapper.treeToValue(hero, OpenDotaHeroResponse.class);
                if (response.id() == null || !StringUtils.hasText(response.name())
                        || !StringUtils.hasText(response.localizedName())) {
                    throw invalidResponse("OpenDota heroes response contained an invalid hero.");
                }

                result.add(response);
            }

            return result;
        } catch (Exception exception) {
            if (exception instanceof OpenDotaClientException clientException) {
                throw clientException;
            }

            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota heroes response could not be parsed.",
                    exception);
        }
    }

    public List<OpenDotaMatchSummary> fetchRecentMatches(long accountId, int limit) {
        try {
            UriComponentsBuilder builder = uriBuilder("/players/{accountId}/matches");
            if (limit > 0) {
                builder.queryParam("limit", limit);
            }

            String body = restClient.get()
                    .uri(builder.build(accountId))
                    .retrieve()
                    .body(String.class);
            JsonNode matches = objectMapper.readTree(body);
            if (!matches.isArray()) {
                return List.of();
            }

            List<OpenDotaMatchSummary> result = new ArrayList<>();
            matches.forEach(match -> {
                if (match.hasNonNull("match_id")) {
                    result.add(new OpenDotaMatchSummary(
                            match.path("match_id").asLong(),
                            nullableLong(match, "start_time"),
                            nullableInt(match, "hero_id"),
                            nullableInt(match, "player_slot"),
                            nullableBoolean(match, "radiant_win")));
                }
            });
            return result;
        } catch (RestClientException exception) {
            LOGGER.warn("OpenDota recent matches fetch failed for account {}.", accountId);
            return List.of();
        } catch (Exception exception) {
            LOGGER.warn("OpenDota recent matches payload could not be parsed for account {}.", accountId);
            return List.of();
        }
    }

    /**
     * The matches endpoint returns the full public history when no limit is supplied. OpenDota always includes
     * match_id, player_slot and radiant_win. Project the rest explicitly, including non-standard modes.
     */
    public PlayerMatchHistory fetchPlayerHistory(long accountId) {
        String body = fetchBodyWithRetry(uriBuilder("/players/{accountId}/matches")
                .queryParam("significant", 0)
                .queryParam("project", "start_time", "duration", "hero_id", "kills", "deaths", "assists",
                        "gold_per_min", "xp_per_min", "last_hits", "denies", "net_worth",
                        "hero_damage", "tower_damage", "hero_healing", "level")
                .build(accountId));
        try {
            JsonNode matches = objectMapper.readTree(body);
            if (matches == null || !matches.isArray()) {
                throw new OpenDotaClientException(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                        "OpenDota match history must be a JSON array.");
            }
            var games = new LinkedHashMap<Long, PlayerMatchHistory.Game>();
            int skipped = 0;
            for (JsonNode match : matches) {
                PlayerMatchHistory.Game game = historyGame(match);
                if (game == null) {
                    skipped++;
                } else {
                    games.putIfAbsent(game.matchId(), game);
                }
            }
            return new PlayerMatchHistory(List.copyOf(games.values()), skipped);
        } catch (java.io.IOException | IllegalArgumentException exception) {
            throw new OpenDotaClientException(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota match history could not be parsed.", exception);
        }
    }

    private static PlayerMatchHistory.Game historyGame(JsonNode row) {
        JsonNode id = row.path("match_id");
        Integer slot = stat(row, "player_slot");
        Integer kills = stat(row, "kills");
        Integer deaths = stat(row, "deaths");
        Integer assists = stat(row, "assists");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0
                || slot == null || slot > 255 || !row.path("radiant_win").isBoolean()
                || kills == null || deaths == null || assists == null) {
            return null;
        }
        boolean radiant = slot < 128;
        JsonNode time = row.path("start_time");
        Long playedAt = time.isIntegralNumber() && time.canConvertToLong() && time.longValue() > 0
                && time.longValue() <= 4_294_967_295L ? time.longValue() : null;
        return new PlayerMatchHistory.Game(
                id.longValue(), playedAt, stat(row, "hero_id"), radiant, radiant == row.path("radiant_win").booleanValue(),
                kills, deaths, assists, stat(row, "gold_per_min"), stat(row, "xp_per_min"), stat(row, "last_hits"),
                stat(row, "denies"), stat(row, "net_worth"), stat(row, "hero_damage"), stat(row, "tower_damage"),
                stat(row, "hero_healing"), stat(row, "level"), stat(row, "duration"));
    }

    private static Integer stat(JsonNode row, String name) {
        JsonNode value = row.path(name);
        return value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= 0 ? value.intValue() : null;
    }

    /**
     * The account's most recent match ids, newest first (plan section 3.2). Unlike {@link #fetchRecentMatches}, a
     * provider failure is reported as an {@link OpenDotaClientException} instead of an empty list, so "no public
     * matches" and "OpenDota is down" stay distinguishable.
     */
    public List<Long> fetchRecentMatchIds(long accountId, int limit) {
        if (accountId <= 0 || limit < 1) {
            return List.of();
        }

        String body = fetchBodyWithRetry(uriBuilder("/players/{accountId}/matches")
                .queryParam("limit", limit)
                .build(accountId));
        try {
            JsonNode matches = objectMapper.readTree(body);
            if (!matches.isArray()) {
                throw new OpenDotaClientException(
                        OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                        "OpenDota recent matches response must be a JSON array.");
            }

            List<Long> ids = new ArrayList<>();
            matches.forEach(match -> {
                JsonNode id = match.path("match_id");
                if (id.isIntegralNumber() && id.asLong() > 0 && !ids.contains(id.asLong())) {
                    ids.add(id.asLong());
                }
            });
            return ids.size() > limit ? ids.subList(0, limit) : ids;
        } catch (OpenDotaClientException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota recent matches response could not be parsed.",
                    exception);
        }
    }

    /**
     * Asks OpenDota to parse a game's replay ({@code POST /request/{matchId}}). Parsing runs on OpenDota's side and
     * takes minutes; the caller fetches the game again later. Valve keeps replays only for a limited time, so a
     * request for an old game may never produce a parsed payload.
     */
    public void requestParse(long matchId) {
        if (matchId <= 0) {
            throw new OpenDotaClientException(OpenDotaErrorCode.MATCH_NOT_FOUND, "OpenDota match id must be positive.");
        }

        try {
            restClient.post()
                    .uri(uri("/request/{matchId}", matchId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            throw mapResponseException(exception);
        } catch (ResourceAccessException exception) {
            OpenDotaErrorCode errorCode = timeout(exception)
                    ? OpenDotaErrorCode.PROVIDER_TIMEOUT
                    : OpenDotaErrorCode.PROVIDER_UNAVAILABLE;
            throw new OpenDotaClientException(errorCode, messageFor(errorCode), exception);
        } catch (RestClientException exception) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.PROVIDER_UNAVAILABLE,
                    messageFor(OpenDotaErrorCode.PROVIDER_UNAVAILABLE),
                    exception);
        }
    }

    private String fetchMatchBodyWithRetry(long matchId) {
        return fetchBodyWithRetry(uri("/matches/{matchId}", matchId));
    }

    private String fetchBodyWithRetry(URI uri) {
        int maxAttempts = retry.maxAttempts();

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return restClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(String.class);
            } catch (RestClientResponseException exception) {
                OpenDotaClientException clientException = mapResponseException(exception);
                Duration delay = clientException.retryAfter().isZero() ? retry.backoff() : clientException.retryAfter();
                if (!clientException.errorCode().retryable() || attempt == maxAttempts
                        || delay.compareTo(MAX_INLINE_RETRY_DELAY) > 0) {
                    throw clientException;
                }

                sleepBeforeRetry(delay);
            } catch (ResourceAccessException exception) {
                OpenDotaErrorCode errorCode = timeout(exception)
                        ? OpenDotaErrorCode.PROVIDER_TIMEOUT
                        : OpenDotaErrorCode.PROVIDER_UNAVAILABLE;
                OpenDotaClientException clientException = new OpenDotaClientException(
                        errorCode,
                        messageFor(errorCode),
                        exception);
                if (attempt == maxAttempts || retry.backoff().compareTo(MAX_INLINE_RETRY_DELAY) > 0) {
                    throw clientException;
                }

                sleepBeforeRetry(retry.backoff());
            } catch (RestClientException exception) {
                OpenDotaClientException clientException = new OpenDotaClientException(
                        OpenDotaErrorCode.PROVIDER_UNAVAILABLE,
                        messageFor(OpenDotaErrorCode.PROVIDER_UNAVAILABLE),
                        exception);
                if (attempt == maxAttempts || retry.backoff().compareTo(MAX_INLINE_RETRY_DELAY) > 0) {
                    throw clientException;
                }

                sleepBeforeRetry(retry.backoff());
            }
        }

        throw new OpenDotaClientException(
                OpenDotaErrorCode.PROVIDER_UNAVAILABLE,
                messageFor(OpenDotaErrorCode.PROVIDER_UNAVAILABLE));
    }

    private OpenDotaClientException mapResponseException(RestClientResponseException exception) {
        if (exception instanceof HttpClientErrorException.NotFound
                || exception.getStatusCode() == HttpStatus.NOT_FOUND) {
            return new OpenDotaClientException(
                    OpenDotaErrorCode.MATCH_NOT_FOUND,
                    "OpenDota match was not found.",
                    exception);
        }

        if (exception instanceof HttpClientErrorException.TooManyRequests
                || exception.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
            return new OpenDotaClientException(
                    OpenDotaErrorCode.RATE_LIMITED,
                    "OpenDota rate limit exceeded.",
                    exception,
                    boundedRetryAfter(exception));
        }

        if (exception instanceof HttpServerErrorException || exception.getStatusCode().is5xxServerError()) {
            return new OpenDotaClientException(
                    OpenDotaErrorCode.PROVIDER_UNAVAILABLE,
                    messageFor(OpenDotaErrorCode.PROVIDER_UNAVAILABLE),
                    exception,
                    boundedRetryAfter(exception));
        }

        return new OpenDotaClientException(
                OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                "OpenDota rejected the request.",
                exception);
    }

    private Duration boundedRetryAfter(RestClientResponseException exception) {
        Duration delay = retryAfter(exception).orElse(Duration.ZERO);
        return delay.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : delay;
    }

    private Optional<Duration> retryAfter(RestClientResponseException exception) {
        String value = exception.getResponseHeaders() == null
                ? null
                : exception.getResponseHeaders().getFirst("Retry-After");
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }

        String normalized = value.trim();
        try {
            long seconds = Long.parseLong(normalized);
            return Optional.of(Duration.ofSeconds(Math.max(0, seconds)));
        } catch (NumberFormatException ignored) {
            try {
                Instant retryAt = ZonedDateTime
                        .parse(normalized, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant();
                Duration delay = Duration.between(Instant.now(), retryAt);
                return Optional.of(delay.isNegative() ? Duration.ZERO : delay);
            } catch (DateTimeParseException ignoredDate) {
                return Optional.empty();
            }
        }
    }

    private void sleepBeforeRetry(Duration delay) {
        try {
            retrySleeper.sleep(delay);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.PROVIDER_TIMEOUT,
                    "OpenDota request retry was interrupted.",
                    exception);
        }
    }

    private OpenDotaRawMatchResponse rawMatch(JsonNode match) throws Exception {
        List<OpenDotaRawPlayerResponse> players = new ArrayList<>();
        JsonNode rawPlayers = match.path("players");
        if (rawPlayers.isArray()) {
            rawPlayers.forEach(player -> {
                try {
                    players.add(objectMapper.treeToValue(player, OpenDotaRawPlayerResponse.class)
                            .withRawPayload(player));
                } catch (Exception exception) {
                    throw new IllegalArgumentException("OpenDota player response could not be parsed.", exception);
                }
            });
        }

        return new OpenDotaRawMatchResponse(
                nullableLong(match, "match_id"),
                nullableInt(match, "duration"),
                nullableLong(match, "start_time"),
                nullableBoolean(match, "radiant_win"),
                nullableInt(match, "game_mode"),
                nullableInt(match, "lobby_type"),
                nullableInt(match, "radiant_score"),
                nullableInt(match, "dire_score"),
                positiveId(nullableLong(match, "radiant_team_id")),
                positiveId(nullableLong(match, "dire_team_id")),
                players,
                match);
    }

    private static Long positiveId(Long value) {
        return value != null && value > 0 ? value : null;
    }

    private OpenDotaClientException invalidResponse(long matchId, String message) {
        LOGGER.warn("Invalid OpenDota match response for match {}.", matchId);
        return new OpenDotaClientException(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE, message);
    }

    private OpenDotaClientException invalidResponse(String message) {
        LOGGER.warn("Invalid OpenDota response.");
        return new OpenDotaClientException(OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE, message);
    }

    private boolean timeout(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof java.net.SocketTimeoutException
                    || current instanceof java.net.http.HttpTimeoutException) {
                return true;
            }
            current = current.getCause();
        }

        return false;
    }

    private String messageFor(OpenDotaErrorCode errorCode) {
        return switch (errorCode) {
            case PROVIDER_TIMEOUT -> "OpenDota request timed out.";
            case PROVIDER_UNAVAILABLE -> "OpenDota provider is unavailable.";
            case RATE_LIMITED -> "OpenDota rate limit exceeded.";
            case MATCH_NOT_FOUND -> "OpenDota match was not found.";
            case INVALID_PROVIDER_RESPONSE -> "OpenDota response was invalid.";
            case SIDE_RESOLUTION_FAILED -> "Could not tell which team played Radiant.";
            case SIDE_CONFLICT -> "The game's teams do not match the linked match.";
            case PROCESSING_ABANDONED -> "Processing stopped responding too many times.";
        };
    }

    private URI uri(String path, long accountId) {
        return uriBuilder(path)
                .build(accountId);
    }

    private URI uri(String path) {
        return uriBuilder(path).build().toUri();
    }

    private UriComponentsBuilder uriBuilder(String path) {
        UriComponentsBuilder builder = UriComponentsBuilder
                .fromUriString(properties.baseUrl())
                .path(path);
        if (StringUtils.hasText(properties.apiKey())) {
            builder.queryParam("api_key", properties.apiKey());
        }

        return builder;
    }

    private static Long nullableLong(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).asLong() : null;
    }

    private static Integer nullableInt(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).asInt() : null;
    }

    private static Boolean nullableBoolean(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).asBoolean() : null;
    }

    private static String blankToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }

        return value.trim();
    }

    @FunctionalInterface
    interface RetrySleeper {

        void sleep(Duration duration) throws InterruptedException;
    }
}
