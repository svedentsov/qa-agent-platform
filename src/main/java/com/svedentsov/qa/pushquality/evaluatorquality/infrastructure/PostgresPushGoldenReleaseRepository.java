package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenReleaseRepository
    implements PushGoldenReleasePort {

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenReleaseRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<ReleaseContext> findContext(UUID projectId, UUID programId) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.aggregate_revision,
                       program.expected_evaluator_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_program_participants member
                         WHERE member.program_id = program.id
                           AND member.project_id = program.project_id
                           AND member.revoked_at IS NULL)
                           AS participant_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_evaluator_plans risk
                         WHERE risk.program_id = program.id
                           AND risk.project_id = program.project_id
                           AND risk.qa_risk_mode IS NOT NULL
                           AND risk.risk_decision_rationale IS NOT NULL)
                           AS risk_decision_count,
                       (SELECT count(*)::INTEGER
                          FROM push_quality_golden_source_items source
                         WHERE source.program_id = program.id
                           AND source.project_id = program.project_id
                           AND source.eligibility_status = 'ELIGIBLE')
                           AS source_item_count,
                       program.pending_near_duplicate_count,
                       program.overlap_status,
                       program.contamination_status,
                       attestation.id AS contamination_attestation_id,
                       attestation.target_status
                           AS contamination_attestation_status,
                       COALESCE(target.selected_item_count, 0)
                           AS selected_item_count,
                       program.registry_hash,
                       program.source_manifest_hash,
                       program.profile_publication_id, program.profile_id,
                       program.profile_version,
                       program.execution_plan_digest,
                       COALESCE(candidate.system_recommendation,
                                readiness.event_snapshot
                                    ->> 'recommendation')
                           AS system_recommendation,
                       candidate.id AS candidate_id,
                       candidate.dataset_id, candidate.revision_id,
                       candidate.release_hash,
                       decision.verdict AS qa_lead_verdict,
                       decision.decided_at
                  FROM push_quality_golden_programs program
             LEFT JOIN LATERAL (
                       SELECT min(plan.required_target)::INTEGER
                                  AS selected_item_count
                         FROM push_quality_golden_evaluator_plans plan
                        WHERE plan.program_id = program.id
                          AND plan.project_id = program.project_id
                  ) target ON TRUE
             LEFT JOIN LATERAL (
                       SELECT event.event_snapshot
                         FROM push_quality_golden_program_events event
                        WHERE event.program_id = program.id
                          AND event.project_id = program.project_id
                          AND event.event_type = 'PROGRAM_READINESS_ASSESSED'
                        ORDER BY event.aggregate_revision DESC
                        LIMIT 1
                  ) readiness ON TRUE
             LEFT JOIN LATERAL (
                       SELECT evidence.id, evidence.target_status
                         FROM push_quality_golden_corpus_attestations evidence
                        WHERE evidence.program_id = program.id
                          AND evidence.project_id = program.project_id
                        ORDER BY evidence.event_sequence DESC, evidence.id DESC
                        LIMIT 1
                  ) attestation ON TRUE
             LEFT JOIN push_quality_golden_release_candidates candidate
                    ON candidate.program_id = program.id
                   AND candidate.project_id = program.project_id
             LEFT JOIN push_quality_golden_release_decisions decision
                    ON decision.candidate_id = candidate.id
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ReleaseContext(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "participant_count"),
                number(row, "risk_decision_count"),
                number(row, "source_item_count"),
                number(row, "pending_near_duplicate_count"),
                required(row, "overlap_status", String.class),
                required(row, "contamination_status", String.class),
                row.get("contamination_attestation_id", UUID.class),
                row.get("contamination_attestation_status", String.class),
                number(row, "selected_item_count"),
                row.get("registry_hash", String.class),
                row.get("source_manifest_hash", String.class),
                required(row, "profile_publication_id", UUID.class),
                required(row, "profile_id", UUID.class),
                required(row, "profile_version", Long.class),
                required(row, "execution_plan_digest", String.class),
                row.get("system_recommendation", String.class),
                row.get("candidate_id", UUID.class),
                row.get("dataset_id", UUID.class),
                row.get("revision_id", UUID.class),
                row.get("release_hash", String.class),
                row.get("qa_lead_verdict", String.class),
                nullableInstant(row, "decided_at")
            )).one();
    }

    @Override
    public Flux<ReleaseSource> listReleaseSources(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                WITH target AS (
                    SELECT min(plan.required_target)::INTEGER AS value
                      FROM push_quality_golden_evaluator_plans plan
                     WHERE plan.program_id = :programId
                       AND plan.project_id = :projectId
                )
                SELECT source.id, source.ordinal, source.source_key,
                       source.encrypted_artifact_locator,
                       source.content_sha256, source.normalized_sha256,
                       source.slice_codes
                  FROM push_quality_golden_source_items source
                  CROSS JOIN target
                 WHERE source.program_id = :programId
                   AND source.project_id = :projectId
                   AND source.eligibility_status = 'ELIGIBLE'
                 ORDER BY source.ordinal, source.id
                 LIMIT (SELECT value FROM target)
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ReleaseSource(
                required(row, "id", UUID.class),
                number(row, "ordinal"),
                required(row, "source_key", String.class),
                required(row, "encrypted_artifact_locator", String.class),
                required(row, "content_sha256", String.class),
                required(row, "normalized_sha256", String.class),
                json.read(row.get("slice_codes"), "slice_codes")
            )).all();
    }

    @Override
    public Mono<ReleaseCandidate> materialize(MaterializeRelease command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCommand(
                "materialize", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_RELEASE_MATERIALIZE",
                command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayCandidate(command, receipt.get())
                    : materializeOnce(command))
        ));
    }

    @Override
    public Mono<ReleaseDecision> decide(DecideRelease command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCommand(
                "decide", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_RELEASE_DECIDE", command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayDecision(command, receipt.get())
                    : decideOnce(command))
        ));
    }

    private Mono<ReleaseCandidate> materializeOnce(
        MaterializeRelease command
    ) {
        return lockMaterialization(command)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_NOT_READY_OR_STALE"
            )))
            .then(insertDataset(command))
            .thenMany(Flux.fromIterable(command.sources())
                .concatMap(source -> insertDatasetItem(command, source)))
            .then(computeRevisionContentHash(command))
            .flatMap(contentHash -> insertRevision(command, contentHash)
                .thenMany(Flux.fromIterable(command.sources())
                    .concatMap(source -> insertRevisionItem(
                        command, source
                    )))
                .then(insertCandidate(command, contentHash))
                .then(insertMaterializationEvent(command))
                .then(updateProgramReady(command))
                .then(findCandidate(command.candidateId(), false)))
            .flatMap(result -> insertReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_RELEASE_MATERIALIZE",
                command.idempotencyKeyHash(),
                command.requestFingerprint(), command.candidateId(),
                command.correlationId(), command.occurredAt(),
                candidateResponse(result)
            ).thenReturn(result));
    }

    private Mono<Long> lockMaterialization(MaterializeRelease command) {
        return database.sql("""
                SELECT program.aggregate_revision
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_program_events readiness
                    ON readiness.program_id = program.id
                   AND readiness.project_id = program.project_id
                   AND readiness.aggregate_revision
                       = program.aggregate_revision
                   AND readiness.event_type = 'PROGRAM_READINESS_ASSESSED'
                   AND readiness.event_snapshot ->> 'recommendation'
                       = 'READY_TO_PUBLISH'
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'LABELING'
                   AND program.aggregate_revision = :expectedRevision
                   AND program.expected_evaluator_count > 0
                   AND push_quality_golden_curator_allowed_v761(
                       :actorUserId, program.project_id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_release_candidates existing
                        WHERE existing.program_id = program.id
                   )
                 FOR UPDATE OF program
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            )).one();
    }

    private Mono<Void> insertDataset(MaterializeRelease command) {
        return exact(database.sql("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose,
                    status, revision, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    :datasetId, :projectId,
                    concat('Golden all-LLM ', :programId::TEXT),
                    concat('Independent all-evaluator HELD_OUT release ',
                           :candidateId::TEXT),
                    'HELD_OUT', 'ACTIVE', 1, :actorId, :occurredAt,
                    :actorId, :occurredAt
                )
                """)
            .bind("datasetId", command.datasetId())
            .bind("projectId", command.projectId())
            .bind("programId", command.programId())
            .bind("candidateId", command.candidateId())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(), "Golden release dataset was not inserted");
    }

    private Mono<Void> insertDatasetItem(
        MaterializeRelease command,
        MaterializedSource source
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                WITH oracle(value) AS (
                    SELECT push_quality_golden_release_oracle_v761(
                        :programId, :projectId, :sourceItemId
                    )
                ), resolved AS (
                    SELECT value,
                           CASE
                               WHEN EXISTS (
                                   SELECT 1 FROM jsonb_each(value) member
                                    WHERE member.value ->> 'humanLabel'
                                        = 'FAIL'
                               ) THEN 'BLOCK'
                               WHEN EXISTS (
                                   SELECT 1 FROM jsonb_each(value) member
                                    WHERE member.value ->> 'humanLabel'
                                        NOT IN ('PASS', 'FAIL')
                               ) THEN 'REVIEW'
                               ELSE 'PASS'
                           END AS overall_verdict
                      FROM oracle
                     WHERE value IS NOT NULL
                       AND (SELECT count(*) FROM jsonb_object_keys(value))
                           = :evaluatorCount
                )
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name,
                    push_title, push_body, locale, platform,
                    campaign_type, overall_verdict, evaluator_expectations,
                    label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                )
                SELECT :sourceItemId, :projectId, :datasetId,
                       concat('Golden ', :ordinal::TEXT),
                       :title, :description, 'und', 'PUSH',
                       'GOLDEN_HELD_OUT', resolved.overall_verdict,
                       resolved.value, 'ADJUDICATED', 'ACTIVE', 1,
                       :actorId, :occurredAt, :actorId, :occurredAt
                  FROM resolved
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("sourceItemId", source.id())
            .bind("evaluatorCount", command.evaluatorCount())
            .bind("datasetId", command.datasetId())
            .bind("ordinal", source.ordinal())
            .bind("title", source.content().title())
            .bind("description", source.content().description())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()));
        return exact(spec.fetch().rowsUpdated(),
            "Golden release oracle is incomplete");
    }

    private Mono<String> computeRevisionContentHash(
        MaterializeRelease command
    ) {
        return database.sql("""
                WITH target AS (
                    SELECT min(plan.required_target)::INTEGER AS value
                      FROM push_quality_golden_evaluator_plans plan
                     WHERE plan.program_id = :programId
                       AND plan.project_id = :projectId
                ), snapshot AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-revision-content-v1',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'items', jsonb_agg(jsonb_build_object(
                            'id', item.id,
                            'ordinal', source.ordinal,
                            'contentSha256', source.content_sha256,
                            'normalizedSha256', source.normalized_sha256,
                            'sliceCodes', source.slice_codes,
                            'evaluatorExpectations',
                                item.evaluator_expectations
                        ) ORDER BY source.ordinal, source.id)
                    ) AS value,
                    count(*)::INTEGER AS item_count
                      FROM (
                          SELECT value.*
                            FROM push_quality_golden_source_items value
                           WHERE value.program_id = :programId
                             AND value.project_id = :projectId
                             AND value.eligibility_status = 'ELIGIBLE'
                           ORDER BY value.ordinal, value.id
                           LIMIT (SELECT value FROM target)
                      ) source
                      JOIN push_quality_dataset_items item
                        ON item.id = source.id
                       AND item.project_id = source.project_id
                       AND item.dataset_id = :datasetId
                )
                SELECT encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex') AS content_hash
                  FROM snapshot, target
                 WHERE snapshot.item_count = target.value
                   AND snapshot.item_count = :sourceCount
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("sourceCount", command.sources().size())
            .map((row, ignored) -> required(
                row, "content_hash", String.class
            )).one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Golden release revision hash source set is incomplete"
            )));
    }

    private Mono<Void> insertRevision(
        MaterializeRelease command,
        String contentHash
    ) {
        return exact(database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count,
                    content_sha256, contamination_status,
                    contamination_reason_code, created_by, created_at
                ) VALUES (
                    :revisionId, :projectId, :datasetId, 1, 1,
                    'HELD_OUT', :itemCount, :contentHash,
                    'UNKNOWN', NULL, :actorId, :occurredAt
                )
                """)
            .bind("revisionId", command.revisionId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("itemCount", command.sources().size())
            .bind("contentHash", contentHash)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(), "Golden release revision was not inserted");
    }

    private Mono<Void> insertRevisionItem(
        MaterializeRelease command,
        MaterializedSource source
    ) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("title", source.content().title());
        input.put("body", source.content().description());
        input.put("insightTitle", source.content().insightTitle());
        input.put("insightDescription", source.content().insightDescription());
        input.put("locale", "und");
        input.put("platform", "PUSH");
        input.put("campaignType", "GOLDEN_HELD_OUT");
        input.put("goldenProgramId", command.programId());
        input.put("goldenSourceItemId", source.id());
        input.put("sourceKey", source.sourceKey());
        input.put("contentSha256", source.contentSha256());
        input.put("normalizedSha256", source.normalizedSha256());
        input.put("sliceCodes", source.sliceCodes());
        return exact(database.sql("""
                WITH oracle(expectations) AS (
                    SELECT push_quality_golden_release_oracle_v761(
                        :programId, :projectId, :sourceItemId
                    )
                ), resolved AS (
                    SELECT expectations,
                           CASE
                               WHEN EXISTS (
                                   SELECT 1
                                     FROM jsonb_each(expectations) member
                                    WHERE member.value ->> 'humanLabel'
                                        = 'FAIL'
                               ) THEN 'BLOCK'
                               WHEN EXISTS (
                                   SELECT 1
                                     FROM jsonb_each(expectations) member
                                    WHERE member.value ->> 'humanLabel'
                                        NOT IN ('PASS', 'FAIL')
                               ) THEN 'REVIEW'
                               ELSE 'PASS'
                           END AS overall_verdict
                      FROM oracle
                     WHERE expectations IS NOT NULL
                       AND (
                           SELECT count(*)
                             FROM jsonb_object_keys(expectations)
                       ) = :evaluatorCount
                )
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, ordinal, item_revision,
                    item_name, input_snapshot, oracle_snapshot,
                    label_status, project_id, dataset_id
                )
                SELECT :revisionId, :sourceItemId, :ordinal, 1,
                       concat('Golden ', :ordinal::TEXT),
                       CAST(:inputSnapshot AS JSONB),
                       jsonb_build_object(
                           'schemaVersion',
                               'push-quality-golden-oracle-v1',
                           'overallVerdict', resolved.overall_verdict,
                           'evaluatorExpectations', resolved.expectations
                       ),
                       'ADJUDICATED', :projectId, :datasetId
                  FROM resolved
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("sourceItemId", source.id())
            .bind("evaluatorCount", command.evaluatorCount())
            .bind("revisionId", command.revisionId())
            .bind("ordinal", source.ordinal())
            .bind("inputSnapshot", json.write(
                input, "goldenReleaseInputSnapshot"
            ))
            .bind("datasetId", command.datasetId())
            .fetch().rowsUpdated(),
            "Golden release revision oracle is incomplete");
    }

    private Mono<Void> insertCandidate(
        MaterializeRelease command,
        String contentHash
    ) {
        return exact(database.sql("""
                WITH snapshot(value) AS (
                    SELECT push_quality_golden_release_snapshot_v761(
                        :programId, :projectId, :datasetId, :revisionId
                    )
                )
                INSERT INTO push_quality_golden_release_candidates (
                    id, program_id, project_id, dataset_id, revision_id,
                    system_recommendation, selected_item_count,
                    evaluator_count, revision_content_hash,
                    release_snapshot, release_hash,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_by_user_id,
                    correlation_id, created_at
                )
                SELECT :candidateId, :programId, :projectId,
                       :datasetId, :revisionId, 'READY_TO_PUBLISH',
                       :itemCount, :evaluatorCount, :contentHash,
                       snapshot.value, encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :requestFingerprint, :idempotencyKeyHash,
                       :actorId, :actorUserId, :correlationId, :occurredAt
                  FROM snapshot
                 WHERE snapshot.value IS NOT NULL
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("candidateId", command.candidateId())
            .bind("itemCount", command.sources().size())
            .bind("evaluatorCount", command.evaluatorCount())
            .bind("contentHash", contentHash)
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden release candidate was not inserted");
    }

    private Mono<Void> insertMaterializationEvent(
        MaterializeRelease command
    ) {
        return exact(database.sql("""
                WITH candidate AS (
                    SELECT value.*
                      FROM push_quality_golden_release_candidates value
                     WHERE value.id = :candidateId
                       AND value.program_id = :programId
                       AND value.project_id = :projectId
                ), snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-program-event-v1',
                        'eventType', 'GOLDEN_RELEASE_MATERIALIZED',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'candidateId', candidate.id::TEXT,
                        'datasetId', candidate.dataset_id::TEXT,
                        'revisionId', candidate.revision_id::TEXT,
                        'selectedItemCount', candidate.selected_item_count,
                        'evaluatorCount', candidate.evaluator_count,
                        'systemRecommendation',
                            candidate.system_recommendation,
                        'releaseHash', candidate.release_hash,
                        'curatorUserId', :actorUserId::TEXT,
                        'requestFingerprint', :requestFingerprint
                    ) FROM candidate
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId,
                       :expectedRevision + 1,
                       'GOLDEN_RELEASE_MATERIALIZED',
                       'LABELING', 'READY_TO_PUBLISH', snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("candidateId", command.candidateId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("eventId", command.eventId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden materialization event was not inserted");
    }

    private Mono<Void> updateProgramReady(MaterializeRelease command) {
        return exact(database.sql("""
                UPDATE push_quality_golden_programs
                   SET status = 'READY_TO_PUBLISH',
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'LABELING'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .fetch().rowsUpdated(),
            "Golden program materialization CAS failed");
    }

    private Mono<ReleaseDecision> decideOnce(DecideRelease command) {
        return lockDecision(command)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_DECISION_NOT_READY_OR_STALE"
            )))
            .flatMap(candidate -> insertContaminationIfApproved(
                    command, candidate
                )
                .then(insertDecision(command))
                .then(insertDecisionEvent(command, candidate))
                .then(updateProgramDecision(command, candidate))
                .then(findDecision(command.decisionId(), false)))
            .flatMap(result -> insertReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_RELEASE_DECIDE", command.idempotencyKeyHash(),
                command.requestFingerprint(), command.decisionId(),
                command.correlationId(), command.occurredAt(),
                decisionResponse(result)
            ).thenReturn(result));
    }

    private Mono<ReleaseCandidate> lockDecision(DecideRelease command) {
        return database.sql("""
                SELECT candidate.id, candidate.program_id,
                       candidate.project_id, candidate.dataset_id,
                       candidate.revision_id,
                       'PENDING_QA_DECISION' AS status,
                       candidate.selected_item_count,
                       candidate.evaluator_count,
                       candidate.revision_content_hash,
                       candidate.release_hash,
                       program.aggregate_revision,
                       candidate.created_at
                  FROM push_quality_golden_programs program
                  JOIN push_quality_golden_release_candidates candidate
                    ON candidate.program_id = program.id
                   AND candidate.project_id = program.project_id
                  JOIN push_quality_golden_program_participants participant
                    ON participant.program_id = program.id
                   AND participant.project_id = program.project_id
                   AND participant.participant_role = 'QA_LEAD'
                   AND participant.participant_user_id = :actorUserId
                   AND participant.revoked_at IS NULL
                  JOIN project_memberships membership
                    ON membership.id = participant.membership_id
                   AND membership.project_id = participant.project_id
                   AND membership.user_id = participant.participant_user_id
                   AND membership.revoked_at IS NULL
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                   AND program.status = 'READY_TO_PUBLISH'
                   AND program.aggregate_revision = :expectedRevision
                   AND candidate.id = :candidateId
                   AND candidate.release_hash = :releaseHash
                   AND push_quality_golden_role_allowed_v758(
                       :actorUserId, 'QA_LEAD'
                   )
                 FOR UPDATE OF program
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("candidateId", command.candidateId())
            .bind("releaseHash", command.releaseHash())
            .map((row, ignored) -> candidate(row, false)).one();
    }

    private Mono<Void> insertContaminationIfApproved(
        DecideRelease command,
        ReleaseCandidate candidate
    ) {
        if (!"APPROVED".equals(command.verdict())) {
            return Mono.empty();
        }
        return exact(database.sql("""
                INSERT INTO push_evaluator_quality_revision_contamination_events (
                    id, project_id, revision_id, event_sequence,
                    target_status, reason_code, rationale, actor_id,
                    request_hash, idempotency_key_hash, occurred_at
                ) VALUES (
                    :eventId, :projectId, :revisionId, 1,
                    'CLEAN', NULL, :rationale, :actorId,
                    :requestHash, :idempotencyKeyHash, :occurredAt
                )
                """)
            .bind("eventId", command.contaminationEventId())
            .bind("projectId", command.projectId())
            .bind("revisionId", candidate.revisionId())
            .bind("rationale", command.rationale())
            .bind("actorId", command.actorId())
            .bind("requestHash", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden release CLEAN attestation was not inserted");
    }

    private Mono<Void> insertDecision(DecideRelease command) {
        return exact(database.sql("""
                INSERT INTO push_quality_golden_release_decisions (
                    id, candidate_id, program_id, project_id,
                    qa_lead_user_id, verdict, rationale,
                    system_recommendation, release_hash,
                    request_fingerprint, idempotency_key_hash,
                    correlation_id, decided_at
                ) VALUES (
                    :decisionId, :candidateId, :programId, :projectId,
                    :qaLeadUserId, :verdict, :rationale,
                    :systemRecommendation, :releaseHash,
                    :requestFingerprint, :idempotencyKeyHash,
                    :correlationId, :occurredAt
                )
                """)
            .bind("decisionId", command.decisionId())
            .bind("candidateId", command.candidateId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("qaLeadUserId", command.actorUserId())
            .bind("verdict", command.verdict())
            .bind("rationale", command.rationale())
            .bind("systemRecommendation", command.systemRecommendation())
            .bind("releaseHash", command.releaseHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(), "Golden release decision was not inserted");
    }

    private Mono<Void> insertDecisionEvent(
        DecideRelease command,
        ReleaseCandidate candidate
    ) {
        String approved = "APPROVED".equals(command.verdict())
            ? "GOLDEN_RELEASE_APPROVED" : "GOLDEN_RELEASE_REJECTED";
        String targetStatus = "APPROVED".equals(command.verdict())
            ? "PUBLISHED" : "CANCELLED";
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-program-event-v1");
        snapshot.put("eventType", approved);
        snapshot.put("programId", command.programId());
        snapshot.put("projectId", command.projectId());
        snapshot.put("candidateId", command.candidateId());
        snapshot.put("datasetId", candidate.datasetId());
        snapshot.put("revisionId", candidate.revisionId());
        snapshot.put("systemRecommendation", command.systemRecommendation());
        snapshot.put("qaLeadVerdict", command.verdict());
        snapshot.put("qaLeadUserId", command.actorUserId());
        snapshot.put("rationale", command.rationale());
        snapshot.put("releaseHash", command.releaseHash());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        return exact(database.sql("""
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                ) VALUES (
                    :eventId, :programId, :projectId,
                    :expectedRevision + 1, :eventType,
                    'READY_TO_PUBLISH', :targetStatus,
                    CAST(:snapshot AS JSONB), encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :actorId, :correlationId, :occurredAt
                )
                """)
            .bind("eventId", command.programEventId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision())
            .bind("eventType", approved)
            .bind("targetStatus", targetStatus)
            .bind("snapshot", json.write(snapshot, "goldenDecisionEvent"))
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(), "Golden release event was not inserted");
    }

    private Mono<Void> updateProgramDecision(
        DecideRelease command,
        ReleaseCandidate candidate
    ) {
        boolean approved = "APPROVED".equals(command.verdict());
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                UPDATE push_quality_golden_programs
                   SET status = :targetStatus,
                       published_dataset_id = :datasetId,
                       published_revision_id = :revisionId,
                       golden_snapshot_hash = :releaseHash,
                       published_at = :publishedAt,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId,
                       updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'READY_TO_PUBLISH'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("targetStatus", approved ? "PUBLISHED" : "CANCELLED")
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedProgramRevision());
        if (approved) {
            spec = spec.bind("datasetId", candidate.datasetId())
                .bind("revisionId", candidate.revisionId())
                .bind("releaseHash", candidate.releaseHash())
                .bind("publishedAt", at(command.occurredAt()));
        } else {
            spec = spec.bindNull("datasetId", UUID.class)
                .bindNull("revisionId", UUID.class)
                .bindNull("releaseHash", String.class)
                .bindNull("publishedAt", OffsetDateTime.class);
        }
        return exact(spec.fetch().rowsUpdated(),
            "Golden release decision CAS failed");
    }

    private Mono<ReleaseCandidate> findCandidate(UUID id, boolean replay) {
        return database.sql("""
                SELECT candidate.id, candidate.program_id,
                       candidate.project_id, candidate.dataset_id,
                       candidate.revision_id,
                       CASE WHEN decision.id IS NULL
                            THEN 'PENDING_QA_DECISION'
                            ELSE decision.verdict END AS status,
                       candidate.selected_item_count,
                       candidate.evaluator_count,
                       candidate.revision_content_hash,
                       candidate.release_hash,
                       program.aggregate_revision,
                       candidate.created_at
                  FROM push_quality_golden_release_candidates candidate
                  JOIN push_quality_golden_programs program
                    ON program.id = candidate.program_id
                   AND program.project_id = candidate.project_id
             LEFT JOIN push_quality_golden_release_decisions decision
                    ON decision.candidate_id = candidate.id
                 WHERE candidate.id = :id
                """)
            .bind("id", id)
            .map((row, ignored) -> candidate(row, replay)).one();
    }

    private Mono<ReleaseDecision> findDecision(UUID id, boolean replay) {
        return database.sql("""
                SELECT decision.id, decision.candidate_id,
                       decision.program_id, decision.project_id,
                       candidate.dataset_id, candidate.revision_id,
                       decision.verdict, decision.system_recommendation,
                       program.status, decision.release_hash,
                       program.aggregate_revision, decision.decided_at
                  FROM push_quality_golden_release_decisions decision
                  JOIN push_quality_golden_release_candidates candidate
                    ON candidate.id = decision.candidate_id
                   AND candidate.program_id = decision.program_id
                   AND candidate.project_id = decision.project_id
                  JOIN push_quality_golden_programs program
                    ON program.id = decision.program_id
                   AND program.project_id = decision.project_id
                 WHERE decision.id = :id
                """)
            .bind("id", id)
            .map((row, ignored) -> new ReleaseDecision(
                required(row, "id", UUID.class),
                required(row, "candidate_id", UUID.class),
                required(row, "program_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "revision_id", UUID.class),
                required(row, "verdict", String.class),
                required(row, "system_recommendation", String.class),
                required(row, "status", String.class),
                required(row, "release_hash", String.class),
                required(row, "aggregate_revision", Long.class),
                instant(row, "decided_at"), replay
            )).one();
    }

    private Mono<ReleaseCandidate> replayCandidate(
        MaterializeRelease command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.candidateId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_MATERIALIZE_KEY_REUSED"
            ));
        }
        return findCandidate(receipt.resourceId(), true);
    }

    private Mono<ReleaseDecision> replayDecision(
        DecideRelease command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.decisionId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_DECISION_KEY_REUSED"
            ));
        }
        return findDecision(receipt.resourceId(), true);
    }

    private record Receipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private Mono<Void> lockCommand(
        String operation,
        UUID projectId,
        String actorId,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-release:' || :operation || ':'
                    || :projectId::TEXT || ':' || :actorId || ':'
                    || :idempotencyKeyHash,
                    761
                ))
                """)
            .bind("operation", operation)
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .fetch().rowsUpdated().then();
    }

    private Mono<Receipt> findReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT resource_id, request_hash, response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = :commandType
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class),
                json.read(row.get("response_json"), "response_json")
            )).one();
    }

    private Mono<Void> insertReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash,
        String requestHash,
        UUID resourceId,
        UUID correlationId,
        Instant createdAt,
        Map<String, Object> response
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, :commandType,
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    CAST(:responseJson AS JSONB), :correlationId, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", projectId)
            .bind("actorId", actorId)
            .bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("requestHash", requestHash)
            .bind("resourceId", resourceId)
            .bind("responseJson", json.write(response, "goldenReleaseReceipt"))
            .bind("correlationId", correlationId)
            .bind("createdAt", at(createdAt))
            .fetch().rowsUpdated().then();
    }

    private static ReleaseCandidate candidate(Row row, boolean replay) {
        return new ReleaseCandidate(
            required(row, "id", UUID.class),
            required(row, "program_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "revision_id", UUID.class),
            required(row, "status", String.class),
            number(row, "selected_item_count"),
            number(row, "evaluator_count"),
            required(row, "revision_content_hash", String.class),
            required(row, "release_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "created_at"), replay
        );
    }

    private static Map<String, Object> candidateResponse(
        ReleaseCandidate value
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("candidateId", value.candidateId());
        response.put("programId", value.programId());
        response.put("projectId", value.projectId());
        response.put("datasetId", value.datasetId());
        response.put("revisionId", value.revisionId());
        response.put("status", value.status());
        response.put("itemCount", value.itemCount());
        response.put("evaluatorCount", value.evaluatorCount());
        response.put("revisionContentHash", value.revisionContentHash());
        response.put("releaseHash", value.releaseHash());
        response.put("programRevision", value.programRevision());
        response.put("materializedAt", value.materializedAt().toString());
        response.put("idempotentReplay", false);
        return response;
    }

    private static Map<String, Object> decisionResponse(
        ReleaseDecision value
    ) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("decisionId", value.decisionId());
        response.put("candidateId", value.candidateId());
        response.put("programId", value.programId());
        response.put("projectId", value.projectId());
        response.put("datasetId", value.datasetId());
        response.put("revisionId", value.revisionId());
        response.put("verdict", value.verdict());
        response.put("systemRecommendation", value.systemRecommendation());
        response.put("status", value.status());
        response.put("releaseHash", value.releaseHash());
        response.put("programRevision", value.programRevision());
        response.put("decidedAt", value.decidedAt().toString());
        response.put("idempotentReplay", false);
        return response;
    }

    private static Mono<Void> exact(Mono<Long> count, String message) {
        return count.flatMap(value -> value == 1
            ? Mono.empty()
            : Mono.error(new IllegalStateException(message)));
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) throw missing(column);
        return value.toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) throw missing(column);
        return value.intValue();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) throw missing(column);
        return value;
    }

    private static IllegalStateException missing(String column) {
        return new IllegalStateException(
            "Missing required Golden release column: " + column
        );
    }
}
