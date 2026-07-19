package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;

/** Локальный J6 появляется только в local/test-профиле после явного включения. */
@Configuration(proxyBeanMethods = false)
@Profile({"local", "test"})
@ConditionalOnProperty(
        name = "qa.orchestration.j6.local.enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(LocalJ6TestDataProperties.class)
public class LocalJ6TestDataConfiguration {

    @Bean
    @ConditionalOnBean({DatabaseClient.class, ReactiveTransactionManager.class})
    PostgresLocalJ6TestDataGateway postgresLocalJ6TestDataGateway(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            LocalJ6TestDataProperties properties
    ) {
        return new PostgresLocalJ6TestDataGateway(
                databaseClient, transactionManager, objectMapper, properties);
    }
}
