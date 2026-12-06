package si.um.feri.dotaops.backend.common.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.common.error.RateLimitExceededException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestRateLimiterTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-12T00:00:00Z"), ZoneOffset.UTC);
    private static final UUID PROFILE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private final RequestRateLimiter rateLimiter = new RequestRateLimiter(CLOCK);

    @Test
    void rejectsMatchImportAfterPerUserLimit() {
        for (int i = 0; i < 10; i++) {
            rateLimiter.checkMatchImport(PROFILE_ID, "198.51.100.10");
        }

        assertThatThrownBy(() -> rateLimiter.checkMatchImport(PROFILE_ID, "198.51.100.10"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("Too many match import requests for this user. Try again later.");
    }

    @Test
    void rejectsMatchImportAfterPerIpLimit() {
        for (int i = 0; i < 30; i++) {
            rateLimiter.checkMatchImport(UUID.randomUUID(), "198.51.100.20");
        }

        assertThatThrownBy(() -> rateLimiter.checkMatchImport(UUID.randomUUID(), "198.51.100.20"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("Too many match import requests from this IP address. Try again later.");
    }

    @Test
    void rejectsSteamLoginAfterPerIpLimit() {
        for (int i = 0; i < 20; i++) {
            rateLimiter.checkSteamLogin("198.51.100.30");
        }

        assertThatThrownBy(() -> rateLimiter.checkSteamLogin("198.51.100.30"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("Too many Steam login attempts from this IP address. Try again later.");
    }

    @Test
    void rejectsPublicReadsAfterPerIpLimitAndCountsEachAddressApart() {
        for (int i = 0; i < 5; i++) {
            rateLimiter.checkPublicRead("198.51.100.40", 5);
        }

        assertThatThrownBy(() -> rateLimiter.checkPublicRead("198.51.100.40", 5))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("Too many requests from this IP address. Try again in a minute.");
        assertThatCode(() -> rateLimiter.checkPublicRead("198.51.100.41", 5)).doesNotThrowAnyException();
    }

    @Test
    void publicReadLimitStartsAgainInTheNextMinute() {
        MutableClock clock = new MutableClock(Instant.parse("2026-05-12T00:00:10Z"));
        RequestRateLimiter limiter = new RequestRateLimiter(clock);
        for (int i = 0; i < 2; i++) {
            limiter.checkPublicRead("198.51.100.50", 2);
        }
        assertThatThrownBy(() -> limiter.checkPublicRead("198.51.100.50", 2))
                .isInstanceOf(RateLimitExceededException.class);

        clock.instant = Instant.parse("2026-05-12T00:01:00Z");

        assertThatCode(() -> limiter.checkPublicRead("198.51.100.50", 2)).doesNotThrowAnyException();
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
