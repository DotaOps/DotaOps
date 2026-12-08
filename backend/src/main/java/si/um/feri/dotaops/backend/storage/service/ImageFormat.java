package si.um.feri.dotaops.backend.storage.service;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** The image formats an upload may have, with the bytes every file of the format starts with. */
public enum ImageFormat {

    PNG("image/png", "png"),
    JPEG("image/jpeg", "jpg"),
    WEBP("image/webp", "webp");

    /** Enough bytes to recognise every format: RIFF header plus the WEBP tag. */
    public static final int SIGNATURE_BYTES = 12;

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private final String contentType;
    private final String extension;

    ImageFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }

    public static Optional<ImageFormat> fromContentType(String contentType) {
        if (contentType == null) {
            return Optional.empty();
        }
        String normalized = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(format -> format.contentType.equals(normalized)).findFirst();
    }

    public static Optional<ImageFormat> fromExtension(String extension) {
        String normalized = extension.trim().toLowerCase(Locale.ROOT);
        if ("jpeg".equals(normalized)) {
            return Optional.of(JPEG);
        }
        return Arrays.stream(values()).filter(format -> format.extension.equals(normalized)).findFirst();
    }

    /** Whether the file's first bytes are this format's signature. */
    public boolean matchesSignature(byte[] head) {
        if (head == null) {
            return false;
        }
        return switch (this) {
            case PNG -> startsWith(head, PNG_SIGNATURE);
            case JPEG -> startsWith(head, JPEG_SIGNATURE);
            case WEBP -> head.length >= SIGNATURE_BYTES
                    && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                    && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
        };
    }

    private static boolean startsWith(byte[] head, byte[] signature) {
        if (head.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (head[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }
}
