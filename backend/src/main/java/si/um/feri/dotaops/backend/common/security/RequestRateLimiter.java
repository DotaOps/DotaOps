package si.um.feri.dotaops.backend.common.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.common.error.RateLimitExceededException;

@Component
public class RequestRateLimiter {

    private static final int MATCH_IMPORT_USER_LIMIT = 10;
    private static final int MATCH_IMPORT_IP_LIMIT = 30;
    private static final Duration MATCH_IMPORT_WINDOW = Duration.ofMinutes(1);
    private static final int RECENT_IMPORT_USER_LIMIT = 3;
    private static final Duration RECENT_IMPORT_WINDOW = Duration.ofMinutes(10);
    private static final int STEAM_LOGIN_IP_LIMIT = 20;
    private static final Duration STEAM_LOGIN_WINDOW = Duration.ofMinutes(5);
    private static final Duration PUBLIC_READ_WINDOW = Duration.ofMinutes(1);
    private static final int DISCORD_LINK_USER_LIMIT = 10;
    private static final Duration DISCORD_LINK_WINDOW = Duration.ofMinutes(10);
    private static final int CLIENT_ERROR_IP_LIMIT = 30;
    private static final Duration CLIENT_ERROR_WINDOW = Duration.ofMinutes(10);
    private static final int MAX_KEY_LENGTH = 300;

    private final Clock clock;
    private final RateLimitCounterStore store;

    @Autowired
    public RequestRateLimiter(RateLimitCounterStore store) {
        this(Clock.systemUTC(), store);
    }

    /** In-memory counters with a fixed clock, for unit tests. */
    RequestRateLimiter(Clock clock) {
        this(clock, new InMemoryRateLimitCounterStore());
    }

    RequestRateLimiter(Clock clock, RateLimitCounterStore store) {
        this.clock = clock;
        this.store = store;
    }

    public void checkMatchImport(UUID profileId, String clientIp) {
        check(
                "match-import:ip",
                clientIp,
                MATCH_IMPORT_IP_LIMIT,
                MATCH_IMPORT_WINDOW,
                "Too many match import requests from this IP address. Try again later.");
        check(
                "match-import:user",
                profileId.toString(),
                MATCH_IMPORT_USER_LIMIT,
                MATCH_IMPORT_WINDOW,
                "Too many match import requests for this user. Try again later.");
    }

    /** "Import my recent matches" costs up to 50 OpenDota requests, so it is allowed a few times per 10 minutes. */
    public void checkRecentMatchImport(UUID profileId, String clientIp) {
        check(
                "recent-import:ip",
                clientIp,
                MATCH_IMPORT_IP_LIMIT,
                MATCH_IMPORT_WINDOW,
                "Too many match import requests from this IP address. Try again later.");
        check(
                "recent-import:user",
                profileId.toString(),
                RECENT_IMPORT_USER_LIMIT,
                RECENT_IMPORT_WINDOW,
                "You recently imported your matches. Try again in a few minutes.");
    }

    public void checkSteamLogin(String clientIp) {
        check(
                "steam-login:ip",
                clientIp,
                STEAM_LOGIN_IP_LIMIT,
                STEAM_LOGIN_WINDOW,
                "Too many Steam login attempts from this IP address. Try again later.");
    }

    /** Starting or finishing a Discord link calls Discord's API, so one user may do it a few times per 10 minutes. */
    public void checkDiscordLink(UUID profileId) {
        check(
                "discord-link:user",
                profileId.toString(),
                DISCORD_LINK_USER_LIMIT,
                DISCORD_LINK_WINDOW,
                "Too many Discord link attempts. Try again in a few minutes.");
    }

    /** Frontend error reports (#184): a broken page in a loop must not flood the logs. */
    public void checkClientErrorReport(String clientIp) {
        check(
                "client-error:ip",
                clientIp,
                CLIENT_ERROR_IP_LIMIT,
                CLIENT_ERROR_WINDOW,
                "Too many error reports from this IP address. Try again later.");
    }

    /** Reads of the public, login-free API: at most {@code requestsPerMinute} per client IP address. */
    public void checkPublicRead(String clientIp, int requestsPerMinute) {
        check(
                "public-read:ip",
                clientIp,
                requestsPerMinute,
                PUBLIC_READ_WINDOW,
                "Too many requests from this IP address. Try again in a minute.");
    }

    private void check(String scope, String subject, int maxRequests, Duration window, String message) {
        long windowMillis = window.toMillis();
        Instant windowStart = Instant.ofEpochMilli(Math.floorDiv(clock.millis(), windowMillis) * windowMillis);
        String key = scope + ":" + normalizeSubject(subject);
        if (key.length() > MAX_KEY_LENGTH) {
            key = key.substring(0, MAX_KEY_LENGTH);
        }

        if (store.increment(key, windowStart, window) > maxRequests) {
            throw new RateLimitExceededException(message);
        }
    }

    private String normalizeSubject(String subject) {
        if (!StringUtils.hasText(subject)) {
            return "unknown";
        }

        return subject.trim().toLowerCase(Locale.ROOT);
    }
}
