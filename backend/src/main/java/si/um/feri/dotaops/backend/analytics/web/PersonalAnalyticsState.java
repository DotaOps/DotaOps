package si.um.feri.dotaops.backend.analytics.web;

/** The data state of a personal snapshot or form response (docs/reference/analytics-source-and-scope.md, section 16). */
public enum PersonalAnalyticsState {
    EMPTY,
    INSUFFICIENT_DATA,
    PARTIAL,
    OK
}
