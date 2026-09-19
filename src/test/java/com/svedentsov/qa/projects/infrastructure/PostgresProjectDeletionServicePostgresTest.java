package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.api.ProjectUsageItem;
import com.svedentsov.qa.projects.application.ProjectInUseException;
import com.svedentsov.qa.projects.application.ProjectUsageRegistry;
import com.svedentsov.qa.projects.application.ProjectUsageSnapshot;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.application.port.ProjectDeletionCleanup;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@Tag("projects-postgres")
class PostgresProjectDeletionServicePostgresTest {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("qa_agent_platform_projects_delete")
                    .withUsername("qa")
                    .withPassword("qa");

    private static DatabaseClient database;
    private static ConnectionFactory connectionFactory;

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
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @BeforeEach
    void resetSchema() {
        database.sql("""
                        DROP TABLE IF EXISTS test_case_project_children,
                            project_unprotected_children,
                            project_unsupported_children,
                            project_guarded_uuid_children,
                            project_text_children,
                            test_case_projects CASCADE
                        """)
                .fetch().rowsUpdated().block();
        database.sql("DROP FUNCTION IF EXISTS public.guard_project_delete_references_v874()")
                .fetch().rowsUpdated().block();
        database.sql("DROP FUNCTION IF EXISTS public.guard_project_reference_v874()")
                .fetch().rowsUpdated().block();
        database.sql("DROP FUNCTION IF EXISTS public.project_reference_uuid_v874(TEXT)")
                .fetch().rowsUpdated().block();
        database.sql("""
                        CREATE TABLE test_case_projects (
                            id UUID PRIMARY KEY
                        )
                        """)
                .fetch().rowsUpdated().block();
    }

    @Test
    void existingCascadeDependencyIsReportedAndNeverCascadedAway() {
        createForeignKeyChildren();
        UUID projectId = insertProject();
        insertForeignKeyChild(projectId);
        TestCaseProjectRepository tmsProjects = mock(TestCaseProjectRepository.class);
        ProjectService tmsService = new ProjectService(
                tmsProjects,
                mock(TestCaseRepository.class),
                mock(TestCaseMapper.class),
                target(new PostgresProjectUsageRegistry(database), List.of()));

        StepVerifier.create(tmsService.deleteProject(projectId))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ProjectInUseException.class);
                    ProjectInUseException inUse = (ProjectInUseException) error;
                    assertThat(inUse.blockers())
                            .anySatisfy(blocker -> {
                                assertThat(blocker.code()).isEqualTo("TESTING");
                                assertThat(blocker.label()).isEqualTo("Тестирование");
                                assertThat(blocker.count()).isEqualTo(1L);
                            });
                })
                .verify(Duration.ofSeconds(10));

        assertThat(count("test_case_projects")).isEqualTo(1L);
        assertThat(count("test_case_project_children")).isEqualTo(1L);
        verify(tmsProjects, never()).delete(any());
    }

    @Test
    void migrationParentFencePreventsCascadeEvenIfUsageSnapshotIsStale() {
        createForeignKeyChildren();
        applyV874Migration();
        UUID projectId = insertProject();
        insertForeignKeyChild(projectId);

        StepVerifier.create(transactionalProxy(
                        target(ignored -> Mono.just(ProjectUsageSnapshot.empty()), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));

        assertThat(projectExists(projectId)).isTrue();
        assertThat(count("test_case_project_children")).isEqualTo(1L);
    }

    @Test
    void unprotectedProjectTableKeepsUsageReadableButClosesDeleteGate() {
        database.sql("""
                        CREATE TABLE project_unprotected_children (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
        UUID projectId = insertProject();
        insertUnprotectedChild(projectId);
        ProjectUsageSnapshot snapshot = new PostgresProjectUsageRegistry(database)
                .summarize(projectId)
                .block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.deletable()).isFalse();
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> {
                    assertThat(blocker.code()).isEqualTo("OTHER");
                    assertThat(blocker.label()).isEqualTo("Связанные данные");
                    assertThat(blocker.count()).isEqualTo(1L);
                });
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> assertThat(blocker.code())
                        .isEqualTo("SAFE_DELETE_UNAVAILABLE"));
        assertThat(snapshot.usage())
                .filteredOn(item -> item.visible())
                .allSatisfy(item -> assertThat(item.countState())
                        .isEqualTo(ProjectUsageItem.CountState.AVAILABLE));

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));

        assertThat(count("test_case_projects")).isEqualTo(1L);
        assertThat(count("project_unprotected_children")).isEqualTo(1L);
    }

    @Test
    void newUnprotectedProjectTableFailsClosedEvenWhenEmpty() {
        database.sql("""
                        CREATE TABLE project_unprotected_children (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
        UUID projectId = insertProject();

        ProjectUsageSnapshot snapshot = new PostgresProjectUsageRegistry(database)
                .summarize(projectId)
                .block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.deletable()).isFalse();
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> assertThat(blocker.code())
                        .isEqualTo("SAFE_DELETE_UNAVAILABLE"));

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));

        assertThat(projectExists(projectId)).isTrue();
    }

    @Test
    void unsupportedProjectIdTypeFailsClosedWithoutInventingZeroUsage() {
        database.sql("""
                        CREATE TABLE project_unsupported_children (
                            id UUID PRIMARY KEY,
                            project_id JSONB NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
        UUID projectId = insertProject();
        database.sql("""
                        INSERT INTO project_unsupported_children(id, project_id)
                        VALUES (:id, CAST(:projectId AS jsonb))
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", "\"unsupported\"")
                .fetch().rowsUpdated().block();

        ProjectUsageSnapshot snapshot = new PostgresProjectUsageRegistry(database)
                .summarize(projectId)
                .block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.deletable()).isFalse();
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> assertThat(blocker.code())
                        .isEqualTo("SAFE_DELETE_UNAVAILABLE"));

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));
        assertThat(count("test_case_projects")).isEqualTo(1L);
    }

    @Test
    void emptyProjectWithProtectedDependenciesIsDeletedWithoutTouchingAnotherProject() {
        createForeignKeyChildren();
        UUID projectId = insertProject();
        UUID anotherProjectId = insertProject();

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .verifyComplete();

        assertThat(projectExists(projectId)).isFalse();
        assertThat(projectExists(anotherProjectId)).isTrue();
        assertThat(count("test_case_project_children")).isZero();
    }

    @Test
    void migrationFencesInitiallyUnprotectedUuidRelationAndDeletesEmptyProject() {
        database.sql("""
                        CREATE TABLE project_guarded_uuid_children (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
        applyV874Migration();
        UUID projectId = insertProject();
        UUID anotherProjectId = insertProject();
        insertGuardedUuidChild(anotherProjectId);

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .verifyComplete();

        assertThat(projectExists(projectId)).isFalse();
        assertThat(projectExists(anotherProjectId)).isTrue();
        assertThat(count("project_guarded_uuid_children")).isEqualTo(1L);
    }

    @Test
    void migrationTextGuardIsRecognizedAndBlocksUsedProjectWithoutSafeDeleteFallback() {
        createTextProjectChildren();
        applyV874Migration();
        UUID projectId = insertProject();
        insertTextChild(projectId);

        ProjectUsageSnapshot snapshot = new PostgresProjectUsageRegistry(database)
                .summarize(projectId)
                .block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.deletable()).isFalse();
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> {
                    assertThat(blocker.code()).isEqualTo("OTHER");
                    assertThat(blocker.count()).isEqualTo(1L);
                });
        assertThat(snapshot.deletionBlockers())
                .noneSatisfy(blocker -> assertThat(blocker.code())
                        .isEqualTo("SAFE_DELETE_UNAVAILABLE"));

        StepVerifier.create(transactionalProxy(
                        target(new PostgresProjectUsageRegistry(database), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));

        assertThat(projectExists(projectId)).isTrue();
        assertThat(count("project_text_children")).isEqualTo(1L);
    }

    @Test
    void lookalikeTextTriggerDoesNotOpenSafeDeleteGate() {
        createTextProjectChildren();
        applyV874Migration();
        database.sql("""
                        DO $$
                        DECLARE trigger_name TEXT;
                        BEGIN
                            SELECT 'trg_project_reference_v874_'
                                    || 'public.project_text_children'::REGCLASS::OID::TEXT
                              INTO trigger_name;
                            EXECUTE format(
                                'DROP TRIGGER %I ON public.project_text_children',
                                trigger_name
                            );
                            EXECUTE format(
                                'CREATE TRIGGER %I BEFORE INSERT ON '
                                || 'public.project_text_children FOR EACH ROW '
                                || 'EXECUTE FUNCTION public.guard_project_reference_v874()',
                                trigger_name
                            );
                        END;
                        $$
                        """)
                .fetch().rowsUpdated().block();
        UUID projectId = insertProject();

        ProjectUsageSnapshot snapshot = new PostgresProjectUsageRegistry(database)
                .summarize(projectId)
                .block(Duration.ofSeconds(10));

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.deletable()).isFalse();
        assertThat(snapshot.deletionBlockers())
                .anySatisfy(blocker -> assertThat(blocker.code())
                        .isEqualTo("SAFE_DELETE_UNAVAILABLE"));

        StepVerifier.create(transactionalProxy(
                        target(ignored -> Mono.just(ProjectUsageSnapshot.empty()), List.of()))
                        .deleteIfUnused(projectId))
                .expectError(ProjectInUseException.class)
                .verify(Duration.ofSeconds(10));

        assertThat(projectExists(projectId)).isTrue();
    }

    @Test
    void projectRowLockRejectsConcurrentFkInsertInsteadOfCascadingIt() throws Exception {
        createForeignKeyChildren();
        UUID projectId = insertProject();
        CountDownLatch usageChecked = new CountDownLatch(1);
        Sinks.One<Void> allowUsageCheck = Sinks.one();
        ProjectUsageRegistry usageRegistry = ignored -> {
            usageChecked.countDown();
            return allowUsageCheck.asMono().thenReturn(ProjectUsageSnapshot.empty());
        };

        PostgresProjectDeletionService transactional = transactionalProxy(
                target(usageRegistry, List.of()));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> delete = executor.submit(() -> capture(
                    () -> transactional.deleteIfUnused(projectId).block(
                            Duration.ofSeconds(10))));
            assertThat(usageChecked.await(5, TimeUnit.SECONDS)).isTrue();

            CountDownLatch insertStarted = new CountDownLatch(1);
            Future<Throwable> insert = executor.submit(() -> {
                insertStarted.countDown();
                return capture(() -> database.sql("""
                                INSERT INTO test_case_project_children(id, project_id)
                                VALUES (:id, :projectId)
                                """)
                        .bind("id", UUID.randomUUID())
                        .bind("projectId", projectId)
                        .fetch().rowsUpdated()
                        .block(Duration.ofSeconds(10)));
            });
            assertThat(insertStarted.await(5, TimeUnit.SECONDS)).isTrue();

            allowUsageCheck.tryEmitEmpty();
            assertThat(delete.get(10, TimeUnit.SECONDS)).isNull();
            assertThat(insert.get(10, TimeUnit.SECONDS)).isNotNull();
            assertThat(count("test_case_projects")).isZero();
            assertThat(count("test_case_project_children")).isZero();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void textReferenceInsertedBeforeDeleteMakesDeleteRefuse() throws Exception {
        createTextProjectChildren();
        applyV874Migration();
        UUID projectId = insertProject();
        CountDownLatch childInserted = new CountDownLatch(1);
        CountDownLatch allowChildCommit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> insert = executor.submit(() -> capture(() ->
                    insertTextChildAndWaitForCommit(
                            projectId, childInserted, allowChildCommit)));
            assertThat(childInserted.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Throwable> delete = executor.submit(() -> capture(() ->
                    transactionalProxy(target(
                            ignored -> Mono.just(ProjectUsageSnapshot.empty()), List.of()))
                            .deleteIfUnused(projectId)
                            .block(Duration.ofSeconds(10))));

            allowChildCommit.countDown();
            assertThat(insert.get(10, TimeUnit.SECONDS)).isNull();
            assertThat(delete.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ProjectInUseException.class);
            assertThat(projectExists(projectId)).isTrue();
            assertThat(count("project_text_children")).isEqualTo(1L);
        } finally {
            allowChildCommit.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void deleteFirstMakesConcurrentTextInsertFailWithoutOrphan() throws Exception {
        createTextProjectChildren();
        applyV874Migration();
        UUID projectId = insertProject();
        CountDownLatch usageChecked = new CountDownLatch(1);
        Sinks.One<Void> allowUsageCheck = Sinks.one();
        ProjectUsageRegistry usageRegistry = ignored -> {
            usageChecked.countDown();
            return allowUsageCheck.asMono().thenReturn(ProjectUsageSnapshot.empty());
        };

        PostgresProjectDeletionService transactional = transactionalProxy(
                target(usageRegistry, List.of()));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Throwable> delete = executor.submit(() -> capture(() ->
                    transactional.deleteIfUnused(projectId).block(Duration.ofSeconds(10))));
            assertThat(usageChecked.await(5, TimeUnit.SECONDS)).isTrue();

            CountDownLatch insertStarted = new CountDownLatch(1);
            Future<Throwable> insert = executor.submit(() -> {
                insertStarted.countDown();
                return capture(() -> insertTextChild(projectId));
            });
            assertThat(insertStarted.await(5, TimeUnit.SECONDS)).isTrue();

            allowUsageCheck.tryEmitEmpty();
            assertThat(delete.get(10, TimeUnit.SECONDS)).isNull();
            assertThat(insert.get(10, TimeUnit.SECONDS)).isNotNull();
            assertThat(projectExists(projectId)).isFalse();
            assertThat(count("project_text_children")).isZero();
        } finally {
            executor.shutdownNow();
        }
    }

    private static PostgresProjectDeletionService target(
            ProjectUsageRegistry usageRegistry,
            List<ProjectDeletionCleanup> projectDeletionCleanups
    ) {
        return new PostgresProjectDeletionService(
                database, usageRegistry, projectDeletionCleanups);
    }

    private static PostgresProjectDeletionService transactionalProxy(
            PostgresProjectDeletionService target
    ) {
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(new R2dbcTransactionManager(connectionFactory));
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(interceptor);
        return (PostgresProjectDeletionService) factory.getProxy();
    }

    private static UUID insertProject() {
        UUID projectId = UUID.randomUUID();
        database.sql("INSERT INTO test_case_projects(id) VALUES (:id)")
                .bind("id", projectId)
                .fetch().rowsUpdated().block();
        return projectId;
    }

    private static void insertForeignKeyChild(UUID projectId) {
        database.sql("""
                        INSERT INTO test_case_project_children(id, project_id)
                        VALUES (:id, :projectId)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .fetch().rowsUpdated().block();
    }

    private static void insertUnprotectedChild(UUID projectId) {
        database.sql("""
                        INSERT INTO project_unprotected_children(id, project_id)
                        VALUES (:id, :projectId)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .fetch().rowsUpdated().block();
    }

    private static void insertGuardedUuidChild(UUID projectId) {
        database.sql("""
                        INSERT INTO project_guarded_uuid_children(id, project_id)
                        VALUES (:id, :projectId)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .fetch().rowsUpdated().block();
    }

    private static void insertTextChild(UUID projectId) {
        database.sql("""
                        INSERT INTO project_text_children(id, project_id)
                        VALUES (:id, :projectId)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId.toString())
                .fetch().rowsUpdated().block();
    }

    private static void insertTextChildAndWaitForCommit(
            UUID projectId,
            CountDownLatch inserted,
            CountDownLatch allowCommit
    ) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("""
                    INSERT INTO project_text_children(id, project_id)
                    VALUES (?, ?)
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setString(2, projectId.toString());
                statement.executeUpdate();
                inserted.countDown();
                if (!allowCommit.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("timed out waiting to commit text reference");
                }
                connection.commit();
            } catch (Exception error) {
                connection.rollback();
                throw error;
            }
        }
    }

    private static void createForeignKeyChildren() {
        database.sql("""
                        CREATE TABLE test_case_project_children (
                            id UUID PRIMARY KEY,
                            project_id UUID NOT NULL
                                REFERENCES test_case_projects(id) ON DELETE CASCADE
                        )
                        """)
                .fetch().rowsUpdated().block();
    }

    private static void createTextProjectChildren() {
        database.sql("""
                        CREATE TABLE project_text_children (
                            id UUID PRIMARY KEY,
                            project_id VARCHAR(64) NOT NULL
                        )
                        """)
                .fetch().rowsUpdated().block();
    }

    private static void applyV874Migration() {
        InputStream resource = PostgresProjectDeletionServicePostgresTest.class
                .getClassLoader()
                .getResourceAsStream(
                        "db/migration/V874__Fence_project_id_references_for_safe_project_deletion.sql");
        if (resource == null) {
            throw new IllegalStateException("V874 project reference migration is missing");
        }
        try (InputStream input = resource;
             Connection connection = DriverManager.getConnection(
                     POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            String migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute(migration);
                connection.commit();
            } catch (SQLException error) {
                connection.rollback();
                throw error;
            }
        } catch (IOException | SQLException error) {
            throw new IllegalStateException("could not apply V874 project reference migration", error);
        }
    }

    private static long count(String table) {
        return database.sql("SELECT COUNT(*) AS total FROM " + table)
                .map((row, metadata) -> row.get("total", Long.class))
                .one().block();
    }

    private static boolean projectExists(UUID projectId) {
        return database.sql("SELECT EXISTS(SELECT 1 FROM test_case_projects WHERE id = :id) AS present")
                .bind("id", projectId)
                .map((row, metadata) -> row.get("present", Boolean.class))
                .one()
                .block();
    }

    private static Throwable capture(CheckedOperation operation) {
        try {
            operation.run();
            return null;
        } catch (Throwable error) {
            return error;
        }
    }

    @FunctionalInterface
    private interface CheckedOperation {
        void run() throws Exception;
    }
}
