package si.um.feri.dotaops.backend.analytics.domain;

/**
 * Server-derived visibility of an analytics dataset (analytics contract section 13).
 * A client never supplies or widens it.
 */
public enum AnalyticsVisibility {
    SELF,
    TEAM_MEMBER,
    MANAGED_TOURNAMENT,
    PUBLIC,
    ADMIN
}
