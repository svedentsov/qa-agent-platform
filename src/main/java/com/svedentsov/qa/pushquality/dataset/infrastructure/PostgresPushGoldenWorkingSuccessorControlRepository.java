package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort;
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
public class PostgresPushGoldenWorkingSuccessorControlRepository
    implements PushGoldenWorkingSuccessorControlPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenWorkingSuccessorControlRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager manager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(manager, "manager")
        );
    }

    @Override
    public Mono<Claimed> claimNext(String ownerId, Duration leaseDuration) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(leaseDuration, "leaseDuration");
        if (ownerId.isBlank() || leaseDuration.isZero() || leaseDuration.isNegative()) {
            return Mono.error(new IllegalArgumentException("Invalid successor control lease"));
        }
        Mono<UUID> claim = database.sql("""
                WITH candidate AS (
                    SELECT successor.id
                      FROM push_quality_golden_working_successors successor
                      LEFT JOIN push_quality_golden_working_control_isolation_receipts receipt
                        ON receipt.successor_id = successor.id
                      LEFT JOIN push_quality_dataset_test_runs run
                        ON run.id = successor.control_run_id
                     WHERE (successor.lease_until IS NULL
                            OR successor.lease_until <= clock_timestamp())
                       AND (
                           (successor.state IN ('CONTROL_PENDING', 'CONTROL_PREPARING') AND EXISTS (
                               SELECT 1
                                 FROM push_quality_golden_control_isolation_receipts reusable
                                 JOIN push_evaluator_quality_dataset_revision_evidence revision
                                   ON revision.id = reusable.control_revision_id
                                  AND revision.project_id = reusable.project_id
                                  AND revision.dataset_id = reusable.control_dataset_id
                                  AND revision.purpose = 'HELD_OUT'
                                  AND revision.contamination_status = 'CLEAN'
                                  AND revision.item_count >= 120
                                WHERE reusable.project_id = successor.project_id
                                  AND reusable.golden_dataset_id = successor.golden_dataset_id
                           ))
                           OR (successor.state = 'CONTROL_PREPARING'
                               AND receipt.id IS NOT NULL)
                           OR (successor.state = 'CONTROL_RUNNING'
                               AND run.status IN ('COMPLETED', 'PARTIAL', 'FAILED'))
                           OR successor.state = 'CONTROL_PASSED'
                       )
                     ORDER BY successor.updated_at, successor.id
                     FOR UPDATE OF successor SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_quality_golden_working_successors successor
                   SET state = CASE WHEN successor.state = 'CONTROL_PENDING'
                                    THEN 'CONTROL_PREPARING' ELSE successor.state END,
                       owner_id = :ownerId,
                       fence_generation = successor.fence_generation + 1,
                       lease_until = clock_timestamp()
                           + (:leaseSeconds * interval '1 second'),
                       revision = successor.revision + 1,
                       updated_at = clock_timestamp()
                  FROM candidate
                 WHERE successor.id = candidate.id
                RETURNING successor.id
                """)
            .bind("ownerId", ownerId)
            .bind("leaseSeconds", leaseDuration.toSeconds())
            .map((row, ignored) -> required(row, "id", UUID.class)).one();
        return transactions.transactional(claim.flatMap(id ->
            pinControlRevision(id).then(load(id)).switchIfEmpty(fenced())));
    }

    private Mono<Void> pinControlRevision(UUID successorId) {
        return database.sql("""
                UPDATE push_quality_golden_working_successors successor
                   SET control_dataset_id = selected.control_dataset_id,
                       control_revision_id = selected.control_revision_id,
                       revision = successor.revision + 1,
                       updated_at = clock_timestamp()
                  FROM (
                    SELECT current.id, reusable.control_dataset_id,
                           reusable.control_revision_id
                      FROM push_quality_golden_working_successors current
                      CROSS JOIN LATERAL (
                        SELECT proof.control_dataset_id, proof.control_revision_id
                          FROM push_quality_golden_control_isolation_receipts proof
                          JOIN push_evaluator_quality_dataset_revision_evidence revision
                            ON revision.id = proof.control_revision_id
                           AND revision.project_id = proof.project_id
                           AND revision.dataset_id = proof.control_dataset_id
                           AND revision.purpose = 'HELD_OUT'
                           AND revision.contamination_status = 'CLEAN'
                           AND revision.content_sha256 = proof.control_content_hash
                           AND revision.item_count = proof.item_count
                           AND revision.item_count >= 120
                         WHERE proof.project_id = current.project_id
                           AND proof.golden_dataset_id = current.golden_dataset_id
                         ORDER BY proof.audited_at DESC, proof.id DESC
                         LIMIT 1
                      ) reusable
                     WHERE current.id = :id
                       AND current.state = 'CONTROL_PREPARING'
                       AND current.control_revision_id IS NULL
                  ) selected
                 WHERE successor.id = selected.id
                """)
            .bind("id", successorId).fetch().rowsUpdated().then();
    }

    private Mono<Claimed> load(UUID successorId) {
        return database.sql("""
                SELECT successor.*,
                       candidate_revision.content_sha256 AS candidate_content_sha256,
                       lead.participant_user_id AS actor_id,
                       plan.profile_binding_snapshot::text AS profile_binding,
                       coalesce(receipt.control_dataset_id,
                                reusable.control_dataset_id) AS selected_control_dataset_id,
                       coalesce(receipt.control_revision_id,
                                reusable.control_revision_id) AS selected_control_revision_id,
                       coalesce(receipt.control_content_sha256,
                                reusable.control_content_hash) AS selected_control_sha256,
                       coalesce(receipt.item_count,
                                reusable.item_count) AS selected_control_item_count,
                       receipt.evidence_hash AS selected_isolation_hash
                  FROM push_quality_golden_working_successors successor
                  JOIN push_quality_golden_datasets golden
                    ON golden.id = successor.golden_dataset_id
                   AND golden.project_id = successor.project_id
                  JOIN push_quality_dataset_revisions candidate_revision
                    ON candidate_revision.id = successor.dataset_revision_id
                   AND candidate_revision.project_id = successor.project_id
                   AND candidate_revision.dataset_id = successor.candidate_dataset_id
                  JOIN push_quality_golden_evaluator_plans plan
                    ON plan.id = golden.evaluator_plan_id
                   AND plan.project_id = golden.project_id
                   AND plan.program_id = golden.program_id
                   AND plan.evaluator_code = successor.evaluator_code
                   AND plan.evaluator_version_id = successor.evaluator_version_id
                  JOIN push_quality_golden_dataset_participants lead
                    ON lead.golden_dataset_id = golden.id
                   AND lead.project_id = golden.project_id
                   AND lead.evaluator_code = golden.evaluator_code
                   AND lead.participant_role = 'QA_LEAD'
                   AND lead.revoked_at IS NULL
                  LEFT JOIN push_quality_golden_working_control_isolation_receipts receipt
                    ON receipt.successor_id = successor.id
                  LEFT JOIN LATERAL (
                    SELECT old.control_dataset_id, old.control_revision_id,
                           old.control_content_hash, old.item_count
                      FROM push_quality_golden_control_isolation_receipts old
                      JOIN push_evaluator_quality_dataset_revision_evidence revision
                        ON revision.id = old.control_revision_id
                       AND revision.project_id = old.project_id
                       AND revision.dataset_id = old.control_dataset_id
                       AND revision.purpose = 'HELD_OUT'
                       AND revision.contamination_status = 'CLEAN'
                       AND revision.content_sha256 = old.control_content_hash
                       AND revision.item_count = old.item_count
                     WHERE old.project_id = successor.project_id
                       AND old.golden_dataset_id = successor.golden_dataset_id
                       AND old.control_dataset_id = successor.control_dataset_id
                       AND old.control_revision_id = successor.control_revision_id
                     ORDER BY old.audited_at DESC, old.id DESC
                     LIMIT 1
                  ) reusable ON TRUE
                 WHERE successor.id = :successorId
                """)
            .bind("successorId", successorId)
            .map((row, ignored) -> new Claimed(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "program_id", UUID.class),
                required(row, "golden_dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "candidate_content_sha256", String.class),
                required(row, "candidate_hash", String.class),
                required(row, "evaluator_code", String.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "profile_publication_id", UUID.class),
                required(row, "actor_id", UUID.class),
                json(required(row, "profile_binding", String.class)),
                required(row, "selected_control_dataset_id", UUID.class),
                required(row, "selected_control_revision_id", UUID.class),
                required(row, "selected_control_sha256", String.class),
                number(row, "selected_control_item_count"),
                row.get("control_run_id", UUID.class),
                row.get("selected_isolation_hash", String.class),
                required(row, "state", String.class),
                required(row, "fence_generation", Long.class)
            )).one();
    }

    @Override
    public Mono<Void> sealIsolation(
        Claimed claimed,
        String ownerId,
        IsolationReceipt receipt
    ) {
        Mono<Long> insert = database.sql("""
                INSERT INTO push_quality_golden_working_control_isolation_receipts (
                    id, successor_id, project_id, golden_dataset_id,
                    evaluator_code, evaluator_version_id, profile_publication_id,
                    control_dataset_id, control_revision_id, control_content_sha256,
                    item_count, binding_canonical_json, binding_hash,
                    evidence_canonical_json, evidence_hash, reference_scope_hash,
                    request_hash, audited_by, audited_at
                ) VALUES (
                    :id, :successorId, :projectId, :goldenDatasetId,
                    :evaluatorCode, :evaluatorVersionId, :publicationId,
                    :controlDatasetId, :controlRevisionId, :controlSha,
                    :itemCount, :bindingJson, :bindingHash,
                    :evidenceJson, :evidenceHash, :referenceScopeHash,
                    :requestHash, :ownerId, :auditedAt
                ) ON CONFLICT (successor_id) DO NOTHING
                """)
            .bind("id", receipt.id()).bind("successorId", claimed.successorId())
            .bind("projectId", claimed.projectId())
            .bind("goldenDatasetId", claimed.goldenDatasetId())
            .bind("evaluatorCode", claimed.evaluatorCode())
            .bind("evaluatorVersionId", claimed.evaluatorVersionId())
            .bind("publicationId", claimed.profilePublicationId())
            .bind("controlDatasetId", claimed.controlDatasetId())
            .bind("controlRevisionId", claimed.controlRevisionId())
            .bind("controlSha", claimed.controlContentSha256())
            .bind("itemCount", claimed.controlItemCount())
            .bind("bindingJson", receipt.bindingCanonicalJson())
            .bind("bindingHash", receipt.bindingHash())
            .bind("evidenceJson", receipt.evidenceCanonicalJson())
            .bind("evidenceHash", receipt.evidenceHash())
            .bind("referenceScopeHash", receipt.referenceScopeHash())
            .bind("requestHash", receipt.requestHash())
            .bind("ownerId", ownerId).bind("auditedAt", at(receipt.auditedAt()))
            .fetch().rowsUpdated();
        Mono<Long> update = database.sql("""
                UPDATE push_quality_golden_working_successors
                   SET control_dataset_id = :controlDatasetId,
                       control_revision_id = :controlRevisionId,
                       isolation_evidence_hash = :evidenceHash,
                       revision = revision + 1,
                       updated_at = :auditedAt
                 WHERE id = :successorId AND state = 'CONTROL_PREPARING'
                   AND owner_id = :ownerId AND fence_generation = :fenceGeneration
                   AND lease_until > clock_timestamp()
                   AND (control_revision_id IS NULL
                        OR control_revision_id = :controlRevisionId)
                """)
            .bind("controlDatasetId", claimed.controlDatasetId())
            .bind("controlRevisionId", claimed.controlRevisionId())
            .bind("evidenceHash", receipt.evidenceHash())
            .bind("auditedAt", at(receipt.auditedAt()))
            .bind("successorId", claimed.successorId()).bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration())
            .fetch().rowsUpdated();
        return transactions.transactional(insert.then(update)
            .filter(count -> count == 1)
            .switchIfEmpty(fenced())).then();
    }

    @Override
    public Mono<Void> attachRun(
        Claimed claimed,
        String ownerId,
        UUID controlRunId,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_golden_working_successors
                   SET control_run_id = :runId, state = 'CONTROL_RUNNING',
                       owner_id = NULL, lease_until = NULL,
                       revision = revision + 1, updated_at = :now
                 WHERE id = :successorId AND state = 'CONTROL_PREPARING'
                   AND owner_id = :ownerId AND fence_generation = :fenceGeneration
                   AND lease_until > clock_timestamp()
                   AND isolation_evidence_hash IS NOT NULL
                   AND (control_run_id IS NULL OR control_run_id = :runId)
                """)
            .bind("runId", controlRunId).bind("now", at(now))
            .bind("successorId", claimed.successorId()).bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration())
            .fetch().rowsUpdated().filter(count -> count == 1)
            .switchIfEmpty(fenced()).then();
    }

    @Override
    public Mono<Void> finish(
        Claimed claimed,
        String ownerId,
        boolean passed,
        String failureCode,
        Instant completedAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_quality_golden_working_successors
                   SET state = :state, decision = :decision,
                       failure_code = :failureCode,
                       owner_id = NULL, lease_until = NULL,
                       revision = revision + 1,
                       updated_at = :completedAt, completed_at = :completedAt
                 WHERE id = :successorId AND state = 'CONTROL_RUNNING'
                   AND owner_id = :ownerId AND fence_generation = :fenceGeneration
                   AND lease_until > clock_timestamp()
                """)
            .bind("state", passed ? "CONTROL_PASSED" : "CONTROL_FAILED")
            .bind("decision", passed ? "APPROVED" : "REJECTED")
            .bind("completedAt", at(completedAt))
            .bind("successorId", claimed.successorId()).bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration());
        statement = failureCode == null
            ? statement.bindNull("failureCode", String.class)
            : statement.bind("failureCode", failureCode);
        return statement.fetch().rowsUpdated().filter(count -> count == 1)
            .switchIfEmpty(fenced()).then();
    }

    @Override
    public Mono<Void> release(
        Claimed claimed,
        String ownerId,
        ReleaseReceipt receipt
    ) {
        Mono<Long> insert = database.sql("""
                INSERT INTO push_quality_golden_working_release_receipts (
                    id, successor_id, project_id, golden_dataset_id,
                    dataset_revision_id, content_sha256, candidate_hash,
                    evaluator_code, evaluator_version_id, profile_publication_id,
                    control_dataset_id, control_revision_id, control_run_id,
                    isolation_evidence_hash, release_canonical_json, release_hash,
                    released_by, fence_generation, released_at
                ) VALUES (
                    :id, :successorId, :projectId, :goldenDatasetId,
                    :revisionId, :contentSha, :candidateHash,
                    :evaluatorCode, :evaluatorVersionId, :publicationId,
                    :controlDatasetId, :controlRevisionId, :controlRunId,
                    :isolationHash, :releaseJson, :releaseHash,
                    :ownerId, :fenceGeneration, :releasedAt
                ) ON CONFLICT (successor_id) DO NOTHING
                """)
            .bind("id", receipt.id()).bind("successorId", claimed.successorId())
            .bind("projectId", claimed.projectId())
            .bind("goldenDatasetId", claimed.goldenDatasetId())
            .bind("revisionId", claimed.candidateRevisionId())
            .bind("contentSha", claimed.candidateContentSha256())
            .bind("candidateHash", claimed.candidateHash())
            .bind("evaluatorCode", claimed.evaluatorCode())
            .bind("evaluatorVersionId", claimed.evaluatorVersionId())
            .bind("publicationId", claimed.profilePublicationId())
            .bind("controlDatasetId", claimed.controlDatasetId())
            .bind("controlRevisionId", claimed.controlRevisionId())
            .bind("controlRunId", claimed.controlRunId())
            .bind("isolationHash", claimed.isolationEvidenceHash())
            .bind("releaseJson", receipt.releaseCanonicalJson())
            .bind("releaseHash", receipt.releaseHash())
            .bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration())
            .bind("releasedAt", at(receipt.releasedAt()))
            .fetch().rowsUpdated();
        Mono<Long> publish = database.sql("""
                UPDATE push_quality_golden_datasets golden
                   SET status = 'PUBLISHED', contamination_status = 'CLEAN',
                       published_dataset_id = (SELECT dataset_id FROM push_quality_dataset_revisions
                           WHERE id = :revisionId AND project_id = :projectId),
                       published_revision_id = :revisionId,
                       published_release_hash = :releaseHash,
                       aggregate_revision = golden.aggregate_revision + 1,
                       updated_by = :ownerId, updated_at = :releasedAt,
                       published_at = :releasedAt
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_working_release_receipts receipt
                        WHERE receipt.successor_id = :successorId
                          AND receipt.release_hash = :releaseHash
                   )
                """)
            .bind("revisionId", claimed.candidateRevisionId())
            .bind("releaseHash", receipt.releaseHash())
            .bind("ownerId", ownerId).bind("releasedAt", at(receipt.releasedAt()))
            .bind("goldenDatasetId", claimed.goldenDatasetId())
            .bind("projectId", claimed.projectId())
            .bind("successorId", claimed.successorId())
            .fetch().rowsUpdated();
        Mono<Long> complete = database.sql("""
                UPDATE push_quality_golden_working_successors
                   SET state = 'RELEASED', release_hash = :releaseHash,
                       released_revision_id = dataset_revision_id,
                       released_content_sha256 = :contentSha,
                       owner_id = NULL, lease_until = NULL,
                       revision = revision + 1, updated_at = :releasedAt,
                       completed_at = :releasedAt
                 WHERE id = :successorId AND state = 'CONTROL_PASSED'
                   AND owner_id = :ownerId AND fence_generation = :fenceGeneration
                   AND lease_until > clock_timestamp()
                """)
            .bind("releaseHash", receipt.releaseHash())
            .bind("contentSha", claimed.candidateContentSha256())
            .bind("releasedAt", at(receipt.releasedAt()))
            .bind("successorId", claimed.successorId()).bind("ownerId", ownerId)
            .bind("fenceGeneration", claimed.fenceGeneration())
            .fetch().rowsUpdated();
        return transactions.transactional(
                insert.filter(count -> count == 1).switchIfEmpty(fenced())
                    .then(publish.filter(count -> count == 1).switchIfEmpty(fenced()))
                    .then(complete.filter(count -> count == 1).switchIfEmpty(fenced()))
            ).then();
    }

    private JsonNode json(String value) {
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("GOLDEN_WORKING_CONTROL_BINDING_INVALID", error);
        }
    }

    private static <T> Mono<T> fenced() {
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.CONFLICT,
            "GOLDEN_WORKING_CONTROL_OWNER_FENCED"
        ));
    }

    private static int number(Row row, String column) {
        return required(row, column, Number.class).intValue();
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
