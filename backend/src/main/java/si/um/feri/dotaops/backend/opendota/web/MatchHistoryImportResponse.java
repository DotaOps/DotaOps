package si.um.feri.dotaops.backend.opendota.web;

/** Counts of unique usable games and entries without enough data to calculate personal stats. */
public record MatchHistoryImportResponse(int imported, int skipped) {
}
