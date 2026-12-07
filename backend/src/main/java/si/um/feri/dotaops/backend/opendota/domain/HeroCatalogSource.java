package si.um.feri.dotaops.backend.opendota.domain;

/** Where a hero sync read its list from; stored in {@code heroes.source}. */
public enum HeroCatalogSource {

    /** The live OpenDota {@code /heroes} endpoint. */
    OPENDOTA("opendota"),

    /** The same list as stored in the replay raw cache ({@code heroes.json}). */
    OPENDOTA_CACHE("opendota_cache");

    private final String databaseValue;

    HeroCatalogSource(String databaseValue) {
        this.databaseValue = databaseValue;
    }

    public String databaseValue() {
        return databaseValue;
    }
}
