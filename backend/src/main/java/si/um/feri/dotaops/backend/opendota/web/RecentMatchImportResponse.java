package si.um.feri.dotaops.backend.opendota.web;

/**
 * Result of "Import my recent matches".
 *
 * @param found           public games OpenDota listed for the player (0 when match data is private or there are none)
 * @param queued          new imports queued
 * @param requeued        failed imports queued again
 * @param alreadyImported games already imported or on their way
 */
public record RecentMatchImportResponse(
        int found,
        int queued,
        int requeued,
        int alreadyImported
) {
}
