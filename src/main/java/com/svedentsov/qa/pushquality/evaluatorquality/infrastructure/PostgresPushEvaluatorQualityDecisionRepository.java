package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class PostgresPushEvaluatorQualityDecisionRepository
    implements PushEvaluatorQualityDecisionPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityDecisionRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.json = new PushR2dbcJsonCodec(mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    private record ContextRow(
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        ComparisonStatus status,
        ComparisonType type,
        EvaluatorVersionRef candidate,
        UUID policyVersionId,
        RecommendationStatus recommendation,
        JsonNode recommendationReasons,
        String contentHash,
        long comparisonRevision,
        long baselineAtCreation,
        long currentBaselineRevision
    ) {
    }

    @Override
    public Mono<DecisionContext> context(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    ) {
        Mono<ContextRow> base = database.sql("""
                SELECT comparison.id, comparison.project_id,
                       comparison.evaluator_code, comparison.status,
                       comparison.comparison_type,
                       comparison.candidate_version_id,
                       comparison.candidate_version_number,
                       comparison.candidate_artifact_digest,
                       comparison.candidate_author_id,
                       comparison.policy_version_id,
                       comparison.recommendation,
                       comparison.recommendation_reasons,
                       comparison.content_hash,
                       comparison.aggregate_revision,
                       comparison.baseline_head_revision_at_creation,
                       COALESCE(head.aggregate_revision, 0)
                           AS current_baseline_revision
                  FROM push_evaluator_quality_comparisons comparison
                  LEFT JOIN push_evaluator_quality_baseline_heads head
                    ON head.project_id = comparison.project_id
                   AND head.evaluator_code = comparison.evaluator_code
                 WHERE comparison.project_id = :projectId
                   AND comparison.evaluator_code = :evaluatorCode
                   AND comparison.id = :comparisonId
                """)
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode)
            .bind("comparisonId", comparisonId)
            .map((row, ignored) -> new ContextRow(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                ComparisonStatus.valueOf(required(row, "status", String.class)),
                ComparisonType.valueOf(required(
                    row, "comparison_type", String.class
                )),
                new EvaluatorVersionRef(
                    required(row, "candidate_version_id", UUID.class),
                    required(row, "candidate_version_number", Integer.class),
                    required(row, "candidate_artifact_digest", String.class),
                    required(row, "candidate_author_id", String.class)
                ),
                required(row, "policy_version_id", UUID.class),
                RecommendationStatus.valueOf(required(
                    row, "recommendation", String.class
                )),
                nullableJson(row, "recommendation_reasons"),
                required(row, "content_hash", String.class),
                required(row, "aggregate_revision", Long.class),
                required(row, "baseline_head_revision_at_creation", Long.class),
                required(row, "current_baseline_revision", Long.class)
            )).one();
        Mono<Set<String>> participants = database.sql("""
                SELECT DISTINCT vote.reviewer_id
                  FROM push_evaluator_quality_comparison_slices slice
                  JOIN push_evaluator_quality_observations observation
                    ON observation.id IN (
                        slice.candidate_observation_id,
                        slice.baseline_observation_id
                    )
                  JOIN push_quality_annotation_votes vote
                    ON vote.batch_id = observation.annotation_batch_id
                 WHERE slice.comparison_id = :comparisonId
                """)
            .bind("comparisonId", comparisonId)
            .map((row, ignored) -> required(row, "reviewer_id", String.class))
            .all().collect(java.util.stream.Collectors.toUnmodifiableSet());
        return Mono.zip(base, participants.defaultIfEmpty(Set.of()))
            .map(parts -> {
                ContextRow value = parts.getT1();
                return new DecisionContext(
                    value.comparisonId(), value.projectId(), value.evaluatorCode(),
                    value.status(), value.type(), value.candidate(),
                    value.policyVersionId(), value.recommendation(),
                    value.recommendationReasons(), value.contentHash(),
                    value.comparisonRevision(), value.baselineAtCreation(),
                    value.currentBaselineRevision(), parts.getT2()
                );
            });
    }

    @Override
    public Mono<DecisionCommitted> decide(DecideCommand command) {
        return transactions.transactional(Mono.defer(() ->
            lock(command.context().projectId(), command.context().evaluatorCode())
                .then(findReceipt(
                    command.context().projectId(), command.actorId(),
                    "COMPARISON_DECIDE", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? committed(receipt.get().resourceId()) : Mono.empty();
                    }
                    return insertDecision(command)
                        .flatMap(decision -> applyBaseline(command, decision)
                            .then(insertAudit(command, decision))
                            .then(insertReceipt(
                                command.context().projectId(), command.actorId(),
                                "COMPARISON_DECIDE", command.idempotencyKeyHash(),
                                command.requestHash(), decision.eventId(),
                                command.correlationId(), command.now(),
                                java.util.Map.of(
                                    "eventId", decision.eventId(),
                                    "verdict", decision.verdict().name()
                                )
                            )).then(committed(decision.eventId())));
                })
        ));
    }

    @Override
    public Mono<BaselineHead> golden(GoldenCommand command) {
        return transactions.transactional(Mono.defer(() ->
            lock(command.projectId(), command.evaluatorCode())
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "GOLDEN_BASELINE_EVENT", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? head(command.projectId(), command.evaluatorCode())
                            : Mono.empty();
                    }
                    return ensureHead(
                            command.projectId(), command.evaluatorCode(),
                            command.actorId(), command.now()
                        )
                        .then(updateGolden(command))
                        .then(insertGoldenEvent(command))
                        .then(insertAudit(command))
                        .then(insertReceipt(
                            command.projectId(), command.actorId(),
                            "GOLDEN_BASELINE_EVENT",
                            command.idempotencyKeyHash(), command.requestHash(),
                            command.eventId(), command.correlationId(), command.now(),
                            java.util.Map.of(
                                "eventId", command.eventId(),
                                "eventType", command.pin() ? "PINNED" : "UNPINNED"
                            )
                        ))
                        .then(head(command.projectId(), command.evaluatorCode()));
                })
        ));
    }

    @Override
    public Mono<BaselineHead> head(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT head.project_id, head.evaluator_code,
                       head.approved_version_id,
                       head.approved_version_number,
                       head.approved_artifact_digest,
                       head.approved_decision_id,
                       approved_version.created_by AS approved_author,
                       head.golden_version_id, head.golden_version_number,
                       head.golden_artifact_digest,
                       golden_version.created_by AS golden_author,
                       head.aggregate_revision, head.monotonic_sequence,
                       head.updated_by, head.updated_at
                  FROM push_evaluator_quality_baseline_heads head
                  LEFT JOIN push_evaluator_template_versions approved_version
                    ON approved_version.id = head.approved_version_id
                   AND approved_version.evaluator_code = head.evaluator_code
                  LEFT JOIN push_evaluator_template_versions golden_version
                    ON golden_version.id = head.golden_version_id
                   AND golden_version.evaluator_code = head.evaluator_code
                 WHERE head.project_id = :projectId
                   AND head.evaluator_code = :evaluatorCode
                """)
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> baselineHead(row)).one();
    }

    private Mono<DecisionCommitted> insertDecision(DecideCommand command) {
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_decisions (
                    id, comparison_id, project_id, evaluator_code,
                    verdict, decision_subtype, actor_id, rationale,
                    recommendation_snapshot, comparison_content_hash,
                    aggregate_revision, baseline_head_revision,
                    idempotency_key_hash, correlation_id, decided_at
                )
                SELECT :id, comparison.id, comparison.project_id,
                       comparison.evaluator_code, :verdict, :subtype,
                       :actorId, :rationale, comparison.recommendation,
                       comparison.content_hash,
                       COALESCE((
                           SELECT max(existing.aggregate_revision)
                             FROM push_evaluator_quality_decisions existing
                            WHERE existing.comparison_id = comparison.id
                       ), comparison.aggregate_revision) + 1,
                       COALESCE(head.aggregate_revision, 0),
                       :idempotencyKeyHash, :correlationId, :now
                  FROM push_evaluator_quality_comparisons comparison
                  LEFT JOIN push_evaluator_quality_baseline_heads head
                    ON head.project_id = comparison.project_id
                   AND head.evaluator_code = comparison.evaluator_code
                 WHERE comparison.id = :comparisonId
                   AND comparison.project_id = :projectId
                   AND comparison.evaluator_code = :evaluatorCode
                RETURNING id
                """)
            .bind("id", command.eventId()).bind("verdict", command.verdict().name())
            .bind("subtype", command.subtype().name()).bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("correlationId", command.correlationId()).bind("now", at(command.now()))
            .bind("comparisonId", command.context().comparisonId())
            .bind("projectId", command.context().projectId())
            .bind("evaluatorCode", command.context().evaluatorCode());
        sql = bindNullable(sql, "rationale", command.rationale(), String.class);
        return sql.map((row, ignored) -> required(row, "id", UUID.class)).one()
            .flatMap(this::committed);
    }

    private Mono<Void> applyBaseline(
        DecideCommand command,
        DecisionCommitted decision
    ) {
        if (command.verdict() == HumanVerdict.APPROVED) {
            return promote(command, decision);
        }
        if (command.verdict() == HumanVerdict.REVOKED) {
            return revoke(command, decision);
        }
        return Mono.empty();
    }

    private Mono<Void> promote(DecideCommand command, DecisionCommitted decision) {
        return ensureHead(
                command.context().projectId(), command.context().evaluatorCode(),
                command.actorId(), command.now()
            )
            .then(database.sql("""
                    UPDATE push_evaluator_quality_baseline_heads
                       SET approved_version_id = :versionId,
                           approved_version_number = :versionNumber,
                           approved_artifact_digest = :artifactDigest,
                           approved_decision_id = :decisionId,
                           aggregate_revision = aggregate_revision + 1,
                           monotonic_sequence = monotonic_sequence + 1,
                           updated_by = :actorId, updated_at = :now
                     WHERE project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                       AND aggregate_revision = :expectedRevision
                    """)
                .bind("versionId", command.context().candidate().versionId())
                .bind("versionNumber", command.context().candidate().versionNumber())
                .bind("artifactDigest", command.context().candidate().artifactDigest())
                .bind("decisionId", decision.eventId()).bind("actorId", command.actorId())
                .bind("now", at(command.now()))
                .bind("projectId", command.context().projectId())
                .bind("evaluatorCode", command.context().evaluatorCode())
                .bind("expectedRevision", command.context().currentBaselineHeadRevision())
                .fetch().rowsUpdated()
                .filter(count -> count == 1)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Evaluator baseline promotion CAS failed"
                )))
                .then())
            .then(insertBaselineEvent(
                command, decision, "PROMOTED", command.context().candidate()
            ));
    }

    private Mono<Void> revoke(DecideCommand command, DecisionCommitted decision) {
        return previousApproved(command.context().projectId(),
                command.context().evaluatorCode(), command.context().comparisonId())
            .map(Optional::of).defaultIfEmpty(Optional.empty())
            .flatMap(previous -> updateAfterRevoke(command, decision, previous))
            .then(insertBaselineEvent(command, decision, "REVOKED", null));
    }

    private record PreviousApproved(
        EvaluatorVersionRef version,
        UUID decisionId
    ) {
    }

    private Mono<PreviousApproved> previousApproved(
        UUID projectId,
        String evaluatorCode,
        UUID revokedComparison
    ) {
        return database.sql("""
                SELECT event.evaluator_version_id,
                       event.evaluator_version_number,
                       event.artifact_digest, event.decision_id,
                       version.created_by
                  FROM push_evaluator_quality_baseline_events event
                  JOIN push_evaluator_template_versions version
                    ON version.id = event.evaluator_version_id
                   AND version.evaluator_code = event.evaluator_code
                  JOIN push_evaluator_quality_eligible_approvals eligible
                    ON eligible.decision_id = event.decision_id
                   AND eligible.comparison_id = event.comparison_id
                   AND eligible.project_id = event.project_id
                   AND eligible.evaluator_code = event.evaluator_code
                   AND eligible.candidate_version_id
                       = event.evaluator_version_id
                   AND eligible.candidate_version_number
                       = event.evaluator_version_number
                   AND eligible.candidate_artifact_digest
                       = event.artifact_digest
                 WHERE event.project_id = :projectId
                   AND event.evaluator_code = :evaluatorCode
                   AND event.baseline_kind = 'PREVIOUS_APPROVED'
                   AND event.event_type = 'PROMOTED'
                   AND event.comparison_id <> :revokedComparison
                 ORDER BY event.monotonic_sequence DESC
                 LIMIT 1
                """)
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode)
            .bind("revokedComparison", revokedComparison)
            .map((row, ignored) -> new PreviousApproved(
                new EvaluatorVersionRef(
                    required(row, "evaluator_version_id", UUID.class),
                    required(row, "evaluator_version_number", Integer.class),
                    required(row, "artifact_digest", String.class),
                    required(row, "created_by", String.class)
                ), required(row, "decision_id", UUID.class)
            )).one();
    }

    private Mono<Void> updateAfterRevoke(
        DecideCommand command,
        DecisionCommitted decision,
        Optional<PreviousApproved> previous
    ) {
        GenericExecuteSpec sql = database.sql("""
                UPDATE push_evaluator_quality_baseline_heads
                   SET approved_version_id = :versionId,
                       approved_version_number = :versionNumber,
                       approved_artifact_digest = :artifactDigest,
                       approved_decision_id = :approvedDecisionId,
                       aggregate_revision = aggregate_revision + 1,
                       monotonic_sequence = monotonic_sequence + 1,
                       updated_by = :actorId, updated_at = :now
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND approved_decision_id IN (
                       SELECT approved.id
                         FROM push_evaluator_quality_decisions approved
                        WHERE approved.comparison_id = :comparisonId
                          AND approved.verdict = 'APPROVED'
                   )
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .bind("projectId", command.context().projectId())
            .bind("evaluatorCode", command.context().evaluatorCode())
            .bind("comparisonId", command.context().comparisonId())
            .bind("expectedRevision", command.context().currentBaselineHeadRevision());
        PreviousApproved value = previous.orElse(null);
        sql = bindNullable(sql, "versionId",
            value == null ? null : value.version().versionId(), UUID.class);
        sql = bindNullable(sql, "versionNumber",
            value == null ? null : value.version().versionNumber(), Integer.class);
        sql = bindNullable(sql, "artifactDigest",
            value == null ? null : value.version().artifactDigest(), String.class);
        sql = bindNullable(sql, "approvedDecisionId",
            value == null ? null : value.decisionId(), UUID.class);
        return sql.fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Only the active approved evaluator baseline can be revoked"
            )))
            .then();
    }

    private Mono<Void> ensureHead(
        UUID projectId,
        String evaluatorCode,
        String actorId,
        Instant now
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_baseline_heads (
                    project_id, evaluator_code, aggregate_revision,
                    monotonic_sequence, updated_by, updated_at
                ) VALUES (
                    :projectId, :evaluatorCode, 0, 0, :actorId, :now
                ) ON CONFLICT (project_id, evaluator_code) DO NOTHING
                """)
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode)
            .bind("actorId", actorId).bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertBaselineEvent(
        DecideCommand command,
        DecisionCommitted decision,
        String eventType,
        EvaluatorVersionRef version
    ) {
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_baseline_events (
                    id, project_id, evaluator_code, baseline_kind,
                    event_type, monotonic_sequence, aggregate_revision,
                    evaluator_version_id, evaluator_version_number,
                    artifact_digest, comparison_id, decision_id,
                    evidence_metadata, actor_id, rationale,
                    idempotency_key_hash, correlation_id, occurred_at
                )
                SELECT :id, head.project_id, head.evaluator_code,
                       'PREVIOUS_APPROVED', :eventType,
                       head.monotonic_sequence, head.aggregate_revision,
                       :versionId, :versionNumber, :artifactDigest,
                       :comparisonId, :decisionId, :evidenceMetadata,
                       :actorId, :rationale, :idempotencyKeyHash,
                       :correlationId, :now
                  FROM push_evaluator_quality_baseline_heads head
                 WHERE head.project_id = :projectId
                   AND head.evaluator_code = :evaluatorCode
                """)
            .bind("id", UUID.randomUUID()).bind("eventType", eventType)
            .bind("comparisonId", command.context().comparisonId())
            .bind("decisionId", decision.eventId())
            .bind("evidenceMetadata", Json.of(write(java.util.Map.of(
                "comparisonContentHash", command.context().contentHash(),
                "policyVersionId", command.context().policyVersionId(),
                "recommendation", command.context().recommendation().name()
            ))))
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("correlationId", command.correlationId())
            .bind("now", at(command.now()))
            .bind("projectId", command.context().projectId())
            .bind("evaluatorCode", command.context().evaluatorCode());
        sql = bindNullable(sql, "versionId",
            version == null ? null : version.versionId(), UUID.class);
        sql = bindNullable(sql, "versionNumber",
            version == null ? null : version.versionNumber(), Integer.class);
        sql = bindNullable(sql, "artifactDigest",
            version == null ? null : version.artifactDigest(), String.class);
        sql = bindNullable(sql, "rationale", command.rationale(), String.class);
        return sql.fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator baseline event append failed"
            )))
            .then();
    }

    private Mono<Void> updateGolden(GoldenCommand command) {
        GenericExecuteSpec sql = database.sql("""
                UPDATE push_evaluator_quality_baseline_heads
                   SET golden_version_id = :versionId,
                       golden_version_number = :versionNumber,
                       golden_artifact_digest = :artifactDigest,
                       aggregate_revision = aggregate_revision + 1,
                       monotonic_sequence = monotonic_sequence + 1,
                       updated_by = :actorId, updated_at = :now
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedHeadRevision());
        sql = bindNullable(sql, "versionId",
            command.version() == null ? null : command.version().versionId(), UUID.class);
        sql = bindNullable(sql, "versionNumber",
            command.version() == null ? null : command.version().versionNumber(), Integer.class);
        sql = bindNullable(sql, "artifactDigest",
            command.version() == null ? null : command.version().artifactDigest(), String.class);
        return sql.fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertGoldenEvent(GoldenCommand command) {
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_baseline_events (
                    id, project_id, evaluator_code, baseline_kind,
                    event_type, monotonic_sequence, aggregate_revision,
                    evaluator_version_id, evaluator_version_number,
                    artifact_digest, evidence_metadata, actor_id, rationale,
                    idempotency_key_hash, correlation_id, occurred_at
                )
                SELECT :id, head.project_id, head.evaluator_code, 'GOLDEN',
                       :eventType, head.monotonic_sequence,
                       head.aggregate_revision, :versionId, :versionNumber,
                       :artifactDigest, :evidenceMetadata, :actorId,
                       :rationale, :idempotencyKeyHash, :correlationId, :now
                  FROM push_evaluator_quality_baseline_heads head
                 WHERE head.project_id = :projectId
                   AND head.evaluator_code = :evaluatorCode
                """)
            .bind("id", command.eventId())
            .bind("eventType", command.pin() ? "PINNED" : "UNPINNED")
            .bind("evidenceMetadata", Json.of(write(java.util.Map.of(
                "event", command.pin() ? "PINNED" : "UNPINNED"
            ))))
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("correlationId", command.correlationId())
            .bind("now", at(command.now())).bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode());
        sql = bindNullable(sql, "versionId",
            command.version() == null ? null : command.version().versionId(), UUID.class);
        sql = bindNullable(sql, "versionNumber",
            command.version() == null ? null : command.version().versionNumber(), Integer.class);
        sql = bindNullable(sql, "artifactDigest",
            command.version() == null ? null : command.version().artifactDigest(), String.class);
        sql = bindNullable(sql, "rationale", command.rationale(), String.class);
        return sql.fetch().rowsUpdated().then();
    }

    private Mono<DecisionCommitted> committed(UUID eventId) {
        return database.sql("""
                SELECT decision.id, decision.comparison_id, decision.verdict,
                       decision.decision_subtype, decision.actor_id,
                       decision.rationale, decision.recommendation_snapshot,
                       decision.comparison_content_hash,
                       decision.aggregate_revision,
                       COALESCE(head.aggregate_revision,
                                decision.baseline_head_revision)
                           AS baseline_head_revision,
                       COALESCE(head.monotonic_sequence, 0)
                           AS monotonic_sequence,
                       decision.decided_at
                  FROM push_evaluator_quality_decisions decision
                  LEFT JOIN push_evaluator_quality_baseline_heads head
                    ON head.project_id = decision.project_id
                   AND head.evaluator_code = decision.evaluator_code
                 WHERE decision.id = :eventId
                """)
            .bind("eventId", eventId)
            .map((row, ignored) -> new DecisionCommitted(
                required(row, "id", UUID.class),
                required(row, "comparison_id", UUID.class),
                HumanVerdict.valueOf(required(row, "verdict", String.class)),
                DecisionSubtype.valueOf(required(row, "decision_subtype", String.class)),
                required(row, "actor_id", String.class),
                row.get("rationale", String.class),
                RecommendationStatus.valueOf(required(
                    row, "recommendation_snapshot", String.class
                )),
                required(row, "comparison_content_hash", String.class),
                required(row, "aggregate_revision", Long.class),
                required(row, "baseline_head_revision", Long.class),
                required(row, "monotonic_sequence", Long.class),
                instant(row, "decided_at")
            )).one();
    }

    private BaselineHead baselineHead(Row row) {
        UUID approvedId = row.get("approved_version_id", UUID.class);
        UUID goldenId = row.get("golden_version_id", UUID.class);
        return new BaselineHead(
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            approvedId == null ? null : new EvaluatorVersionRef(
                approvedId, required(row, "approved_version_number", Integer.class),
                required(row, "approved_artifact_digest", String.class),
                required(row, "approved_author", String.class)
            ), row.get("approved_decision_id", UUID.class),
            goldenId == null ? null : new EvaluatorVersionRef(
                goldenId, required(row, "golden_version_number", Integer.class),
                required(row, "golden_artifact_digest", String.class),
                required(row, "golden_author", String.class)
            ), required(row, "aggregate_revision", Long.class),
            required(row, "monotonic_sequence", Long.class),
            required(row, "updated_by", String.class), instant(row, "updated_at")
        );
    }

    private Mono<Void> insertAudit(DecideCommand command, DecisionCommitted decision) {
        return insertAudit(
            command.context().projectId(), command.context().evaluatorCode(),
            "COMPARISON", command.context().comparisonId(),
            "COMPARISON_" + command.verdict().name(), command.actorId(),
            command.correlationId(), command.now(),
            java.util.Map.of(
                "decisionId", decision.eventId(),
                "recommendation", command.context().recommendation().name()
            )
        );
    }

    private Mono<Void> insertAudit(GoldenCommand command) {
        return insertAudit(
            command.projectId(), command.evaluatorCode(), "BASELINE_HEAD",
            command.eventId(), command.pin() ? "GOLDEN_PINNED" : "GOLDEN_UNPINNED",
            command.actorId(), command.correlationId(), command.now(),
            java.util.Map.of("eventId", command.eventId())
        );
    }

    private Mono<Void> insertAudit(
        UUID projectId, String evaluatorCode, String aggregateType,
        UUID aggregateId, String action, String actorId,
        UUID correlationId, Instant now, Object metadata
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_audit_events (
                    id, project_id, evaluator_code, aggregate_type,
                    aggregate_id, action_code, actor_id, correlation_id,
                    safe_metadata, occurred_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, :aggregateType,
                    :aggregateId, :action, :actorId, :correlationId,
                    :metadata, :now
                )
                """)
            .bind("id", UUID.randomUUID()).bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("aggregateType", aggregateType).bind("aggregateId", aggregateId)
            .bind("action", action).bind("actorId", actorId)
            .bind("correlationId", correlationId)
            .bind("metadata", Json.of(write(metadata))).bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private record Receipt(UUID resourceId, String requestHash) {
    }

    private Mono<Receipt> findReceipt(
        UUID projectId, String actorId, String commandType, String key
    ) {
        return database.sql("""
                SELECT resource_id, request_hash
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId AND actor_id = :actorId
                   AND command_type = :commandType
                   AND idempotency_key_hash = :key
                """)
            .bind("projectId", projectId).bind("actorId", actorId)
            .bind("commandType", commandType).bind("key", key)
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class)
            )).one();
    }

    private Mono<Void> insertReceipt(
        UUID projectId, String actorId, String commandType,
        String key, String requestHash, UUID resourceId,
        UUID correlationId, Instant now, Object response
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, :commandType,
                    :key, :requestHash, :resourceId,
                    :response, :correlationId, :now
                )
                """)
            .bind("id", UUID.randomUUID()).bind("projectId", projectId)
            .bind("actorId", actorId).bind("commandType", commandType)
            .bind("key", key).bind("requestHash", requestHash)
            .bind("resourceId", resourceId).bind("response", Json.of(write(response)))
            .bind("correlationId", correlationId).bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> lock(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-evaluator-quality-baseline:' || :projectId::TEXT
                    || ':' || :evaluatorCode, 743
                ))
                """)
            .bind("projectId", projectId).bind("evaluatorCode", evaluatorCode)
            .fetch().rowsUpdated().then();
    }

    private JsonNode nullableJson(Row row, String column) {
        Json value = row.get(column, Json.class);
        return value == null ? null : json.read(value, column);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalArgumentException("Cannot encode decision JSON", failure);
        }
    }

    private static <T> GenericExecuteSpec bindNullable(
        GenericExecuteSpec sql, String name, T value, Class<T> type
    ) {
        return value == null ? sql.bindNull(name, type) : sql.bind(name, value);
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
