package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenCorpusPort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenCorpusRepository
    implements PushGoldenCorpusPort {

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenCorpusRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<ImportProgram> findImportProgram(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT id, project_id, status, source_cutoff_at,
                       initial_target_per_evaluator,
                       maximum_target_per_evaluator, aggregate_revision
                  FROM push_quality_golden_programs
                 WHERE id = :programId AND project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> program(row)).one();
    }

    @Override
    public Flux<OverlapReference> listOverlapReferences(
        UUID projectId,
        UUID programId,
        Instant cutoff
    ) {
        Flux<OverlapReference> operational = database.sql("""
                SELECT DISTINCT ON (revision.content_hash)
                       CASE WHEN EXISTS (
                           SELECT 1
                             FROM push_quality_annotation_units unit
                            WHERE unit.project_id = revision.project_id
                              AND unit.source_run_id = row.run_id
                              AND unit.source_row_id = row.id
                       ) THEN 'PRODUCTION_RUN' ELSE 'WORK_SYSTEM' END AS scope,
                       'push-run:' || row.run_id::TEXT || ':row:'
                           || row.id::TEXT AS candidate_key,
                       revision.content_hash, row.run_id AS source_run_id,
                       revision.encrypted_artifact_locator
                  FROM push_content_revisions revision
                  JOIN push_evaluation_rows row
                    ON row.project_id = revision.project_id
                   AND row.origin_row_id = revision.origin_row_id
                   AND row.content_hash = revision.content_hash
                 WHERE revision.project_id = :projectId
                   AND revision.created_at <= :cutoff
                 ORDER BY revision.content_hash,
                          revision.created_at DESC, revision.id
                """)
            .bind("projectId", projectId)
            .bind("cutoff", at(cutoff))
            .map((row, ignored) -> new OverlapReference(
                required(row, "scope", String.class),
                required(row, "candidate_key", String.class),
                required(row, "content_hash", String.class),
                required(row, "source_run_id", UUID.class),
                null, null,
                required(row, "encrypted_artifact_locator", String.class),
                null
            )).all();

        Flux<OverlapReference> datasets = database.sql("""
                SELECT item.id, item.dataset_id, item.push_title,
                       item.push_body, item.insight_title,
                       item.insight_description
                  FROM push_quality_dataset_items item
                 WHERE item.project_id = :projectId
                   AND item.created_at <= :cutoff
                   AND item.lifecycle = 'ACTIVE'
                 ORDER BY item.dataset_id, item.id
                """)
            .bind("projectId", projectId)
            .bind("cutoff", at(cutoff))
            .map((row, ignored) -> {
                NormalizedContent content = new NormalizedContent(
                    required(row, "push_title", String.class),
                    required(row, "push_body", String.class),
                    row.get("insight_title", String.class),
                    row.get("insight_description", String.class)
                );
                return new OverlapReference(
                    "EXISTING_DATASET",
                    "dataset:" + required(row, "dataset_id", UUID.class)
                        + ":item:" + required(row, "id", UUID.class),
                    null, null, null, null, null, content
                );
            }).all();

        Flux<OverlapReference> golden = database.sql("""
                SELECT source.program_id, source.id,
                       source.content_sha256,
                       source.encrypted_artifact_locator
                  FROM push_quality_golden_source_items source
                 WHERE source.project_id = :projectId
                   AND source.program_id <> :programId
                   AND source.created_at <= :cutoff
                 ORDER BY source.program_id, source.ordinal, source.id
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .bind("cutoff", at(cutoff))
            .map((row, ignored) -> {
                UUID otherProgram = required(row, "program_id", UUID.class);
                UUID sourceItem = required(row, "id", UUID.class);
                return new OverlapReference(
                    "OTHER_GOLDEN_CORPUS",
                    "golden:" + otherProgram + ":source:" + sourceItem,
                    required(row, "content_sha256", String.class),
                    null, otherProgram, sourceItem,
                    required(row, "encrypted_artifact_locator", String.class),
                    null
                );
            }).all();

        return Flux.concat(operational, datasets, golden);
    }

    @Override
    public Mono<CorpusImportReceipt> importCorpus(ImportCorpus command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockImport(command)
                .then(findExistingImport(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        StoredReceipt stored = existing.get();
                        if (!stored.programId().equals(command.programId())
                            || !stored.requestFingerprint().equals(
                                command.requestFingerprint()
                            )) {
                            return Mono.error(new PushQualityFailure(
                                CONFLICT, "GOLDEN_IMPORT_IDEMPOTENCY_CONFLICT"
                            ));
                        }
                        return Mono.just(stored.receipt().replayed());
                    }
                    return validateImportProgram(command)
                        .then(insertImport(command))
                        .thenMany(Flux.fromIterable(command.items())
                            .concatMap(item -> insertSource(command, item)))
                        .reduce(0L, Long::sum)
                        .flatMap(inserted -> inserted == command.items().size()
                            ? updateSourceEligibility(command)
                            : Mono.error(new IllegalStateException(
                                "Golden source import is incomplete"
                            )))
                        .thenMany(Flux.fromIterable(command.nearMatches())
                            .concatMap(value -> insertNearMatch(command, value)))
                        .reduce(0L, Long::sum)
                        .flatMap(inserted -> inserted
                                == command.nearMatches().size()
                            ? insertProgramEvent(command)
                            : Mono.error(new IllegalStateException(
                                "Golden overlap queue is incomplete"
                            )))
                        .then(updateProgramAfterImport(command))
                        .then(findReceipt(command.projectId(), command.id()));
                })
        ));
    }

    @Override
    public Flux<OverlapCandidate> listOverlapCandidates(
        UUID projectId,
        UUID programId,
        boolean pendingOnly
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.program_id,
                       candidate.source_item_id, source.ordinal,
                       source.source_key, candidate.candidate_scope,
                       candidate.candidate_key, candidate.candidate_hash,
                       candidate.similarity, candidate.status,
                       candidate.aggregate_revision, candidate.created_at
                  FROM push_quality_golden_overlap_candidates candidate
                  JOIN push_quality_golden_source_items source
                    ON source.id = candidate.source_item_id
                   AND source.program_id = candidate.program_id
                   AND source.project_id = candidate.project_id
                 WHERE candidate.project_id = :projectId
                   AND candidate.program_id = :programId
                   AND (:pendingOnly = FALSE OR candidate.status = 'PENDING')
                 ORDER BY source.ordinal, candidate.similarity DESC,
                          candidate.id
                """)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .bind("pendingOnly", pendingOnly)
            .map((row, ignored) -> overlapCandidate(row)).all();
    }

    @Override
    public Mono<NearMatchDecision> reviewNearMatch(
        ReviewNearMatch command
    ) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCandidate(command)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_NEAR_MATCH_NOT_FOUND_OR_STALE"
                )))
                .flatMap(locked -> {
                    if ("REVIEWED".equals(locked.status())) {
                        if (command.requestFingerprint().equals(
                            locked.requestFingerprint()
                        )) {
                            return decision(command.projectId(),
                                command.candidateId()).map(
                                    NearMatchDecision::replayed
                                );
                        }
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_NEAR_MATCH_ALREADY_DECIDED_DIFFERENTLY"
                        ));
                    }
                    if (locked.candidateRevision()
                        != command.expectedCandidateRevision()) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT, "GOLDEN_NEAR_MATCH_REVISION_CONFLICT"
                        ));
                    }
                    return insertOverlapReview(command, locked)
                        .then(updateCandidate(command))
                        .then(countPendingForSource(locked))
                        .flatMap(remaining -> remaining == 0
                            ? resolveSourceAndProgram(command, locked)
                            : decision(command.projectId(),
                                command.candidateId()));
                })
        ));
    }

    @Override
    public Mono<CorpusAttestation> attestCorpus(AttestCorpus command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCorpusOperation("attest", command.projectId(),
                command.programId())
                .then(findStoredAttestation(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        StoredAttestation stored = existing.get();
                        if (!stored.programId().equals(command.programId())
                            || !stored.requestFingerprint().equals(
                                command.requestFingerprint()
                            )) {
                            return Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_CORPUS_ATTESTATION_IDEMPOTENCY_CONFLICT"
                            ));
                        }
                        return Mono.just(stored.value().replayed());
                    }
                    return insertCorpusAttestation(command)
                        .flatMap(inserted -> inserted == 1L
                            ? findCorpusAttestation(
                                command.projectId(), command.id()
                            )
                            : Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_CORPUS_ATTESTATION_CONFLICT_OR_STALE"
                            )));
                })
        ));
    }

    @Override
    public Mono<FrozenCorpus> freezeCorpus(FreezeCorpus command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCorpusOperation("freeze", command.projectId(),
                command.programId())
                .then(findFrozenCorpusReplay(command))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        StoredFrozenCorpus stored = existing.get();
                        if (!stored.requestFingerprint().equals(
                            command.requestFingerprint()
                        )) {
                            return Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_CORPUS_FREEZE_IDEMPOTENCY_CONFLICT"
                            ));
                        }
                        return Mono.just(stored.value().replayed());
                    }
                    return lockFreezableCorpus(command)
                        .switchIfEmpty(Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_CORPUS_FREEZE_CONFLICT_OR_STALE"
                        )))
                        .then(insertCorpusFreezeEvent(command))
                        .flatMap(inserted -> inserted == 1L
                            ? updateFrozenCorpus(command)
                            : Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_CORPUS_FREEZE_EVENT_CONFLICT"
                            )))
                        .flatMap(updated -> updated == 1L
                            ? findFrozenCorpus(
                                command.projectId(), command.programId(), false
                            )
                            : Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "GOLDEN_CORPUS_FREEZE_REVISION_CONFLICT"
                            )));
                })
        ));
    }

    private record StoredAttestation(
        UUID programId,
        String requestFingerprint,
        CorpusAttestation value
    ) {
    }

    private record StoredFrozenCorpus(
        String requestFingerprint,
        FrozenCorpus value
    ) {
    }

    private Mono<Void> lockCorpusOperation(
        String operation,
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-corpus:' || :operation || ':'
                    || :projectId::TEXT || ':' || :programId::TEXT,
                    761
                ))
                """)
            .bind("operation", operation)
            .bind("projectId", projectId)
            .bind("programId", programId)
            .fetch().rowsUpdated().then();
    }

    private Mono<StoredAttestation> findStoredAttestation(
        AttestCorpus command
    ) {
        return database.sql("""
                SELECT attestation.*, program.aggregate_revision
                  FROM push_quality_golden_corpus_attestations attestation
                  JOIN push_quality_golden_programs program
                    ON program.id = attestation.program_id
                   AND program.project_id = attestation.project_id
                 WHERE attestation.program_id = :programId
                    OR (attestation.project_id = :projectId
                    AND attestation.actor_id = :actorId
                    AND attestation.idempotency_key_hash = :idempotencyKeyHash)
                 ORDER BY (attestation.program_id = :programId) DESC
                 LIMIT 1
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new StoredAttestation(
                required(row, "program_id", UUID.class),
                required(row, "request_fingerprint", String.class),
                corpusAttestation(row, false)
            )).one();
    }

    private Mono<Long> insertCorpusAttestation(AttestCorpus command) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                WITH evidence(value) AS (SELECT CAST(:evidence AS JSONB))
                INSERT INTO push_quality_golden_corpus_attestations (
                    id, program_id, project_id, event_sequence,
                    target_status, reason_code, rationale,
                    evidence, evidence_hash, request_fingerprint,
                    idempotency_key_hash, actor_id, actor_user_id,
                    correlation_id, occurred_at
                )
                SELECT :id, program.id, program.project_id, 1,
                       :targetStatus, :reasonCode, :rationale,
                       evidence.value, encode(digest(convert_to(
                           evidence.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'), :requestFingerprint,
                       :idempotencyKeyHash, :actorId, :actorUserId,
                       :correlationId, :occurredAt
                  FROM push_quality_golden_programs program
            CROSS JOIN evidence
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                   AND program.aggregate_revision = :expectedRevision
                   AND push_quality_golden_curator_allowed_v761(
                       :actorUserId, program.project_id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_program_participants participant
                        WHERE participant.program_id = program.id
                          AND participant.project_id = program.project_id
                          AND participant.participant_user_id = :actorUserId
                          AND participant.revoked_at IS NULL
                   )
                """)
            .bind("evidence", json.write(command.evidence(), "evidence"))
            .bind("id", command.id())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("targetStatus", command.targetStatus())
            .bind("rationale", command.rationale())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()));
        spec = command.reasonCode() == null
            ? spec.bindNull("reasonCode", String.class)
            : spec.bind("reasonCode", command.reasonCode());
        return spec.fetch().rowsUpdated();
    }

    private Mono<CorpusAttestation> findCorpusAttestation(
        UUID projectId,
        UUID attestationId
    ) {
        return database.sql("""
                SELECT attestation.*, program.aggregate_revision
                  FROM push_quality_golden_corpus_attestations attestation
                  JOIN push_quality_golden_programs program
                    ON program.id = attestation.program_id
                   AND program.project_id = attestation.project_id
                 WHERE attestation.id = :attestationId
                   AND attestation.project_id = :projectId
                """)
            .bind("attestationId", attestationId)
            .bind("projectId", projectId)
            .map((row, ignored) -> corpusAttestation(row, false)).one();
    }

    private Mono<UUID> lockFreezableCorpus(FreezeCorpus command) {
        return database.sql("""
                SELECT program.id
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_corpus_attestations attestation
                    ON attestation.program_id = program.id
                   AND attestation.project_id = program.project_id
                   AND attestation.target_status = 'CLEAN'
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                   AND program.aggregate_revision = :expectedRevision
                   AND push_quality_golden_curator_allowed_v761(
                       :actorUserId, program.project_id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_program_participants participant
                        WHERE participant.program_id = program.id
                          AND participant.project_id = program.project_id
                          AND participant.participant_user_id = :actorUserId
                          AND participant.revoked_at IS NULL
                   )
                 FOR UPDATE OF program
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> required(row, "id", UUID.class)).one();
    }

    private Mono<Long> insertCorpusFreezeEvent(FreezeCorpus command) {
        return database.sql("""
                WITH source(value, hash) AS MATERIALIZED (
                    SELECT push_quality_golden_source_snapshot_v761(
                               :programId, :projectId
                           ),
                           push_quality_golden_source_hash_v761(
                               :programId, :projectId
                           )
                ), attestation AS MATERIALIZED (
                    SELECT value.id,
                           push_quality_golden_corpus_attestation_snapshot_v761(
                               :programId, :projectId
                           ) AS evidence
                      FROM push_quality_golden_corpus_attestations value
                     WHERE value.program_id = :programId
                       AND value.project_id = :projectId
                       AND value.target_status = 'CLEAN'
                ), snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-program-event-v1',
                        'eventType', 'CORPUS_FROZEN',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'curatorUserId', :actorUserId::TEXT,
                        'sourceManifest', source.value,
                        'sourceManifestHash', source.hash,
                        'contaminationAttestationId', attestation.id,
                        'contaminationEvidenceHash', encode(digest(convert_to(
                            attestation.evidence::TEXT, 'UTF8'
                        ), 'sha256'), 'hex'),
                        'requestFingerprint', :requestFingerprint
                    )
                      FROM source CROSS JOIN attestation
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status, event_snapshot,
                    event_hash, actor_id, correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId,
                       :expectedRevision + 1, 'CORPUS_FROZEN',
                       'REGISTRY_FROZEN', 'CORPUS_FROZEN', snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("eventId", command.eventId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateFrozenCorpus(FreezeCorpus command) {
        return database.sql("""
                WITH source(value, hash) AS MATERIALIZED (
                    SELECT push_quality_golden_source_snapshot_v761(
                               :programId, :projectId
                           ),
                           push_quality_golden_source_hash_v761(
                               :programId, :projectId
                           )
                ), attestation(value) AS MATERIALIZED (
                    SELECT push_quality_golden_corpus_attestation_snapshot_v761(
                        :programId, :projectId
                    )
                ), eligible(value) AS MATERIALIZED (
                    SELECT count(*)::INTEGER
                      FROM push_quality_golden_source_items source_item
                     WHERE source_item.program_id = :programId
                       AND source_item.project_id = :projectId
                       AND source_item.eligibility_status = 'ELIGIBLE'
                )
                UPDATE push_quality_golden_programs program
                   SET status = 'CORPUS_FROZEN',
                       source_manifest = source.value,
                       source_manifest_hash = source.hash,
                       source_item_count = eligible.value,
                       overlap_status = 'PASS', exact_overlap_count = 0,
                       normalized_overlap_count = 0,
                       pending_near_duplicate_count = 0,
                       contamination_status = 'CLEAN',
                       contamination_evidence = attestation.value,
                       contamination_evidence_hash = encode(digest(convert_to(
                           attestation.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       aggregate_revision = :expectedRevision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                  FROM source, attestation, eligible
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                   AND program.aggregate_revision = :expectedRevision
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<StoredFrozenCorpus> findFrozenCorpusReplay(
        FreezeCorpus command
    ) {
        return database.sql("""
                SELECT event.event_snapshot ->> 'requestFingerprint'
                           AS request_fingerprint,
                       program.id AS program_id, program.project_id,
                       program.status, program.source_manifest_hash,
                       program.source_item_count,
                       program.contamination_status,
                       attestation.id AS attestation_id,
                       program.aggregate_revision, program.updated_at
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_program_events event
                    ON event.program_id = program.id
                   AND event.project_id = program.project_id
                   AND event.event_type = 'CORPUS_FROZEN'
                  JOIN push_quality_golden_corpus_attestations attestation
                    ON attestation.program_id = program.id
                   AND attestation.project_id = program.project_id
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'CORPUS_FROZEN'
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> new StoredFrozenCorpus(
                required(row, "request_fingerprint", String.class),
                frozenCorpus(row, false)
            )).one();
    }

    private Mono<FrozenCorpus> findFrozenCorpus(
        UUID projectId,
        UUID programId,
        boolean replayed
    ) {
        return database.sql("""
                SELECT program.id AS program_id, program.project_id,
                       program.status, program.source_manifest_hash,
                       program.source_item_count,
                       program.contamination_status,
                       attestation.id AS attestation_id,
                       program.aggregate_revision, program.updated_at
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_corpus_attestations attestation
                    ON attestation.program_id = program.id
                   AND attestation.project_id = program.project_id
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> frozenCorpus(row, replayed)).one();
    }

    private record StoredReceipt(
        UUID programId,
        String requestFingerprint,
        CorpusImportReceipt receipt
    ) {
    }

    private record LockedNearMatch(
        UUID sourceItemId,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        double similarity,
        String status,
        long candidateRevision,
        String requestFingerprint
    ) {
    }

    private Mono<Void> lockImport(ImportCorpus command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-import:' || :programId::TEXT,
                    760
                ))
                """)
            .bind("programId", command.programId())
            .fetch().rowsUpdated().then();
    }

    private Mono<StoredReceipt> findExistingImport(ImportCorpus command) {
        return database.sql("""
                SELECT receipt.*, program.aggregate_revision
                  FROM push_quality_golden_corpus_imports receipt
                  JOIN push_quality_golden_programs program
                    ON program.id = receipt.program_id
                   AND program.project_id = receipt.project_id
                 WHERE receipt.program_id = :programId
                    OR (receipt.project_id = :projectId
                    AND receipt.actor_id = :actorId
                    AND receipt.idempotency_key_hash = :idempotencyKeyHash)
                 ORDER BY (receipt.program_id = :programId) DESC
                 LIMIT 1
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new StoredReceipt(
                required(row, "program_id", UUID.class),
                required(row, "request_fingerprint", String.class),
                receipt(row, false)
            )).one();
    }

    private Mono<Void> validateImportProgram(ImportCorpus command) {
        return database.sql("""
                SELECT program.id
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                   AND program.aggregate_revision = :expectedRevision
                   AND program.source_cutoff_at IS NOT NULL
                   AND :sourceCreatedAt > program.source_cutoff_at
                    AND :rowCount BETWEEN program.initial_target_per_evaluator
                        AND program.maximum_target_per_evaluator
                    FOR UPDATE OF program
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("sourceCreatedAt", at(command.sourceCreatedAt()))
            .bind("rowCount", command.items().size())
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_IMPORT_PROGRAM_NOT_FROZEN_OR_STALE"
            )))
            .then();
    }

    private Mono<Long> insertImport(ImportCorpus command) {
        Set<UUID> nearSources = new HashSet<>();
        command.nearMatches().forEach(value ->
            nearSources.add(value.sourceItemId()));
        int pending = nearSources.size();
        String status = pending == 0
            ? "IMPORTED" : "NEAR_REVIEW_REQUIRED";
        return database.sql("""
                WITH manifest(value) AS (SELECT CAST(:manifest AS JSONB))
                INSERT INTO push_quality_golden_corpus_imports (
                    id, program_id, project_id, artifact_name,
                    artifact_sha256, artifact_size_bytes, source_created_at,
                    input_schema_version, normalization_version,
                    near_match_algorithm, near_match_threshold,
                    row_count, eligible_count, pending_near_source_count,
                    near_candidate_count, exact_overlap_count,
                    normalized_overlap_count, import_status,
                    import_manifest, import_manifest_hash,
                    request_fingerprint, idempotency_key_hash,
                    actor_id, correlation_id, imported_at
                )
                SELECT :id, :programId, :projectId, :artifactName,
                       :artifactSha256, :artifactSize, :sourceCreatedAt,
                       'push-candidate-row-v2',
                       'push-golden-overlap-normalization-v1',
                       'token-bigram-jaccard-v1', 0.8500000,
                       :rowCount, :eligibleCount, :pendingCount,
                       :nearCandidateCount, 0, 0, :status,
                       manifest.value, encode(digest(convert_to(
                           manifest.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :requestFingerprint, :idempotencyKeyHash,
                       :actorId, :correlationId, :importedAt
                  FROM manifest
                """)
            .bind("manifest", json.write(
                command.importManifest(), "importManifest"
            ))
            .bind("id", command.id())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("artifactName", command.artifactName())
            .bind("artifactSha256", command.artifactSha256())
            .bind("artifactSize", command.artifactSizeBytes())
            .bind("sourceCreatedAt", at(command.sourceCreatedAt()))
            .bind("rowCount", command.items().size())
            .bind("eligibleCount", command.items().size() - pending)
            .bind("pendingCount", pending)
            .bind("nearCandidateCount", command.nearMatches().size())
            .bind("status", status)
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("importedAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertSource(
        ImportCorpus command,
        ImportSourceItem item
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_source_items (
                    id, program_id, project_id, ordinal, source_key,
                    source_created_at, encrypted_artifact_locator,
                    content_sha256, normalized_sha256, slice_codes,
                    eligibility_status, aggregate_revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :programId, :projectId, :ordinal, :sourceKey,
                    :sourceCreatedAt, :locator, :contentSha256,
                    :normalizedSha256, :sliceCodes, 'PENDING', 1,
                    :actorId, :importedAt, :actorId, :importedAt
                )
                """)
            .bind("id", item.id())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("ordinal", item.ordinal())
            .bind("sourceKey", item.sourceKey())
            .bind("sourceCreatedAt", at(item.sourceCreatedAt()))
            .bind("locator", item.encryptedArtifactLocator())
            .bind("contentSha256", item.contentSha256())
            .bind("normalizedSha256", item.normalizedSha256())
            .bind("sliceCodes", json.write(
                item.sliceCodes(), "sliceCodes"
            ))
            .bind("actorId", command.actorId())
            .bind("importedAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Void> updateSourceEligibility(ImportCorpus command) {
        return Flux.fromIterable(command.items())
            .concatMap(item -> database.sql("""
                    UPDATE push_quality_golden_source_items
                       SET eligibility_status = :status,
                           aggregate_revision = 2,
                           updated_by = :actorId, updated_at = :importedAt
                     WHERE id = :id AND program_id = :programId
                       AND project_id = :projectId
                       AND eligibility_status = 'PENDING'
                       AND aggregate_revision = 1
                    """)
                .bind("status", item.nearReviewRequired()
                    ? "NEAR_REVIEW" : "ELIGIBLE")
                .bind("actorId", command.actorId())
                .bind("importedAt", at(command.importedAt()))
                .bind("id", item.id())
                .bind("programId", command.programId())
                .bind("projectId", command.projectId())
                .fetch().rowsUpdated())
            .reduce(0L, Long::sum)
            .flatMap(updated -> updated == command.items().size()
                ? Mono.empty() : Mono.error(new IllegalStateException(
                    "Golden source eligibility update is incomplete"
                )));
    }

    private Mono<Long> insertNearMatch(
        ImportCorpus command,
        NearMatchCandidate value
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_overlap_candidates (
                    id, import_id, program_id, project_id, source_item_id,
                    candidate_scope, candidate_key, candidate_hash,
                    similarity, status, aggregate_revision, created_at
                ) VALUES (
                    :id, :importId, :programId, :projectId, :sourceItemId,
                    :scope, :candidateKey, :candidateHash,
                    :similarity, 'PENDING', 1, :createdAt
                )
                """)
            .bind("id", value.id())
            .bind("importId", command.id())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("sourceItemId", value.sourceItemId())
            .bind("scope", value.candidateScope())
            .bind("candidateKey", value.candidateKey())
            .bind("candidateHash", value.candidateHash())
            .bind("similarity", BigDecimal.valueOf(value.similarity()))
            .bind("createdAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertProgramEvent(ImportCorpus command) {
        Set<UUID> nearSources = new HashSet<>();
        command.nearMatches().forEach(value ->
            nearSources.add(value.sourceItemId()));
        return database.sql("""
                WITH snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion', 'push-quality-golden-program-event-v1',
                        'eventType', 'GOLDEN_CORPUS_IMPORTED',
                        'importId', :importId::TEXT,
                        'artifactSha256', :artifactSha256,
                        'rowCount', :rowCount,
                        'pendingNearSourceCount', :pendingCount,
                        'nearCandidateCount', :nearCandidateCount,
                        'requestFingerprint', :requestFingerprint
                    )
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status, event_snapshot,
                    event_hash, actor_id, correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId, :revision,
                       'GOLDEN_CORPUS_IMPORTED', 'REGISTRY_FROZEN',
                       'REGISTRY_FROZEN', snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("importId", command.id())
            .bind("artifactSha256", command.artifactSha256())
            .bind("rowCount", command.items().size())
            .bind("pendingCount", nearSources.size())
            .bind("nearCandidateCount", command.nearMatches().size())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("eventId", command.eventId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("revision", command.expectedProgramRevision() + 1)
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.importedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateProgramAfterImport(ImportCorpus command) {
        Set<UUID> nearSources = new HashSet<>();
        command.nearMatches().forEach(value ->
            nearSources.add(value.sourceItemId()));
        return database.sql("""
                UPDATE push_quality_golden_programs
                   SET overlap_status = :overlapStatus,
                       exact_overlap_count = 0,
                       normalized_overlap_count = 0,
                       pending_near_duplicate_count = :pendingCount,
                       aggregate_revision = :nextRevision,
                       updated_by = :actorId, updated_at = :updatedAt
                 WHERE id = :programId AND project_id = :projectId
                   AND status = 'REGISTRY_FROZEN'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("overlapStatus", nearSources.isEmpty() ? "PASS" : "PENDING")
            .bind("pendingCount", nearSources.size())
            .bind("nextRevision", command.expectedProgramRevision() + 1)
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.importedAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1L ? Mono.just(updated)
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_IMPORT_PROGRAM_REVISION_CONFLICT"
                )));
    }

    private Mono<CorpusImportReceipt> findReceipt(
        UUID projectId,
        UUID importId
    ) {
        return database.sql("""
                SELECT receipt.*, program.aggregate_revision
                  FROM push_quality_golden_corpus_imports receipt
                  JOIN push_quality_golden_programs program
                    ON program.id = receipt.program_id
                   AND program.project_id = receipt.project_id
                 WHERE receipt.id = :importId
                   AND receipt.project_id = :projectId
                """)
            .bind("importId", importId)
            .bind("projectId", projectId)
            .map((row, ignored) -> receipt(row, false)).one();
    }

    private Mono<LockedNearMatch> lockCandidate(ReviewNearMatch command) {
        return database.sql("""
                SELECT candidate.source_item_id,
                       candidate.candidate_scope,
                       candidate.candidate_key,
                       candidate.candidate_hash,
                       candidate.similarity, candidate.status,
                       candidate.aggregate_revision,
                       review.review_snapshot ->> 'requestFingerprint'
                           AS request_fingerprint
                  FROM push_quality_golden_overlap_candidates candidate
                  JOIN push_quality_golden_programs program
                    ON program.id = candidate.program_id
                   AND program.project_id = candidate.project_id
             LEFT JOIN push_quality_golden_overlap_reviews review
                    ON review.id = candidate.review_id
                 WHERE candidate.id = :candidateId
                   AND candidate.program_id = :programId
                   AND candidate.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                 FOR UPDATE OF candidate, program
                """)
            .bind("candidateId", command.candidateId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> new LockedNearMatch(
                required(row, "source_item_id", UUID.class),
                required(row, "candidate_scope", String.class),
                required(row, "candidate_key", String.class),
                required(row, "candidate_hash", String.class),
                required(row, "similarity", BigDecimal.class).doubleValue(),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                row.get("request_fingerprint", String.class)
            )).one();
    }

    private Mono<Long> insertOverlapReview(
        ReviewNearMatch command,
        LockedNearMatch locked
    ) {
        return database.sql("""
                WITH snapshot(value) AS (SELECT CAST(:snapshot AS JSONB))
                INSERT INTO push_quality_golden_overlap_reviews (
                    id, program_id, project_id, source_item_id,
                    candidate_scope, candidate_key, candidate_hash,
                    similarity, decision, rationale, review_snapshot,
                    review_hash, reviewer_id, reviewed_at
                )
                SELECT :id, :programId, :projectId, :sourceItemId,
                       :scope, :candidateKey, :candidateHash,
                       :similarity, :decision, :rationale, snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'), :actorId, :reviewedAt
                  FROM snapshot
                """)
            .bind("snapshot", json.write(
                command.reviewSnapshot(), "reviewSnapshot"
            ))
            .bind("id", command.reviewId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("sourceItemId", locked.sourceItemId())
            .bind("scope", locked.candidateScope())
            .bind("candidateKey", locked.candidateKey())
            .bind("candidateHash", locked.candidateHash())
            .bind("similarity", BigDecimal.valueOf(locked.similarity()))
            .bind("decision", command.decision())
            .bind("rationale", command.rationale())
            .bind("actorId", command.actorId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateCandidate(ReviewNearMatch command) {
        return database.sql("""
                UPDATE push_quality_golden_overlap_candidates
                   SET status = 'REVIEWED', decision = :decision,
                       review_id = :reviewId, aggregate_revision = 2,
                       reviewed_at = :reviewedAt
                 WHERE id = :candidateId
                   AND program_id = :programId
                   AND project_id = :projectId
                   AND status = 'PENDING'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("decision", command.decision())
            .bind("reviewId", command.reviewId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .bind("candidateId", command.candidateId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedCandidateRevision())
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1L ? Mono.just(updated)
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_NEAR_MATCH_REVISION_CONFLICT"
                )));
    }

    private Mono<Long> countPendingForSource(LockedNearMatch locked) {
        return database.sql("""
                SELECT count(*) AS pending
                  FROM push_quality_golden_overlap_candidates
                 WHERE source_item_id = :sourceItemId
                   AND status = 'PENDING'
                """)
            .bind("sourceItemId", locked.sourceItemId())
            .map((row, ignored) -> required(row, "pending", Long.class)).one();
    }

    private Mono<NearMatchDecision> resolveSourceAndProgram(
        ReviewNearMatch command,
        LockedNearMatch locked
    ) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM push_quality_golden_overlap_candidates
                     WHERE source_item_id = :sourceItemId
                       AND decision = 'EXCLUDE_DUPLICATE'
                ) AS excluded
                """)
            .bind("sourceItemId", locked.sourceItemId())
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("excluded", Boolean.class)
            )).one()
            .flatMap(excluded -> updateResolvedSource(
                command, locked.sourceItemId(), excluded
            ))
            .then(programResolutionEvent(command, locked.sourceItemId()))
            .then(updateProgramAfterResolution(command))
            .then(decision(command.projectId(), command.candidateId()));
    }

    private Mono<Long> updateResolvedSource(
        ReviewNearMatch command,
        UUID sourceItemId,
        boolean excluded
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                UPDATE push_quality_golden_source_items
                   SET eligibility_status = :status,
                       exclusion_reason = :reason,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :reviewedAt
                 WHERE id = :sourceItemId
                   AND program_id = :programId
                   AND project_id = :projectId
                   AND eligibility_status = 'NEAR_REVIEW'
                """)
            .bind("status", excluded ? "EXCLUDED" : "ELIGIBLE")
            .bind("actorId", command.actorId())
            .bind("reviewedAt", at(command.reviewedAt()))
            .bind("sourceItemId", sourceItemId)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId());
        spec = excluded
            ? spec.bind("reason", "NEAR_DUPLICATE_REVIEW_EXCLUDED")
            : spec.bindNull("reason", String.class);
        return spec.fetch().rowsUpdated()
            .flatMap(updated -> updated == 1L ? Mono.just(updated)
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_NEAR_MATCH_SOURCE_RESOLUTION_CONFLICT"
                )));
    }

    private Mono<Long> programResolutionEvent(
        ReviewNearMatch command,
        UUID sourceItemId
    ) {
        return database.sql("""
                WITH program AS MATERIALIZED (
                    SELECT aggregate_revision
                      FROM push_quality_golden_programs
                     WHERE id = :programId AND project_id = :projectId
                       AND status = 'REGISTRY_FROZEN'
                     FOR UPDATE
                ), snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion', 'push-quality-golden-program-event-v1',
                        'eventType', 'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED',
                        'sourceItemId', :sourceItemId::TEXT,
                        'candidateId', :candidateId::TEXT,
                        'decision', :decision,
                        'requestFingerprint', :requestFingerprint
                    )
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status, event_snapshot,
                    event_hash, actor_id, correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId,
                       program.aggregate_revision + 1,
                       'GOLDEN_NEAR_MATCH_SOURCE_RESOLVED',
                       'REGISTRY_FROZEN', 'REGISTRY_FROZEN', snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM program CROSS JOIN snapshot
                """)
            .bind("sourceItemId", sourceItemId)
            .bind("candidateId", command.candidateId())
            .bind("decision", command.decision())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("eventId", command.eventId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.reviewedAt()))
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateProgramAfterResolution(
        ReviewNearMatch command
    ) {
        return database.sql("""
                WITH remaining AS MATERIALIZED (
                    SELECT count(*)::INTEGER AS value
                      FROM push_quality_golden_source_items
                     WHERE program_id = :programId
                       AND project_id = :projectId
                       AND eligibility_status = 'NEAR_REVIEW'
                )
                UPDATE push_quality_golden_programs program
                   SET pending_near_duplicate_count = remaining.value,
                       overlap_status = CASE WHEN remaining.value = 0
                           THEN 'PASS' ELSE 'PENDING' END,
                       aggregate_revision = program.aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :updatedAt
                  FROM remaining
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'REGISTRY_FROZEN'
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.reviewedAt()))
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1L ? Mono.just(updated)
                : Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_NEAR_MATCH_PROGRAM_CONFLICT"
                )));
    }

    private Mono<NearMatchDecision> decision(
        UUID projectId,
        UUID candidateId
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.source_item_id,
                       candidate.decision, source.eligibility_status,
                       candidate.aggregate_revision AS candidate_revision,
                       candidate.reviewed_at,
                       program.aggregate_revision AS program_revision,
                       (SELECT count(*)
                          FROM push_quality_golden_overlap_candidates pending
                         WHERE pending.source_item_id = source.id
                           AND pending.status = 'PENDING') AS source_pending,
                       (SELECT count(*)
                          FROM push_quality_golden_source_items pending_source
                         WHERE pending_source.program_id = source.program_id
                           AND pending_source.project_id = source.project_id
                           AND pending_source.eligibility_status = 'NEAR_REVIEW')
                           AS program_pending
                  FROM push_quality_golden_overlap_candidates candidate
                  JOIN push_quality_golden_source_items source
                    ON source.id = candidate.source_item_id
                   AND source.program_id = candidate.program_id
                   AND source.project_id = candidate.project_id
                  JOIN push_quality_golden_programs program
                    ON program.id = source.program_id
                   AND program.project_id = source.project_id
                 WHERE candidate.id = :candidateId
                   AND candidate.project_id = :projectId
                   AND candidate.status = 'REVIEWED'
                """)
            .bind("candidateId", candidateId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new NearMatchDecision(
                required(row, "id", UUID.class),
                required(row, "source_item_id", UUID.class),
                required(row, "decision", String.class),
                required(row, "eligibility_status", String.class),
                number(row, "source_pending"),
                number(row, "program_pending"),
                required(row, "candidate_revision", Long.class),
                required(row, "program_revision", Long.class),
                instant(row, "reviewed_at"), false
            )).one();
    }

    private static ImportProgram program(Row row) {
        return new ImportProgram(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "status", String.class),
            instantNullable(row, "source_cutoff_at"),
            number(row, "initial_target_per_evaluator"),
            number(row, "maximum_target_per_evaluator"),
            required(row, "aggregate_revision", Long.class)
        );
    }

    private static CorpusAttestation corpusAttestation(
        Row row,
        boolean replayed
    ) {
        return new CorpusAttestation(
            required(row, "id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "event_sequence", Long.class),
            required(row, "target_status", String.class),
            row.get("reason_code", String.class),
            required(row, "evidence_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "occurred_at"), replayed
        );
    }

    private static FrozenCorpus frozenCorpus(Row row, boolean replayed) {
        return new FrozenCorpus(
            required(row, "program_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "status", String.class),
            required(row, "source_manifest_hash", String.class),
            number(row, "source_item_count"),
            required(row, "contamination_status", String.class),
            required(row, "attestation_id", UUID.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "updated_at"), replayed
        );
    }

    private static CorpusImportReceipt receipt(Row row, boolean replayed) {
        return new CorpusImportReceipt(
            required(row, "id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "import_status", String.class),
            required(row, "artifact_sha256", String.class),
            number(row, "row_count"), number(row, "eligible_count"),
            number(row, "pending_near_source_count"),
            number(row, "near_candidate_count"),
            required(row, "import_manifest_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "imported_at"), replayed
        );
    }

    private static OverlapCandidate overlapCandidate(Row row) {
        return new OverlapCandidate(
            required(row, "id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "source_item_id", UUID.class),
            number(row, "ordinal"),
            required(row, "source_key", String.class),
            required(row, "candidate_scope", String.class),
            required(row, "candidate_key", String.class),
            required(row, "candidate_hash", String.class),
            required(row, "similarity", BigDecimal.class).doubleValue(),
            required(row, "status", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "created_at")
        );
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value.intValue();
    }

    private static Instant instant(Row row, String column) {
        Instant value = instantNullable(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant instantNullable(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }
}
