package si.um.feri.dotaops.backend.notification.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The OAuth {@code state} of a Discord link (#176): the profile that started it, when it expires and a random part,
 * signed with a key derived from the OAuth client secret. Nothing is stored.
 *
 * <p>The link is completed by a signed-in request, and the state must name that caller's profile. A link someone else
 * started therefore cannot be finished in this user's session, which is what the state is for. A used state cannot be
 * replayed to any effect: Discord accepts each code once.
 */
final class DiscordLinkState {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String KEY_CONTEXT = "dotaops:discord-link-state:";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecretKeySpec key;
    private final SecureRandom random;

    DiscordLinkState(String clientSecret, SecureRandom random) {
        try {
            byte[] derived = MessageDigest.getInstance("SHA-256")
                    .digest((KEY_CONTEXT + clientSecret).getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(derived, ALGORITHM);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("The Discord link state key could not be derived.", exception);
        }
        this.random = random;
    }

    String issue(UUID profileId, Instant expiresAt) {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String payload = ENCODER.encodeToString(
                (profileId + ":" + expiresAt.getEpochSecond() + ":" + ENCODER.encodeToString(nonce))
                        .getBytes(StandardCharsets.UTF_8));
        return payload + "." + ENCODER.encodeToString(sign(payload));
    }

    /** True when the state was issued here for this profile and has not expired. */
    boolean valid(String state, UUID profileId, Instant now) {
        if (state == null) {
            return false;
        }
        String[] parts = state.split("\\.", -1);
        if (parts.length != 2) {
            return false;
        }
        try {
            if (!MessageDigest.isEqual(sign(parts[0]), DECODER.decode(parts[1]))) {
                return false;
            }
            String[] fields = new String(DECODER.decode(parts[0]), StandardCharsets.UTF_8).split(":", -1);
            return fields.length == 3
                    && profileId.toString().equals(fields[0])
                    && now.getEpochSecond() < Long.parseLong(fields[1]);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private byte[] sign(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("The Discord link state could not be signed.", exception);
        }
    }
}
