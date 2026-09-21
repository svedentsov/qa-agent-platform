package com.svedentsov.qa.shared.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class LocalStartupConfigurationContractTest {

    @Test
    void localDefaultsUseDockerDesktopIpv4PortsAndDurableArtifactStorage() throws Exception {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("spring.r2dbc.url"))
                .isEqualTo("r2dbc:postgresql://127.0.0.1:5432/ragdb");
        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://127.0.0.1:5432/ragdb?sslmode=disable");
        assertThat(environment.getProperty("app.integrations.neo4j.uri"))
                .isEqualTo("bolt://127.0.0.1:7687");
        assertThat(environment.getProperty("app.agent-workflow.artifact-store.path"))
                .isNull();
        assertThat(environment.getProperty("app.agent-workflow.artifact-store.database-timeout-seconds"))
                .isEqualTo("30");
    }

    @Test
    void deploymentCanOverrideEveryLocalDefault() throws Exception {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("APP_DB_RUNTIME_R2DBC_URL", "r2dbc:postgresql://postgres:5432/runtime")
                .withProperty("APP_DB_RUNTIME_JDBC_URL", "jdbc:postgresql://postgres:5432/runtime")
                .withProperty("APP_INTEGRATIONS_NEO4J_URI", "bolt://neo4j:7687")
                .withProperty("APP_AGENT_WORKFLOW_ARTIFACT_STORE_DATABASE_TIMEOUT_SECONDS", "45");
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(environment.getProperty("spring.r2dbc.url"))
                .isEqualTo("r2dbc:postgresql://postgres:5432/runtime");
        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://postgres:5432/runtime");
        assertThat(environment.getProperty("app.integrations.neo4j.uri"))
                .isEqualTo("bolt://neo4j:7687");
        assertThat(environment.getProperty("app.agent-workflow.artifact-store.path"))
                .isNull();
        assertThat(environment.getProperty("app.agent-workflow.artifact-store.database-timeout-seconds"))
                .isEqualTo("45");
    }
}
