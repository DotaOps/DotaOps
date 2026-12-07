package si.um.feri.dotaops.backend.common.audit;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;

/** The backend has no JPA entities; every transaction is a JDBC transaction that carries the audit actor (#155). */
@Configuration(proxyBeanMethods = false)
public class AuditTransactionConfig {

    @Bean
    @Primary
    PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new AuditingTransactionManager(dataSource);
    }
}
