package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.repository.support.R2dbcRepositoryFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies the PostgreSQL form of the canonical project-name rule. */
@Testcontainers
class ProjectNameNormalizationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static DatabaseClient database;
    private static TestCaseProjectRepository repository;
    private UUID projectId;

    @BeforeAll
    static void schema() {
        var factory = ConnectionFactories.get("r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                postgres.getUsername(), postgres.getPassword(), postgres.getHost(),
                postgres.getMappedPort(5432), postgres.getDatabaseName()));
        database = DatabaseClient.create(factory);
        repository = new R2dbcRepositoryFactory(new R2dbcEntityTemplate(factory))
                .getRepository(TestCaseProjectRepository.class);
        database.sql("""
                CREATE TABLE test_case_projects (
                    id UUID PRIMARY KEY, name VARCHAR(255), description TEXT,
                    confluence_url TEXT, jira_project_key VARCHAR(50), status VARCHAR(20),
                    sort_order INTEGER, created_by TEXT, created_at TIMESTAMPTZ, updated_at TIMESTAMPTZ
                )
                """).fetch().rowsUpdated().block();
        database.sql("""
                CREATE UNIQUE INDEX uq_test_case_projects_normalized_name
                    ON test_case_projects ((LOWER(BTRIM(name))))
                """).fetch().rowsUpdated().block();
    }

    @BeforeEach
    void project() {
        database.sql("DELETE FROM test_case_projects").fetch().rowsUpdated().block();
        projectId = UUID.randomUUID();
        database.sql("""
                INSERT INTO test_case_projects(id, name, status, sort_order, created_by, created_at, updated_at)
                VALUES (:id, 'Project', 'ACTIVE', 0, 'owner', clock_timestamp(), clock_timestamp())
                """).bind("id", projectId).fetch().rowsUpdated().block();
    }

    @Test
    void lookupAndConstraintUseOneCaseAndWhitespaceInsensitiveName() {
        StepVerifier.create(repository.findByNormalizedName("  pRoJeCt  "))
                .assertNext(project -> assertThat(project.getId()).isEqualTo(projectId))
                .verifyComplete();

        StepVerifier.create(database.sql("""
                        INSERT INTO test_case_projects(id, name)
                        VALUES (:id, ' project ')
                        """)
                        .bind("id", UUID.randomUUID())
                        .fetch()
                        .rowsUpdated())
                .expectError()
                .verify();
    }
}
