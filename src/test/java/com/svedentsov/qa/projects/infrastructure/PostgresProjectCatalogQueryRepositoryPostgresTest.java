package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.application.ProjectCatalogQuery;
import com.svedentsov.qa.projects.application.ProjectCatalogQueryPage;
import com.svedentsov.qa.projects.application.ProjectCatalogQueryRow;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("projects-postgres")
class PostgresProjectCatalogQueryRepositoryPostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_projects_catalog")
                    .withUsername("qa")
                    .withPassword("qa");

    private static DatabaseClient database;
    private static ConnectionFactory connectionFactory;
    private static R2dbcTransactionManager transactionManager;

    @BeforeAll
    static void setUp() {
        POSTGRES.start();
        connectionFactory = ConnectionFactories.get(
                "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword(),
                        POSTGRES.getHost(),
                        POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                        POSTGRES.getDatabaseName()));
        database = DatabaseClient.create(connectionFactory);
        transactionManager = new R2dbcTransactionManager(connectionFactory);
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @BeforeEach
    void resetSchema() {
        database.sql("DROP TABLE IF EXISTS test_cases, test_case_projects CASCADE")
                .fetch().rowsUpdated().block();
        database.sql("""
                        CREATE TABLE test_case_projects (
                            id UUID PRIMARY KEY,
                            name VARCHAR(255) NOT NULL,
                            description TEXT,
                            confluence_url VARCHAR(1024),
                            jira_project_key VARCHAR(50),
                            status VARCHAR(50) NOT NULL,
                            created_by VARCHAR(255) NOT NULL,
                            created_at TIMESTAMP WITH TIME ZONE NOT NULL,
                            updated_at TIMESTAMP WITH TIME ZONE NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
        database.sql("""
                        CREATE TABLE test_cases (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL
                                REFERENCES test_case_projects(id),
                            title TEXT NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
    }

    @Test
    void administratorPageUsesSqlLimitOffsetAndPageLocalCountsWithoutScopedProjectIdBinding() {
        UUID alpha = UUID.randomUUID();
        UUID beta = UUID.randomUUID();
        UUID archived = UUID.randomUUID();
        insertProject(alpha, "Alpha", "other", "ACTIVE");
        insertProject(beta, "Beta", "other", "ACTIVE");
        insertProject(archived, "Archived", "other", "ARCHIVED");
        insertCase(alpha);
        insertCase(alpha);

        PostgresProjectCatalogQueryRepository repository =
                new PostgresProjectCatalogQueryRepository(database, transactionManager);
        ProjectCatalogQuery.Scope admin = new ProjectCatalogQuery.Scope(
                true, "ignored-id", "ignored-owner", Set.of(beta));

        ProjectCatalogQueryPage first = repository.findPage(new ProjectCatalogQuery(
                        null,
                        "",
                        ProjectCatalogQuery.Sort.NAME,
                        ProjectCatalogQuery.Direction.ASC,
                        0,
                        1,
                        admin))
                .block();
        ProjectCatalogQueryPage second = repository.findPage(new ProjectCatalogQuery(
                        null,
                        "",
                        ProjectCatalogQuery.Sort.NAME,
                        ProjectCatalogQuery.Direction.ASC,
                        1,
                        1,
                        admin))
                .block();

        assertThat(first).isNotNull();
        assertThat(first.totalItems()).isEqualTo(3L);
        assertThat(first.items()).extracting(ProjectCatalogQueryRow::name)
                .containsExactly("Alpha");
        assertThat(first.items().getFirst().totalTestCases()).isEqualTo(2L);
        assertThat(second).isNotNull();
        assertThat(second.totalItems()).isEqualTo(3L);
        assertThat(second.items()).extracting(ProjectCatalogQueryRow::name)
                .containsExactly("Archived");
    }

    @Test
    void memberScopeUsesAssignedIdsAndTrimmedCaseInsensitiveOwners() {
        UUID assigned = UUID.randomUUID();
        UUID owned = UUID.randomUUID();
        UUID outside = UUID.randomUUID();
        insertProject(assigned, "Assigned", "different-owner", "ACTIVE");
        insertProject(owned, "Owned", "  OwNeR  ", "ACTIVE");
        insertProject(outside, "Outside", "another-owner", "ACTIVE");

        ProjectCatalogQuery.Scope member = new ProjectCatalogQuery.Scope(
                false,
                "owner-id",
                " owner ",
                Set.of(assigned));
        ProjectCatalogQueryPage page = new PostgresProjectCatalogQueryRepository(
                        database, transactionManager)
                .findPage(new ProjectCatalogQuery(
                        TestCaseProject.ProjectStatus.ACTIVE,
                        "",
                        ProjectCatalogQuery.Sort.NAME,
                        ProjectCatalogQuery.Direction.ASC,
                        0,
                        10,
                        member))
                .block();

        assertThat(page).isNotNull();
        assertThat(page.totalItems()).isEqualTo(2L);
        assertThat(page.items()).extracting(ProjectCatalogQueryRow::name)
                .containsExactly("Assigned", "Owned");
    }

    private static void insertProject(
            UUID id,
            String name,
            String createdBy,
            String status
    ) {
        OffsetDateTime timestamp = OffsetDateTime.parse("2026-09-19T10:15:30Z");
        database.sql("""
                        INSERT INTO test_case_projects(
                            id, name, description, confluence_url, jira_project_key,
                            status, created_by, created_at, updated_at)
                        VALUES (:id, :name, :description, :confluenceUrl, :jiraKey,
                                :status, :createdBy, :createdAt, :updatedAt)
                        """)
                .bind("id", id)
                .bind("name", name)
                .bind("description", "description")
                .bind("confluenceUrl", "https://example.test/project")
                .bind("jiraKey", "QA")
                .bind("status", status)
                .bind("createdBy", createdBy)
                .bind("createdAt", timestamp)
                .bind("updatedAt", timestamp)
                .fetch().rowsUpdated().block();
    }

    private static void insertCase(UUID projectId) {
        database.sql("""
                        INSERT INTO test_cases(id, project_id, title)
                        VALUES (:id, :projectId, :title)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("title", "technical test row")
                .fetch().rowsUpdated().block();
    }
}
