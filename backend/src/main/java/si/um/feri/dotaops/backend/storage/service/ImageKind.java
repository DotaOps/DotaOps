package si.um.feri.dotaops.backend.storage.service;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;

/**
 * The images users upload through signed URLs (41, #180). Every kind has the same lifecycle: upload URL, upload,
 * server-side confirm, cleanup of objects nothing references. See {@code docs/reference/backend-storage-upload-api.md}.
 */
public enum ImageKind {

    AVATAR("Avatar", "profiles", "avatar", 2L * 1024L * 1024L),
    TEAM_LOGO("Team logo", "teams", "logo", 2L * 1024L * 1024L),
    TEAM_BANNER("Team banner", "teams", "banner", 5L * 1024L * 1024L);

    private final String label;
    private final String prefix;
    private final String objectName;
    private final long maxBytes;

    ImageKind(String label, String prefix, String objectName, long maxBytes) {
        this.label = label;
        this.prefix = prefix;
        this.objectName = objectName;
        this.maxBytes = maxBytes;
    }

    public String label() {
        return label;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public String bucket(SupabaseStorageProperties properties) {
        return this == AVATAR ? properties.avatarsBucket() : properties.teamAssetsBucket();
    }

    /** A new, unique object path: {@code <prefix>/<owner>/<name>-<uuid>.<ext>}. */
    public String newPath(UUID ownerId, ImageFormat format) {
        return "%s/%s/%s-%s.%s".formatted(prefix, ownerId, objectName, UUID.randomUUID(), format.extension());
    }

    /**
     * The path belongs to this owner and kind: the new unique name, or the fixed name of uploads before #180. The
     * database check constraints of V55 allow the same two forms.
     */
    public boolean ownsPath(UUID ownerId, String path) {
        return Pattern.matches(
                "^" + prefix + "/" + Pattern.quote(ownerId.toString()) + "/" + objectName
                        + "(-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})?\\.(png|jpg|jpeg|webp)$",
                path);
    }

    /** The format named by the path's extension. */
    public static Optional<ImageFormat> formatOfPath(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? Optional.empty() : ImageFormat.fromExtension(path.substring(dot + 1));
    }
}
