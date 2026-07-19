package com.svedentsov.qa.audit.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Duration;

import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;
import static io.r2dbc.postgresql.PostgresqlConnectionFactoryProvider.STATEMENT_TIMEOUT;

@Configuration(proxyBeanMethods = false)
@Conditional(AuditQueryDatabaseConfiguration.QueryDatabaseConfigured.class)
public class AuditQueryDatabaseConfiguration {

    @Bean
    AuditQueryDatabase auditQueryDatabase(
            @Value("${app.audit.query.database.url:}") String url,
            @Value("${app.audit.query.database.username:}") String username,
            @Value("${app.audit.query.database.password:}") String password,
            @Value("${app.audit.query.timeout:PT5S}") Duration statementTimeout
    ) {
        if (!hasText(url) || !hasText(username) || !hasText(password)) {
            throw new IllegalStateException(
                    "Dedicated Audit query URL, username and password must be configured together"
            );
        }
        if (statementTimeout == null || statementTimeout.isZero() || statementTimeout.isNegative()
                || statementTimeout.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalStateException("Audit query timeout must be between 1ms and 30s");
        }
        ConnectionFactoryOptions options = ConnectionFactoryOptions.parse(url).mutate()
                .option(USER, username.trim())
                .option(PASSWORD, password)
                .option(STATEMENT_TIMEOUT, statementTimeout)
                .build();
        ConnectionFactory connectionFactory = ConnectionFactories.get(options);
        return new AuditQueryDatabase(connectionFactory, DatabaseClient.create(connectionFactory));
    }

    @Bean
    AuditQueryRepository auditQueryRepository(AuditQueryDatabase database, ObjectMapper objectMapper) {
        return new PostgresAuditQueryRepository(database.databaseClient(), objectMapper);
    }

    /**
     * A wrapper avoids registering a second global ConnectionFactory/DatabaseClient by type,
     * which could make runtime writes accidentally use the read-only Audit principal.
     */
    record AuditQueryDatabase(ConnectionFactory connectionFactory, DatabaseClient databaseClient) {
    }

    static final class QueryDatabaseConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return hasText(context.getEnvironment().getProperty("app.audit.query.database.url"));
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
