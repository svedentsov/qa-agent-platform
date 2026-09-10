package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBuilder;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenIsolationEvidenceRepository implements PushGoldenIsolationEvidencePort {
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenIsolationEvidenceRepository(DatabaseClient database, ObjectMapper mapper,
        ReactiveTransactionManager transactionManager) {
        this.database = Objects.requireNonNull(database);
        this.mapper = Objects.requireNonNull(mapper);
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Mono<PushGoldenIsolationEvidence> find(UUID projectId, String fullContentHash, String version) {
        return database.sql("""
            SELECT evidence.evidence_json
              FROM push_quality_golden_isolation_evidence evidence
             WHERE evidence.project_id=:project AND evidence.full_content_hash=:hash
               AND evidence.algorithm_bundle_version=:version
               AND EXISTS (SELECT 1 FROM push_content_revisions original
                    WHERE original.project_id=evidence.project_id AND original.content_hash=evidence.full_content_hash)
            """).bind("project", projectId).bind("hash", fullContentHash).bind("version", version)
            .map((row, ignored) -> decode(row.get("evidence_json"))).one();
    }

    @Override
    public Mono<PushGoldenIsolationEvidence> store(PushGoldenIsolationEvidence evidence) {
        return transactions.transactional(Mono.defer(() -> {
            var verified = verified(evidence);
            return lockOriginal(verified).then(insert(verified, "OPERATIONAL_INGESTION"));
        }));
    }

    private Mono<Void> lockOriginal(PushGoldenIsolationEvidence evidence) {
        return database.sql("""
            SELECT id FROM push_content_revisions
             WHERE project_id=:project AND content_hash=:hash
             ORDER BY id LIMIT 1 FOR KEY SHARE
            """).bind("project", evidence.projectId()).bind("hash", evidence.fullContentHash())
            .map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_ISOLATION_HISTORICAL_CONTENT_NOT_FOUND"))).then();
    }

    private Mono<PushGoldenIsolationEvidence> insert(PushGoldenIsolationEvidence evidence, String provenanceKind) {
        var payload = mapper.createObjectNode().put("projectId", evidence.projectId().toString())
            .put("fullContentHash", evidence.fullContentHash()).put("algorithmBundleVersion", evidence.algorithmBundleVersion())
            .put("evidenceHash", evidence.evidenceHash());
        payload.set("full", mapper.valueToTree(evidence.full()));
        payload.set("push", mapper.valueToTree(evidence.push()));
        payload.set("insight", mapper.valueToTree(evidence.insight()));
        return database.sql("""
            INSERT INTO push_quality_golden_isolation_evidence(project_id,full_content_hash,
                algorithm_bundle_version,evidence_hash,evidence_json,provenance_kind)
            VALUES(:project,:hash,:version,:digest,:payload,:provenance)
            ON CONFLICT(project_id,full_content_hash,algorithm_bundle_version) DO NOTHING
            """).bind("project", evidence.projectId()).bind("hash", evidence.fullContentHash())
            .bind("version", evidence.algorithmBundleVersion()).bind("digest", evidence.evidenceHash())
            .bind("provenance", provenanceKind)
            .bind("payload", json.write(payload, "isolation_evidence")).fetch().rowsUpdated()
            .then(find(evidence.projectId(), evidence.fullContentHash(), evidence.algorithmBundleVersion()))
            .switchIfEmpty(Mono.error(conflict("GOLDEN_ISOLATION_EVIDENCE_WRITE_FAILED")))
            .flatMap(stored -> stored.equals(evidence) ? Mono.just(stored)
                : Mono.error(conflict("GOLDEN_ISOLATION_EVIDENCE_IMMUTABLE_CONFLICT")));
    }

    @Override
    public Mono<BackfillReceipt> storeBackfill(BackfillCommand command) {
        return transactions.transactional(Mono.defer(() -> {
            if (command.evidence().isEmpty() || command.evidence().size() > 100) {
                return Mono.error(conflict("GOLDEN_ISOLATION_BACKFILL_BATCH_INVALID"));
            }
            for (var evidence : command.evidence()) {
                verified(evidence);
                if (!command.projectId().equals(evidence.projectId())
                    || !PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION.equals(evidence.algorithmBundleVersion())) {
                    return Mono.error(conflict("GOLDEN_ISOLATION_EVIDENCE_SCOPE_MISMATCH"));
                }
            }
            String scope = command.projectId() + "|" + command.goldenDatasetId() + "|" + command.idempotencyKeyHash();
            return database.sql("SELECT pg_advisory_xact_lock(hashtextextended(:scope,0))")
                .bind("scope", scope).fetch().all().then()
                .then(database.sql("""
                    SELECT evaluator_code FROM push_quality_golden_datasets
                     WHERE id=:dataset AND project_id=:project AND source_cutoff_at=:cutoff FOR SHARE
                    """).bind("dataset", command.goldenDatasetId()).bind("project", command.projectId())
                    .bind("cutoff", command.sourceCutoffAt().atOffset(ZoneOffset.UTC))
                    .map((row, ignored) -> row.get("evaluator_code", String.class)).one()
                    .switchIfEmpty(Mono.error(conflict("GOLDEN_ISOLATION_DATASET_SCOPE_CHANGED"))))
                .flatMap(evaluator -> Flux.fromIterable(command.evidence())
                    .concatMap(evidence -> lockHistoricalRun(command, evidence)).then()
                    .then(storedReceipt(command))
                    .switchIfEmpty(Mono.defer(() -> Flux.fromIterable(command.evidence())
                        .concatMap(value -> insert(value, "BACKFILL_FROM_ORIGINAL_FIELDS")).then(recordReceipt(command, evaluator)))));
        }));
    }

    private Mono<Void> lockHistoricalRun(BackfillCommand command, PushGoldenIsolationEvidence evidence) {
        return database.sql("""
            SELECT original.id FROM push_content_revisions original
            JOIN push_evaluation_rows operational ON operational.project_id=original.project_id
                AND operational.origin_row_id=original.origin_row_id AND operational.content_hash=original.content_hash
            WHERE original.project_id=:project AND original.content_hash=:hash AND original.created_at<=:cutoff
            ORDER BY original.id,operational.id LIMIT 1 FOR KEY SHARE OF original,operational
            """).bind("project", command.projectId()).bind("hash", evidence.fullContentHash())
            .bind("cutoff", command.sourceCutoffAt().atOffset(ZoneOffset.UTC))
            .map((row, ignored) -> row.get("id", UUID.class)).one()
            .switchIfEmpty(Mono.error(conflict("GOLDEN_ISOLATION_HISTORICAL_RUN_SCOPE_MISMATCH"))).then();
    }

    private Mono<BackfillReceipt> storedReceipt(BackfillCommand command) {
        return database.sql("""
            SELECT request_fingerprint,algorithm_bundle_version,matched_content_hashes,recorded_at,
                provenance_kind,actor_user_id,correlation_id
            FROM push_quality_golden_isolation_backfills
            WHERE project_id=:project AND golden_dataset_id=:dataset AND idempotency_key_hash=:key
            """).bind("project", command.projectId()).bind("dataset", command.goldenDatasetId())
            .bind("key", command.idempotencyKeyHash()).map((row, ignored) -> {
                if (!command.requestFingerprint().equals(row.get("request_fingerprint", String.class))
                    || !command.actorUserId().equals(row.get("actor_user_id", UUID.class))) {
                    throw conflict("GOLDEN_ISOLATION_BACKFILL_IDEMPOTENCY_CONFLICT");
                }
                return new BackfillReceipt(command.projectId(), command.goldenDatasetId(), "MATCHED_HISTORICAL_CONTENT_HASH",
                    RETENTION_KIND, row.get("algorithm_bundle_version", String.class),
                    json.readStringList(row.get("matched_content_hashes"), "matched_content_hashes"),
                    row.get("recorded_at", OffsetDateTime.class).toInstant(), true,
                    row.get("provenance_kind", String.class),row.get("actor_user_id", UUID.class),row.get("correlation_id", UUID.class));
            }).one();
    }

    private Mono<BackfillReceipt> recordReceipt(BackfillCommand command, String evaluator) {
        var hashes = command.evidence().stream().map(PushGoldenIsolationEvidence::fullContentHash).toList();
        return database.sql("""
            INSERT INTO push_quality_golden_isolation_backfills(project_id,golden_dataset_id,evaluator_code,
                idempotency_key_hash,request_fingerprint,algorithm_bundle_version,matched_content_hashes,actor_user_id,correlation_id)
            VALUES(:project,:dataset,:evaluator,:key,:fingerprint,:version,:hashes,:actor,:correlation) RETURNING recorded_at
            """).bind("project", command.projectId()).bind("dataset", command.goldenDatasetId()).bind("evaluator", evaluator)
            .bind("key", command.idempotencyKeyHash()).bind("fingerprint", command.requestFingerprint())
            .bind("version", PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION)
            .bind("hashes", json.write(hashes, "matched_content_hashes"))
            .bind("actor", command.actorUserId()).bind("correlation", command.correlationId())
            .map((row, ignored) -> new BackfillReceipt(command.projectId(), command.goldenDatasetId(),
                "MATCHED_HISTORICAL_CONTENT_HASH", RETENTION_KIND, PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION,
                hashes, row.get("recorded_at", OffsetDateTime.class).toInstant(), false,
                "BACKFILL_FROM_ORIGINAL_FIELDS", command.actorUserId(), command.correlationId())).one();
    }

    @Override
    public Flux<Coverage> coverage(UUID projectId, UUID datasetId, String version, String afterHash, int limit) {
        return database.sql("""
            SELECT DISTINCT original.content_hash, evidence.evidence_hash IS NOT NULL AS covered
              FROM push_quality_golden_datasets dataset
              JOIN push_content_revisions original ON original.project_id=dataset.project_id
                  AND original.created_at<=dataset.source_cutoff_at
              JOIN push_evaluation_rows operational ON operational.project_id=original.project_id
                  AND operational.origin_row_id=original.origin_row_id AND operational.content_hash=original.content_hash
              LEFT JOIN push_quality_golden_isolation_evidence evidence ON evidence.project_id=original.project_id
                  AND evidence.full_content_hash=original.content_hash AND evidence.algorithm_bundle_version=:version
             WHERE dataset.project_id=:project AND dataset.id=:dataset AND original.content_hash>:after
             ORDER BY original.content_hash LIMIT :limit
            """).bind("project", projectId).bind("dataset", datasetId).bind("version", version)
            .bind("after", afterHash == null ? "" : afterHash).bind("limit", limit)
            .map((row, ignored) -> new Coverage(row.get("content_hash", String.class),
                Boolean.TRUE.equals(row.get("covered", Boolean.class)), version)).all();
    }

    private PushGoldenIsolationEvidence decode(Object raw) {
        try { return verified(mapper.treeToValue(json.read(raw, "isolation_evidence"), PushGoldenIsolationEvidence.class)); }
        catch (Exception invalid) { throw conflict("GOLDEN_ISOLATION_EVIDENCE_INVALID"); }
    }

    private static PushGoldenIsolationEvidence verified(PushGoldenIsolationEvidence evidence) {
        try { return PushGoldenIsolationEvidenceBuilder.verify(evidence); }
        catch (IllegalArgumentException invalid) { throw conflict("GOLDEN_ISOLATION_EVIDENCE_INVALID"); }
    }

    private static PushQualityFailure conflict(String code) { return new PushQualityFailure(CONFLICT, code); }
}
