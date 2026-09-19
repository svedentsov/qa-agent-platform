package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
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

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class ProjectMetadataConcurrencyPostgresTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    static DatabaseClient database;
    static TestCaseProjectRepository repository;
    UUID projectId;
    OffsetDateTime initialVersion;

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
    }

    @BeforeEach
    void project() {
        projectId = UUID.randomUUID();
        database.sql("""
                INSERT INTO test_case_projects(id, name, status, sort_order, created_by, created_at, updated_at)
                VALUES (:id, 'Project', 'ACTIVE', 0, 'owner', clock_timestamp(), clock_timestamp())
                """).bind("id", projectId).fetch().rowsUpdated().block();
        initialVersion = repository.findById(projectId).block().getUpdatedAt();
    }

    @Test
    void returnedVersionMatchesStoredPrecisionAndSupportsTheNextPatch() {
        OffsetDateTime finePrecision = initialVersion.plusSeconds(1).withNano(123456789);
        TestCaseProject first = patch(initialVersion, finePrecision);
        assertThat(first).isNotNull();
        assertThat(first.getUpdatedAt()).isEqualTo(repository.findById(projectId).block().getUpdatedAt());
        assertThat(first.getUpdatedAt().getNano() % 1000).isZero();
        TestCaseProject second = patch(first.getUpdatedAt(), first.getUpdatedAt());
        assertThat(second).isNotNull();
        assertThat(second.getUpdatedAt()).isAfter(first.getUpdatedAt());
        assertThat(patch(initialVersion, finePrecision.plusSeconds(1))).isNull();
    }

    @Test
    void staleArchiveAndReorderCannotOverwriteACompletedPatch() {
        TestCaseProject edited = patch(initialVersion, initialVersion.plusSeconds(1));
        assertThat(repository.updateStatusIfVersionMatches(projectId, "ARCHIVED",
                OffsetDateTime.now(), initialVersion).block()).isZero();
        assertThat(repository.updateSortOrderIfVersionMatches(projectId, 5,
                OffsetDateTime.now(), initialVersion).block()).isZero();
        TestCaseProject retained = repository.findById(projectId).block();
        assertThat(retained.getUpdatedAt()).isEqualTo(edited.getUpdatedAt());
        assertThat(retained.getStatus()).isEqualTo(TestCaseProject.ProjectStatus.ACTIVE);
        assertThat(retained.getSortOrder()).isZero();
    }

    @Test
    void archiveUpdatesOnlyStatusAndInvalidatesAnOlderMetadataPatch() {
        assertThat(repository.updateStatusIfVersionMatches(projectId, "ARCHIVED",
                initialVersion.plusSeconds(1), initialVersion).block()).isEqualTo(1);
        assertThat(patch(initialVersion, initialVersion.plusSeconds(2))).isNull();
        TestCaseProject archived = repository.findById(projectId).block();
        assertThat(archived.getStatus()).isEqualTo(TestCaseProject.ProjectStatus.ARCHIVED);
        assertThat(archived.getName()).isEqualTo("Project");
        assertThat(archived.getSortOrder()).isZero();
    }

    private TestCaseProject patch(OffsetDateTime expected, OffsetDateTime updated) {
        return repository.updateMetadataIfVersionMatches(projectId, "Edited", null,
                null, null, updated, expected).block();
    }
}
