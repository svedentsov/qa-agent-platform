package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingRevisionGatePort;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.State;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Summary;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Successor;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.SuccessorState;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresPushGoldenWorkingRevisionGateRepository
    implements PushGoldenWorkingRevisionGatePort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenWorkingRevisionGateRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<Long> discoverMissing() {
        return database.sql("""
                INSERT INTO push_quality_golden_working_revision_gates (
                    id, project_id, program_id, golden_dataset_id,
                    dataset_revision_id, dataset_revision, dataset_content_sha256,
                    evaluator_code, evaluator_version_id, profile_publication_id,
                    test_run_id, state, created_at, updated_at
                )
                SELECT gen_random_uuid(), run.project_id, golden.program_id,
                       golden.id, revision.id, revision.dataset_revision,
                       revision.content_sha256, binding.evaluator_code,
                       binding.evaluator_version_id, run.profile_publication_id,
                       run.id, 'EVALUATING', run.created_at, clock_timestamp()
                  FROM push_quality_dataset_test_runs run
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = run.dataset_revision_id
                   AND revision.project_id = run.project_id
                   AND revision.dataset_id = run.dataset_id
                  JOIN push_quality_golden_datasets golden
                    ON golden.id = run.dataset_id
                   AND golden.project_id = run.project_id
                  JOIN push_quality_dataset_test_run_bindings binding
                    ON binding.run_id = run.id
                   AND binding.project_id = run.project_id
                   AND binding.dataset_id = run.dataset_id
                   AND binding.dataset_revision_id = run.dataset_revision_id
                 WHERE run.run_plan ->> 'launchPurpose' = 'GOLDEN_WORKING_EVALUATION'
                   AND (SELECT COUNT(*)
                          FROM push_quality_dataset_test_run_bindings exact_binding
                         WHERE exact_binding.run_id = run.id) = 1
                ON CONFLICT DO NOTHING
                """)
            .fetch().rowsUpdated();
    }

    @Override
    public Mono<Claimed> claimNext(String ownerId, Duration leaseDuration) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(leaseDuration, "leaseDuration");
        if (ownerId.isBlank() || leaseDuration.isZero() || leaseDuration.isNegative()) {
            return Mono.error(new IllegalArgumentException("Invalid Golden working gate lease"));
        }
        Mono<UUID> claimed = database.sql("""
                WITH candidate AS (
                    SELECT gate.id
                      FROM push_quality_golden_working_revision_gates gate
                      JOIN push_quality_dataset_test_runs run
                        ON run.id = gate.test_run_id
                       AND run.project_id = gate.project_id
                     WHERE gate.state = 'EVALUATING'
                       AND run.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
                       AND (gate.lease_until IS NULL OR gate.lease_until <= clock_timestamp())
                     ORDER BY gate.updated_at, gate.id
                     FOR UPDATE OF gate SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_quality_golden_working_revision_gates gate
                   SET owner_id = :ownerId,
                       fence_generation = gate.fence_generation + 1,
                       lease_until = clock_timestamp()
                           + (:leaseSeconds * interval '1 second'),
                       revision = gate.revision + 1,
                       updated_at = clock_timestamp()
                  FROM candidate
                 WHERE gate.id = candidate.id
                RETURNING gate.id
                """)
            .bind("ownerId", ownerId)
            .bind("leaseSeconds", leaseDuration.toSeconds())
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
        return transactions.transactional(claimed.flatMap(this::loadClaimed));
    }

    private Mono<Claimed> loadClaimed(UUID gateId) {
        return database.sql("""
                SELECT gate.*, run.status AS run_status,
                       run.failure_code AS run_failure_code,
                       run.item_count AS run_item_count,
                       run.completed_item_count, run.failed_item_count,
                       run.metrics::text AS run_metrics,
                       golden.required_target, current_dataset.revision AS current_revision,
                       evidence.immutable_items, evidence.labeled_items,
                       evidence.exact_oracle_items, evidence.distinct_inputs,
                       successor.id AS successor_id,
                       successor.candidate_hash AS successor_candidate_hash,
                       successor.state AS successor_state,
                       successor.control_dataset_id AS successor_control_dataset_id,
                       successor.control_revision_id AS successor_control_revision_id,
                       successor.control_run_id AS successor_control_run_id,
                       successor.isolation_evidence_hash AS successor_isolation_hash,
                       successor.decision AS successor_decision,
                       successor.failure_code AS successor_failure_code,
                       successor.released_revision_id AS successor_released_revision_id,
                       successor.released_content_sha256 AS successor_released_sha256,
                       successor.release_hash AS successor_release_hash,
                       successor.revision AS successor_revision,
                       successor.created_at AS successor_created_at,
                       successor.updated_at AS successor_updated_at,
                       successor.completed_at AS successor_completed_at
                  FROM push_quality_golden_working_revision_gates gate
                  JOIN push_quality_dataset_test_runs run ON run.id = gate.test_run_id
                  JOIN push_quality_golden_datasets golden
                    ON golden.id = gate.golden_dataset_id
                   AND golden.project_id = gate.project_id
                  JOIN push_quality_datasets current_dataset
                    ON current_dataset.id = gate.golden_dataset_id
                   AND current_dataset.project_id = gate.project_id
                  LEFT JOIN push_quality_golden_working_successors successor
                    ON successor.readiness_gate_id = gate.id
                  JOIN LATERAL (
                    SELECT COUNT(*)::integer AS immutable_items,
                           COUNT(*) FILTER (WHERE item.label_status IN
                               ('LABELED', 'REVIEWED', 'ADJUDICATED'))::integer AS labeled_items,
                           COUNT(*) FILTER (
                               WHERE item.oracle_snapshot IS NOT NULL
                                 AND item.oracle_snapshot -> 'evaluatorExpectations'
                                     ? gate.evaluator_code
                                 AND (SELECT COUNT(*)
                                        FROM jsonb_object_keys(COALESCE(
                                            item.oracle_snapshot -> 'evaluatorExpectations',
                                            '{}'::jsonb))) = 1
                           )::integer AS exact_oracle_items,
                           COUNT(DISTINCT item.input_snapshot)::integer AS distinct_inputs
                      FROM push_quality_dataset_revision_items item
                     WHERE item.revision_id = gate.dataset_revision_id
                  ) evidence ON TRUE
                 WHERE gate.id = :gateId
                """)
            .bind("gateId", gateId)
            .map((row, ignored) -> new Claimed(
                view(row), required(row, "fence_generation", Long.class),
                required(row, "run_status", String.class),
                row.get("run_failure_code", String.class),
                number(row, "run_item_count"), number(row, "completed_item_count"),
                number(row, "failed_item_count"), json(row.get("run_metrics", String.class)),
                number(row, "required_target"), required(row, "current_revision", Long.class),
                number(row, "immutable_items"), number(row, "labeled_items"),
                number(row, "exact_oracle_items"), number(row, "distinct_inputs")
            )).one();
    }

    @Override
    public Mono<View> finish(
        Claimed claimed,
        String ownerId,
        boolean passed,
        String failureCode,
        Summary summary,
        Instant completedAt
    ) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(completedAt, "completedAt");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_quality_golden_working_revision_gates
                   SET state = :state, failure_code = :failureCode,
                       readiness_summary = CAST(:summary AS jsonb),
                       owner_id = NULL, lease_until = NULL,
                       revision = revision + 1,
                       updated_at = :completedAt, completed_at = :completedAt
                 WHERE id = :gateId AND state = 'EVALUATING'
                   AND owner_id = :ownerId
                   AND fence_generation = :fenceGeneration
                   AND lease_until > clock_timestamp()
                RETURNING *
                """)
            .bind("state", passed ? "READINESS_PASSED" : "READINESS_FAILED")
            .bind("summary", write(summary))
            .bind("completedAt", at(completedAt))
            .bind("gateId", claimed.gate().id())
            .bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration());
        statement = failureCode == null
            ? statement.bindNull("failureCode", String.class)
            : statement.bind("failureCode", failureCode);
        Mono<UUID> completed = statement.map((row, ignored) ->
                required(row, "id", UUID.class)).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "GOLDEN_WORKING_GATE_OWNER_FENCED"
            )));
        Mono<UUID> completedWithSuccessor = completed.flatMap(gateId -> {
            if (!passed) return Mono.just(gateId);
            return database.sql("""
                    INSERT INTO push_quality_golden_working_successors (
                        id, readiness_gate_id, project_id, program_id,
                        golden_dataset_id, dataset_revision_id, evaluator_code,
                        evaluator_version_id, profile_publication_id,
                        candidate_hash, created_at, updated_at, candidate_dataset_id
                    )
                    SELECT md5('golden-working-successor-v1:' || gate.id::text)::uuid,
                           gate.id, gate.project_id, gate.program_id,
                           gate.golden_dataset_id, gate.dataset_revision_id,
                           gate.evaluator_code, gate.evaluator_version_id,
                           gate.profile_publication_id,
                           encode(digest(convert_to(jsonb_build_object(
                               'schemaVersion', 'golden-working-successor-v1',
                               'readinessGateId', gate.id,
                               'datasetRevisionId', gate.dataset_revision_id,
                               'datasetContentSha256', gate.dataset_content_sha256,
                               'evaluatorCode', gate.evaluator_code,
                               'evaluatorVersionId', gate.evaluator_version_id,
                               'profilePublicationId', gate.profile_publication_id
                           )::text, 'UTF8'), 'sha256'), 'hex'),
                           :createdAt, :createdAt, gate.golden_dataset_id
                      FROM push_quality_golden_working_revision_gates gate
                     WHERE gate.id = :gateId AND gate.state = 'READINESS_PASSED'
                    ON CONFLICT (readiness_gate_id) DO NOTHING
                    """)
                .bind("gateId", gateId).bind("createdAt", at(completedAt))
                .fetch().rowsUpdated().thenReturn(gateId);
        });
        return transactions.transactional(completedWithSuccessor.flatMap(this::loadView));
    }

    @Override
    public Mono<View> find(UUID projectId, UUID goldenDatasetId, UUID datasetRevisionId) {
        return database.sql("""
                SELECT gate.*, successor.id AS successor_id,
                       successor.candidate_hash AS successor_candidate_hash,
                       successor.state AS successor_state,
                       successor.control_dataset_id AS successor_control_dataset_id,
                       successor.control_revision_id AS successor_control_revision_id,
                       successor.control_run_id AS successor_control_run_id,
                       successor.isolation_evidence_hash AS successor_isolation_hash,
                       successor.decision AS successor_decision,
                       successor.failure_code AS successor_failure_code,
                       successor.released_revision_id AS successor_released_revision_id,
                       successor.released_content_sha256 AS successor_released_sha256,
                       successor.release_hash AS successor_release_hash,
                       successor.revision AS successor_revision,
                       successor.created_at AS successor_created_at,
                       successor.updated_at AS successor_updated_at,
                       successor.completed_at AS successor_completed_at
                  FROM push_quality_golden_working_revision_gates gate
                  LEFT JOIN push_quality_golden_working_successors successor
                    ON successor.readiness_gate_id = gate.id
                 WHERE gate.project_id = :projectId
                   AND gate.golden_dataset_id = :datasetId
                   AND gate.dataset_revision_id = :revisionId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", goldenDatasetId)
            .bind("revisionId", datasetRevisionId)
            .map((row, ignored) -> view(row)).one();
    }

    private Mono<View> loadView(UUID gateId) {
        return database.sql("""
                SELECT gate.*, successor.id AS successor_id,
                       successor.candidate_hash AS successor_candidate_hash,
                       successor.state AS successor_state,
                       successor.control_dataset_id AS successor_control_dataset_id,
                       successor.control_revision_id AS successor_control_revision_id,
                       successor.control_run_id AS successor_control_run_id,
                       successor.isolation_evidence_hash AS successor_isolation_hash,
                       successor.decision AS successor_decision,
                       successor.failure_code AS successor_failure_code,
                       successor.released_revision_id AS successor_released_revision_id,
                       successor.released_content_sha256 AS successor_released_sha256,
                       successor.release_hash AS successor_release_hash,
                       successor.revision AS successor_revision,
                       successor.created_at AS successor_created_at,
                       successor.updated_at AS successor_updated_at,
                       successor.completed_at AS successor_completed_at
                  FROM push_quality_golden_working_revision_gates gate
                  LEFT JOIN push_quality_golden_working_successors successor
                    ON successor.readiness_gate_id = gate.id
                 WHERE gate.id = :gateId
                """)
            .bind("gateId", gateId).map((row, ignored) -> view(row)).one();
    }

    private View view(Row row) {
        String summaryJson = row.get("readiness_summary", String.class);
        return new View(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "program_id", UUID.class), required(row, "golden_dataset_id", UUID.class),
            required(row, "dataset_revision_id", UUID.class),
            required(row, "dataset_revision", Long.class),
            required(row, "dataset_content_sha256", String.class),
            required(row, "evaluator_code", String.class),
            required(row, "evaluator_version_id", UUID.class),
            required(row, "profile_publication_id", UUID.class),
            required(row, "test_run_id", UUID.class), State.valueOf(required(row, "state", String.class)),
            row.get("failure_code", String.class),
            summaryJson == null ? null : readSummary(summaryJson),
            required(row, "revision", Long.class), instant(row, "created_at"),
            instant(row, "updated_at"), nullableInstant(row, "completed_at"),
            successor(row)
        );
    }

    private static Successor successor(Row row) {
        UUID id = row.get("successor_id", UUID.class);
        if (id == null) return null;
        return new Successor(
            id, required(row, "successor_candidate_hash", String.class),
            SuccessorState.valueOf(required(row, "successor_state", String.class)),
            row.get("successor_control_dataset_id", UUID.class),
            row.get("successor_control_revision_id", UUID.class),
            row.get("successor_control_run_id", UUID.class),
            row.get("successor_isolation_hash", String.class),
            row.get("successor_decision", String.class),
            row.get("successor_failure_code", String.class),
            row.get("successor_released_revision_id", UUID.class),
            row.get("successor_released_sha256", String.class),
            row.get("successor_release_hash", String.class),
            required(row, "successor_revision", Long.class),
            instant(row, "successor_created_at"), instant(row, "successor_updated_at"),
            nullableInstant(row, "successor_completed_at")
        );
    }

    private JsonNode json(String value) {
        if (value == null) return null;
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("GOLDEN_WORKING_GATE_METRICS_INVALID", error);
        }
    }

    private Summary readSummary(String value) {
        try {
            return mapper.readValue(value, Summary.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("GOLDEN_WORKING_GATE_SUMMARY_INVALID", error);
        }
    }

    private String write(Summary value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("GOLDEN_WORKING_GATE_SUMMARY_INVALID", error);
        }
    }

    private static int number(Row row, String column) {
        Number value = required(row, column, Number.class);
        return value.intValue();
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
