package com.svedentsov.qa.projects.infrastructure;

import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;
import com.svedentsov.qa.projects.application.ProjectDeletionService;
import com.svedentsov.qa.projects.application.ProjectInUseException;
import com.svedentsov.qa.projects.application.ProjectUsageRegistry;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.tms.application.port.ProjectDeletionCleanup;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.UUID;

/**
 * Fenced hard-delete workflow. The project row is locked before the usage
 * snapshot is read, and PostgreSQL FK/V874 parent fences remain the final
 * race arbiter.
 */
@Component
public class PostgresProjectDeletionService implements ProjectDeletionService {

    private static final String PROJECT_NOT_FOUND = "Проект не найден";
    // The fenced deletion includes the complete project-usage check above.
    // Its bounded budget must leave time for the final guarded DELETE too.
    private static final Duration DELETE_TIMEOUT = Duration.ofSeconds(12);

    private final DatabaseClient databaseClient;
    private final ProjectUsageRegistry usageRegistry;
    private final List<ProjectDeletionCleanup> projectDeletionCleanups;

    public PostgresProjectDeletionService(
            DatabaseClient databaseClient,
            ProjectUsageRegistry usageRegistry,
            List<ProjectDeletionCleanup> projectDeletionCleanups
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.usageRegistry = Objects.requireNonNull(usageRegistry, "usageRegistry");
        this.projectDeletionCleanups = List.copyOf(
                Objects.requireNonNull(projectDeletionCleanups, "projectDeletionCleanups"));
    }

    @Override
    @Transactional
    public Mono<Void> deleteIfUnused(UUID projectId) {
        if (projectId == null) {
            return Mono.error(new NotFoundException(PROJECT_NOT_FOUND));
        }
        return lockProject(projectId)
                .flatMap(ignored -> usageRegistry.summarize(projectId)
                        .switchIfEmpty(Mono.error(safeDeleteUnavailable())))
                .flatMap(snapshot -> snapshot.deletable()
                        && snapshot.deletionBlockers().isEmpty()
                        ? deleteProjectRow(projectId)
                                .thenMany(Flux.fromIterable(projectDeletionCleanups)
                                        .concatMap(cleanup -> cleanup.deleteProjectStorage(projectId)))
                                .then()
                        : Mono.error(inUse(snapshot.deletionBlockers())))
                .onErrorMap(DataIntegrityViolationException.class,
                        ignored -> inUse(List.of(
                                ProjectDeletionBlocker.of("DATABASE_CONSTRAINT", null))))
                .onErrorMap(DataAccessException.class,
                        ignored -> safeDeleteUnavailable())
                .timeout(DELETE_TIMEOUT)
                .onErrorMap(TimeoutException.class,
                        ignored -> safeDeleteUnavailable());
    }

    private Mono<UUID> lockProject(UUID projectId) {
        return databaseClient.sql("""
                        SELECT id
                          FROM test_case_projects
                         WHERE id = :projectId
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new NotFoundException(PROJECT_NOT_FOUND)));
    }

    private Mono<Void> deleteProjectRow(UUID projectId) {
        return databaseClient.sql("""
                        DELETE FROM test_case_projects
                         WHERE id = :projectId
                        """)
                .bind("projectId", projectId)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1
                        ? Mono.empty()
                        : Mono.error(new NotFoundException(PROJECT_NOT_FOUND)));
    }

    private static ProjectInUseException inUse(List<ProjectDeletionBlocker> blockers) {
        return new ProjectInUseException(
                blockers == null || blockers.isEmpty()
                        ? List.of(ProjectDeletionBlocker.of("SAFE_DELETE_UNAVAILABLE", null))
                        : blockers);
    }

    private static ProjectInUseException safeDeleteUnavailable() {
        return inUse(List.of(ProjectDeletionBlocker.of(
                "SAFE_DELETE_UNAVAILABLE", null)));
    }
}
