package si.um.feri.dotaops.backend.storage.service;

import java.time.OffsetDateTime;

/** What Supabase Storage reports about an uploaded object. */
public record StoredObjectInfo(
        long sizeBytes,
        String contentType,
        OffsetDateTime createdAt
) {
}
