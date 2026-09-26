package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.DraftState;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.UpdateMetadata;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/** PostgreSQL CAS persistence for metadata on uploaded audit drafts. */
@Repository
public class PostgresPushEvaluationMetadataRepository
    implements PushEvaluationMetadataPort {

    private static final String FIND_DRAFT_SQL = """
        SELECT run.id AS run_id,
               run.project_id,
               run.owner_id,
               run.status AS run_status,
               run.started_at,
               run.version AS run_version,
               product.effective_source_state AS source_state,
               CASE
                   WHEN run.started_at IS NULL
                   THEN COALESCE(
                       run.draft_expires_at,
                       run.retention_deadline
                   )
                   ELSE run.source_expires_at
               END AS retention_deadline,
               product.observed_at
          FROM push_quality_product_runs_v1 product
          JOIN push_evaluation_runs run
            ON run.project_id = product.project_id
           AND run.id = product.id
         WHERE run.id = :runId
        """;

    private static final String UPDATE_METADATA_SQL = """
        UPDATE push_evaluation_runs run
           SET audit_name = :auditName,
               audit_description = :auditDescription,
               version = run.version + 1,
               updated_at = statement_timestamp()
         WHERE run.id = :runId
           AND run.project_id = :projectId
           AND run.owner_id = :ownerId
           AND run.version = :expectedVersion
           AND run.status = 'UPLOADED'
           AND run.started_at IS NULL
           AND run.source_state = 'AVAILABLE'
           AND NULLIF(btrim(run.source_artifact_uri), '') IS NOT NULL
           AND statement_timestamp() < COALESCE(
               run.draft_expires_at,
               run.retention_deadline
           )
           AND EXISTS (
               SELECT 1
                 FROM push_quality_product_runs_v1 product
                WHERE product.project_id = run.project_id
                  AND product.id = run.id
                  AND product.effective_source_state = 'AVAILABLE'
           )
        """;

    private final DatabaseClient database;

    public PostgresPushEvaluationMetadataRepository(
        DatabaseClient database
    ) {
        this.database = java.util.Objects.requireNonNull(
            database,
            "database"
        );
    }

    @Override
    public Mono<DraftState> findDraft(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return database.sql(FIND_DRAFT_SQL)
            .bind("runId", runId)
            .map((row, metadata) -> mapDraft(row))
            .one();
    }

    @Override
    public Mono<Boolean> updateMetadata(UpdateMetadata update) {
        java.util.Objects.requireNonNull(update, "update");
        DatabaseClient.GenericExecuteSpec statement = database
            .sql(UPDATE_METADATA_SQL)
            .bind("auditName", update.auditName())
            .bind("runId", update.runId())
            .bind("projectId", update.projectId())
            .bind("ownerId", update.ownerId())
            .bind("expectedVersion", update.expectedVersion());
        if (update.auditDescription() == null) {
            statement = statement.bindNull(
                "auditDescription",
                String.class
            );
        } else {
            statement = statement.bind(
                "auditDescription",
                update.auditDescription()
            );
        }
        return statement.fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    private static DraftState mapDraft(Row row) {
        return new DraftState(
            row.get("run_id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("owner_id", String.class),
            RunStatus.valueOf(row.get("run_status", String.class)),
            timestamp(row.get("started_at")),
            requiredVersion(row.get("run_version")),
            SourceState.valueOf(row.get("source_state", String.class)),
            timestamp(row.get("retention_deadline")),
            requiredTimestamp(row.get("observed_at"))
        );
    }

    private static long requiredVersion(Object value) {
        if (value instanceof Number number && number.longValue() >= 0) {
            return number.longValue();
        }
        throw new IllegalStateException(
            "Push evaluation metadata version is missing or invalid"
        );
    }

    private static Instant requiredTimestamp(Object value) {
        Instant timestamp = timestamp(value);
        if (timestamp == null) {
            throw new IllegalStateException(
                "Push evaluation metadata observation time is missing"
            );
        }
        return timestamp;
    }

    private static Instant timestamp(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException(
            "Unsupported push evaluation timestamp type: "
                + value.getClass()
        );
    }
}
