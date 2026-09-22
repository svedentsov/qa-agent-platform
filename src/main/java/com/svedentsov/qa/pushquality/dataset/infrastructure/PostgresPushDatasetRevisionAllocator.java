package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetRevisionAllocator;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

@Repository
public class PostgresPushDatasetRevisionAllocator
        implements PushDatasetRevisionAllocator {

    private final DatabaseClient database;

    public PostgresPushDatasetRevisionAllocator(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<AllocationResult> allocate(AllocateCommand command) {
        return database.sql("""
                UPDATE push_quality_datasets
                   SET current_revision = current_revision + 1,
                       lock_version = lock_version + 1,
                       updated_by = :actor,
                       updated_at = :updatedAt
                 WHERE project_id = :projectId
                   AND id = :datasetId
                   AND current_revision = :expectedRevision
                RETURNING current_revision, lock_version
                """)
            .bind("actor", command.actor())
            .bind(
                "updatedAt",
                OffsetDateTime.ofInstant(command.updatedAt(), ZoneOffset.UTC)
            )
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("expectedRevision", command.expectedRevision())
            .map((row, metadata) -> new Allocated(
                requiredLong(row.get("current_revision", Long.class)),
                requiredLong(row.get("lock_version", Long.class))
            ))
            .one()
            .map(allocated -> (AllocationResult) allocated)
            .defaultIfEmpty(new Stale(command.expectedRevision()));
    }

    private static long requiredLong(Long value) {
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_REVISION_ALLOCATION_INVALID"
            );
        }
        return value;
    }
}
