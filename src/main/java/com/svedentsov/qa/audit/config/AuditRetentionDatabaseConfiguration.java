package com.svedentsov.qa.audit.config;

import com.svedentsov.qa.audit.application.AuditOperationsMetrics;
import com.svedentsov.qa.audit.application.AuditRetentionEventProjector;
import com.svedentsov.qa.audit.application.AuditRetentionService;
import com.svedentsov.qa.audit.infrastructure.AuditRetentionRepository;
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

import static io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;

@Configuration(proxyBeanMethods = false)
@Conditional(AuditRetentionDatabaseConfiguration.RetentionDatabaseConfigured.class)
public class AuditRetentionDatabaseConfiguration {

    @Bean
    AuditRetentionDatabase auditRetentionDatabase(
            @Value("${app.audit.retention.database.url:}") String url,
            @Value("${app.audit.retention.database.username:}") String username,
            @Value("${app.audit.retention.database.password:}") String password
    ) {
        if (!hasText(url) || !hasText(username) || !hasText(password)) {
            throw new IllegalStateException(
                    "Dedicated Audit retention URL, username and password must be configured together"
            );
        }
        if (!"qa_audit_retention_operator".equals(username.trim())) {
            throw new IllegalStateException(
                    "Audit retention commands require the dedicated qa_audit_retention_operator role"
            );
        }
        ConnectionFactoryOptions options = ConnectionFactoryOptions.parse(url).mutate()
                .option(USER, username.trim())
                .option(PASSWORD, password)
                .build();
        ConnectionFactory connectionFactory = ConnectionFactories.get(options);
        return new AuditRetentionDatabase(connectionFactory, DatabaseClient.create(connectionFactory));
    }

    @Bean
    AuditRetentionRepository auditRetentionRepository(AuditRetentionDatabase database) {
        return new AuditRetentionRepository(database.databaseClient());
    }

    @Bean
    AuditRetentionService auditRetentionService(
            AuditRetentionRepository repository,
            AuditRetentionEventProjector eventProjector,
            AuditOperationsMetrics metrics
    ) {
        return new AuditRetentionService(repository, eventProjector, metrics);
    }

    record AuditRetentionDatabase(ConnectionFactory connectionFactory, DatabaseClient databaseClient) {
    }

    static final class RetentionDatabaseConfigured implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return hasText(context.getEnvironment().getProperty("app.audit.retention.database.url"));
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
