package si.um.feri.dotaops.backend.replay;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayCommandTest {

    @Test
    void readsTheHostOfAPostgresJdbcUrl() {
        assertThat(ReplayCommand.databaseHost("jdbc:postgresql://127.0.0.1:54322/postgres")).isEqualTo("127.0.0.1");
        assertThat(ReplayCommand.databaseHost("jdbc:postgresql://LocalHost:5432/postgres?sslmode=disable"))
                .isEqualTo("localhost");
        assertThat(ReplayCommand.databaseHost("jdbc:postgresql://aws-0-eu-central-1.pooler.supabase.com:6543/postgres"))
                .isEqualTo("aws-0-eu-central-1.pooler.supabase.com");
    }

    @Test
    void unreadableUrlHasNoHostSoItIsNeverTreatedAsLocal() {
        assertThat(ReplayCommand.databaseHost(null)).isEmpty();
        assertThat(ReplayCommand.databaseHost("postgresql://127.0.0.1/postgres")).isEmpty();
        assertThat(ReplayCommand.databaseHost("jdbc:postgresql://bad host/postgres")).isEmpty();
    }
}
