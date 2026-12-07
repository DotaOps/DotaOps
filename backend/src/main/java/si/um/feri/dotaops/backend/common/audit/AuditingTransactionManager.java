package si.um.feri.dotaops.backend.common.audit;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * Sets the audit actor at the start of every database transaction (#155). The values are set with
 * {@code set_config(..., true)}, so they end with the transaction: a pooled connection never carries one request's
 * actor into the next. Transactions that join an outer one keep its actor. On a database other than Postgres (the H2
 * unit tests) nothing is set.
 */
public class AuditingTransactionManager extends JdbcTransactionManager {

    private static final String SET_ACTOR = """
            select set_config('request.jwt.claim.sub', ?, true),
                   set_config('request.dotaops.auth_user_id', ?, true),
                   set_config('request.dotaops.profile_id', ?, true),
                   set_config('request.dotaops.actor_role', ?, true),
                   set_config('request.dotaops.actor_origin', ?, true),
                   set_config('request.dotaops.actor_label', ?, true),
                   set_config('request.dotaops.correlation_id', ?, true)
            """;

    private volatile Boolean postgres;

    public AuditingTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected void prepareTransactionalConnection(Connection connection, TransactionDefinition definition)
            throws SQLException {
        super.prepareTransactionalConnection(connection, definition);
        if (!isPostgres(connection)) {
            return;
        }

        AuditActor actor = AuditContext.current().orElse(null);
        String correlationId = AuditContext.correlationId().orElse("");
        try (PreparedStatement statement = connection.prepareStatement(SET_ACTOR)) {
            statement.setString(1, actor == null ? "" : text(actor.authUserId()));
            statement.setString(2, actor == null ? "" : text(actor.authUserId()));
            statement.setString(3, actor == null ? "" : text(actor.profileId()));
            statement.setString(4, actor == null ? "" : nullToEmpty(actor.role()));
            statement.setString(5, actor == null ? "" : nullToEmpty(actor.origin()));
            statement.setString(6, actor == null ? "" : nullToEmpty(actor.label()));
            statement.setString(7, correlationId);
            statement.execute();
        }
    }

    private boolean isPostgres(Connection connection) throws SQLException {
        Boolean known = postgres;
        if (known == null) {
            known = connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres");
            postgres = known;
        }
        return known;
    }

    private static String text(UUID value) {
        return value == null ? "" : value.toString();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
