package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenControlIsolationPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Supplier;

@Repository
public class PostgresPushGoldenControlIsolationRepository implements PushGoldenControlIsolationPort {
    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenControlIsolationRepository(DatabaseClient database,
        ReactiveTransactionManager manager) {
        this.database = database;
        this.transactions = TransactionalOperator.create(manager);
    }

    @Override
    public <T> Mono<T> inProjectIsolationTransaction(UUID projectId, Supplier<Mono<T>> work) {
        return transactions.transactional(database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-dataset-import-project:' || :projectId::TEXT, 769))
                """).bind("projectId", projectId).fetch().rowsUpdated()
            .then(Mono.defer(work)));
    }

    @Override
    public Mono<Receipt> find(UUID projectId, UUID controlRevisionId) {
        return database.sql("""
                SELECT * FROM push_quality_golden_control_isolation_receipts
                 WHERE project_id = :projectId AND control_revision_id = :revisionId
                """).bind("projectId", projectId).bind("revisionId", controlRevisionId)
            .map((row, metadata) -> receipt(row)).one();
    }

    @Override
    public Mono<Receipt> seal(Seal command) {
        return database.sql("""
                INSERT INTO push_quality_golden_control_isolation_receipts (
                    id, project_id, golden_dataset_id, candidate_id, evaluator_code,
                    anchor_evaluator_version_id, control_dataset_id, control_revision_id,
                    control_content_hash, item_count, binding_canonical_json, binding_hash,
                    evidence_canonical_json, evidence_hash, reference_scope_hash,
                    request_hash, idempotency_key_hash, audited_by, audited_at
                ) VALUES (
                    :id, :projectId, :goldenDatasetId, :candidateId, :evaluatorCode,
                    :anchorId, :controlDatasetId, :controlRevisionId, :contentHash,
                    :itemCount, :bindingJson, :bindingHash, :evidenceJson, :evidenceHash,
                    :referenceScopeHash, :requestHash, :keyHash, :actor, :now
                ) RETURNING *
                """).bind("id", command.id()).bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId()).bind("candidateId", command.candidateId())
            .bind("evaluatorCode", command.evaluatorCode()).bind("anchorId", command.anchorEvaluatorVersionId())
            .bind("controlDatasetId", command.controlDatasetId()).bind("controlRevisionId", command.controlRevisionId())
            .bind("contentHash", command.controlContentHash()).bind("itemCount", command.itemCount())
            .bind("bindingJson", command.bindingCanonicalJson()).bind("bindingHash", command.bindingHash())
            .bind("evidenceJson", command.evidenceCanonicalJson()).bind("evidenceHash", command.evidenceHash())
            .bind("referenceScopeHash", command.referenceScopeHash()).bind("requestHash", command.requestHash())
            .bind("keyHash", command.idempotencyKeyHash()).bind("actor", command.actor())
            .bind("now", OffsetDateTime.ofInstant(command.auditedAt(), ZoneOffset.UTC))
            .map((row, metadata) -> receipt(row)).one();
    }

    private static Receipt receipt(Row row) {
        return new Receipt(row.get("id", UUID.class), row.get("project_id", UUID.class),
            row.get("golden_dataset_id", UUID.class), row.get("candidate_id", UUID.class),
            row.get("control_dataset_id", UUID.class), row.get("control_revision_id", UUID.class),
            row.get("control_content_hash", String.class), row.get("binding_hash", String.class),
            row.get("reference_scope_hash", String.class), row.get("evidence_hash", String.class),
            row.get("request_hash", String.class), "CLEAN",
            row.get("audited_at", OffsetDateTime.class).toInstant(), false);
    }
}
