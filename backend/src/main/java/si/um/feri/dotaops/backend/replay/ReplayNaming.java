package si.um.feri.dotaops.backend.replay;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Deterministic ids and names for replayed rows. The same manifest always yields the same ids, which makes the replay
 * idempotent and lets a reset find exactly the replayed rows. Names are fitted to the schema's constraints with a
 * deterministic suffix (plan section 4, "Replay command").
 */
public final class ReplayNaming {

    static final int NICKNAME_MIN = 2;
    static final int NICKNAME_MAX = 40;
    static final int TEAM_NAME_MIN = 2;
    static final int TEAM_NAME_MAX = 80;
    private static final int SLUG_MAX = 80;

    private ReplayNaming() {
    }

    /** A name-based (version 3) UUID for a replay key such as {@code team:7119388}. */
    public static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("dotaops-replay:" + key).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Nicknames to try in order: the handle itself when it fits 2 to 40 characters, then the handle shortened and
     * suffixed with the account id, which is unique per player.
     */
    public static List<String> nicknameCandidates(String handle, long accountId) {
        String cleaned = clean(handle);
        List<String> candidates = new ArrayList<>();
        int length = cleaned.codePointCount(0, cleaned.length());
        if (length >= NICKNAME_MIN && length <= NICKNAME_MAX) {
            candidates.add(cleaned);
        }

        String suffix = "-" + accountId;
        String base = cleaned.isEmpty() ? "player" : truncate(cleaned, NICKNAME_MAX - suffix.length());
        candidates.add(base + suffix);
        return candidates;
    }

    /** Team names to try in order: the OpenDota name fitted to 2 to 80 characters, then with the team id appended. */
    public static List<String> teamNameCandidates(String name, long opendotaTeamId) {
        String cleaned = clean(name);
        if (cleaned.codePointCount(0, cleaned.length()) < TEAM_NAME_MIN) {
            cleaned = "Team " + (cleaned.isEmpty() ? opendotaTeamId : cleaned);
        }

        String suffix = " (" + opendotaTeamId + ")";
        return List.of(
                truncate(cleaned, TEAM_NAME_MAX),
                truncate(cleaned, TEAM_NAME_MAX - suffix.length()) + suffix);
    }

    /** Slugs to try in order: the slug of the name, then with the given fallback key appended. */
    public static List<String> slugCandidates(String name, String fallback) {
        String slug = slugify(name);
        if (slug.isEmpty()) {
            return List.of(fallback);
        }

        String withKey = truncateSlug(slug, SLUG_MAX - fallback.length() - 1) + "-" + fallback;
        return List.of(slug, withKey);
    }

    /** Lower-case ASCII kebab-case matching {@code ^[a-z0-9]+(?:-[a-z0-9]+)*$}, or empty when nothing is left. */
    public static String slugify(String text) {
        String ascii = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        String slug = ascii.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return truncateSlug(slug, SLUG_MAX);
    }

    private static String truncateSlug(String slug, int max) {
        return slug.length() <= max ? slug : slug.substring(0, max).replaceAll("-+$", "");
    }

    private static String clean(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ");
    }

    private static String truncate(String text, int maxCodePoints) {
        if (text.codePointCount(0, text.length()) <= maxCodePoints) {
            return text;
        }

        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints)).strip();
    }
}
