package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReadinessPort;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenReadinessRepository
    implements PushGoldenReadinessPort {

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenReadinessRepository(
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
    public Mono<ProgramContext> findContext(UUID projectId, UUID programId) {
        return database.sql("""
                SELECT program.id, program.project_id, program.status,
                       program.aggregate_revision,
                       program.expected_evaluator_count,
                       COALESCE(program.source_item_count, 0)
                           AS source_item_count,
                       program.target_increment,
                       program.maximum_target_per_evaluator,
                       program.minimum_oracle_positive,
                       program.minimum_oracle_negative,
                       program.minimum_slice_size,
                       program.minimum_agreement_alpha,
                       program.maximum_agreement_ci_half_width
                  FROM push_quality_golden_programs program
                 WHERE program.id = :programId
                   AND program.project_id = :projectId
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ProgramContext(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "source_item_count"),
                number(row, "target_increment"),
                number(row, "maximum_target_per_evaluator"),
                number(row, "minimum_oracle_positive"),
                number(row, "minimum_oracle_negative"),
                number(row, "minimum_slice_size"),
                decimal(row, "minimum_agreement_alpha"),
                decimal(row, "maximum_agreement_ci_half_width")
            )).one();
    }

    @Override
    public Flux<Observation> listObservations(
        UUID projectId,
        UUID programId
    ) {
        return database.sql("""
                SELECT plan.id AS plan_id, plan.evaluator_code,
                       plan.aggregate_revision AS plan_revision,
                       plan.required_target, plan.maximum_target,
                       batch.id AS batch_id,
                       batch.aggregate_revision AS batch_revision,
                       batch.status AS batch_status,
                       COALESCE(policy.policy_json -> 'outcomeMapping',
                                '{}'::JSONB) AS outcome_mapping,
                       COALESCE(policy.policy_json -> 'mandatorySliceFloors',
                                '[]'::JSONB) AS mandatory_slice_floors,
                       unit.id AS unit_id, unit.ordinal,
                       unit.assignment_state,
                       CASE
                           WHEN adjudicator.label IS NOT NULL
                               THEN adjudicator.label
                           WHEN reviewer_a.label IS NOT NULL
                            AND reviewer_a.label = reviewer_b.label
                               THEN reviewer_a.label
                           ELSE NULL
                       END AS final_label,
                       reviewer_a.label AS reviewer_a_label,
                       reviewer_b.label AS reviewer_b_label,
                       source.slice_codes
                  FROM push_quality_golden_evaluator_plans plan
                  JOIN push_quality_annotation_batches batch
                    ON batch.id = plan.annotation_batch_id
                   AND batch.project_id = plan.project_id
                   AND batch.evaluator_code = plan.evaluator_code
                   AND batch.golden_program_id = plan.program_id
                   AND batch.golden_evaluator_plan_id = plan.id
                   AND batch.source_type = 'GOLDEN_HELD_OUT'
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = plan.policy_version_id
                   AND policy.project_id = plan.project_id
                   AND policy.evaluator_code = plan.evaluator_code
                  JOIN push_quality_annotation_units unit
                    ON unit.batch_id = batch.id
                   AND unit.project_id = batch.project_id
                   AND unit.evaluator_code = batch.evaluator_code
                   AND unit.golden_program_id = plan.program_id
                  JOIN push_quality_golden_source_items source
                    ON source.id = unit.golden_source_item_id
                   AND source.program_id = unit.golden_program_id
                   AND source.project_id = unit.project_id
             LEFT JOIN LATERAL (
                       SELECT vote.label
                         FROM push_quality_annotation_votes vote
                        WHERE vote.unit_id = unit.id
                          AND vote.reviewer_role = 'ADJUDICATOR'
                        ORDER BY vote.vote_revision DESC
                        LIMIT 1
                  ) adjudicator ON TRUE
             LEFT JOIN LATERAL (
                       SELECT vote.label
                         FROM push_quality_annotation_votes vote
                        WHERE vote.unit_id = unit.id
                          AND vote.reviewer_role = 'REVIEWER_A'
                        ORDER BY vote.vote_revision DESC
                        LIMIT 1
                  ) reviewer_a ON TRUE
             LEFT JOIN LATERAL (
                       SELECT vote.label
                         FROM push_quality_annotation_votes vote
                        WHERE vote.unit_id = unit.id
                          AND vote.reviewer_role = 'REVIEWER_B'
                        ORDER BY vote.vote_revision DESC
                        LIMIT 1
                  ) reviewer_b ON TRUE
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                 ORDER BY plan.evaluator_code, unit.ordinal, unit.id
                """)
            .bind("programId", programId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new Observation(
                required(row, "plan_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "plan_revision", Long.class),
                number(row, "required_target"),
                number(row, "maximum_target"),
                required(row, "batch_id", UUID.class),
                required(row, "batch_revision", Long.class),
                required(row, "batch_status", String.class),
                json.read(row.get("outcome_mapping"), "outcome_mapping"),
                json.read(row.get("mandatory_slice_floors"),
                    "mandatory_slice_floors"),
                required(row, "unit_id", UUID.class),
                number(row, "ordinal"),
                required(row, "assignment_state", String.class),
                row.get("final_label", String.class),
                row.get("reviewer_a_label", String.class),
                row.get("reviewer_b_label", String.class),
                json.read(row.get("slice_codes"), "slice_codes")
            )).all();
    }

    @Override
    public Mono<AssessmentResult> recordAssessment(RecordAssessment command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCommand(
                "readiness", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_READINESS_ASSESS", command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayAssessment(command, receipt.get())
                    : recordAssessmentOnce(command))
        ));
    }

    @Override
    public Mono<ExpansionResult> expandWave(ExpandWave command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            lockCommand(
                "expand", command.projectId(), command.actorId(),
                command.idempotencyKeyHash()
            ).then(findReceipt(
                command.projectId(), command.actorId(),
                "GOLDEN_LABELING_EXPAND", command.idempotencyKeyHash()
            )).map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> receipt.isPresent()
                    ? replayExpansion(command, receipt.get())
                    : expandWaveOnce(command))
        ));
    }

    private record Receipt(
        UUID resourceId,
        String requestHash,
        JsonNode response
    ) {
    }

    private record AssessmentLock(
        String status,
        long aggregateRevision,
        int expectedEvaluatorCount,
        int planCount,
        int labelingPlanCount,
        int readyBatchCount,
        int minimumTarget,
        int maximumTarget,
        boolean curatorAllowed
    ) {
    }

    private Mono<AssessmentResult> recordAssessmentOnce(
        RecordAssessment command
    ) {
        return lockAssessment(command)
            .filter(value -> validAssessmentLock(command, value))
            .flatMap(lock -> Flux.fromIterable(command.assessments())
                .concatMap(this::updateAssessmentPlan)
                .reduce(0L, Long::sum)
                .flatMap(updated -> exactCount(
                    updated, lock.expectedEvaluatorCount(),
                    "Golden readiness plan snapshot conflicted"
                ))
                .then(insertAssessmentEvent(command))
                .flatMap(inserted -> exactCount(
                    inserted, 1, "Golden readiness event was not recorded"
                ))
                .then(updateProgramRevision(
                    command.projectId(), command.programId(),
                    command.expectedProgramRevision(), command.actorId(),
                    command.occurredAt()
                ))
                .flatMap(updated -> exactCount(
                    updated, 1, "Golden readiness program revision conflicted"
                ))
                .then(Mono.fromSupplier(() -> assessmentResult(
                    command, lock.expectedEvaluatorCount(), false
                )))
                .flatMap(result -> insertReceipt(
                    command.projectId(), command.actorId(),
                    "GOLDEN_READINESS_ASSESS",
                    command.idempotencyKeyHash(),
                    command.requestFingerprint(), command.programId(),
                    command.correlationId(), command.occurredAt(),
                    assessmentResponse(result)
                ).thenReturn(result))
            );
    }

    private Mono<AssessmentLock> lockAssessment(RecordAssessment command) {
        return database.sql("""
                WITH program AS MATERIALIZED (
                    SELECT value.*
                      FROM push_quality_golden_programs value
                     WHERE value.id = :programId
                       AND value.project_id = :projectId
                     FOR UPDATE
                )
                SELECT program.status, program.aggregate_revision,
                       program.expected_evaluator_count,
                       statistics.plan_count,
                       statistics.labeling_plan_count,
                       statistics.ready_batch_count,
                       statistics.minimum_target,
                       statistics.maximum_target,
                       push_quality_golden_curator_allowed_v761(
                           :actorUserId, program.project_id
                       ) AS curator_allowed
                  FROM program
                 CROSS JOIN LATERAL (
                       SELECT count(plan.id)::INTEGER AS plan_count,
                              count(plan.id) FILTER (
                                  WHERE plan.status = 'LABELING'
                              )::INTEGER AS labeling_plan_count,
                              count(batch.id) FILTER (
                                  WHERE batch.status = 'READY_TO_PUBLISH'
                              )::INTEGER AS ready_batch_count,
                              min(plan.required_target)::INTEGER
                                  AS minimum_target,
                              max(plan.required_target)::INTEGER
                                  AS maximum_target
                         FROM push_quality_golden_evaluator_plans plan
                    LEFT JOIN push_quality_annotation_batches batch
                           ON batch.id = plan.annotation_batch_id
                          AND batch.project_id = plan.project_id
                          AND batch.evaluator_code = plan.evaluator_code
                        WHERE plan.program_id = program.id
                          AND plan.project_id = program.project_id
                 ) statistics
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> new AssessmentLock(
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "plan_count"),
                number(row, "labeling_plan_count"),
                number(row, "ready_batch_count"),
                number(row, "minimum_target"),
                number(row, "maximum_target"),
                Boolean.TRUE.equals(row.get("curator_allowed", Boolean.class))
            )).one();
    }

    private static boolean validAssessmentLock(
        RecordAssessment command,
        AssessmentLock lock
    ) {
        return "LABELING".equals(lock.status())
            && lock.aggregateRevision() == command.expectedProgramRevision()
            && lock.expectedEvaluatorCount() == command.assessments().size()
            && lock.planCount() == lock.expectedEvaluatorCount()
            && lock.labelingPlanCount() == lock.expectedEvaluatorCount()
            && lock.readyBatchCount() == lock.expectedEvaluatorCount()
            && lock.minimumTarget() == command.currentTarget()
            && lock.maximumTarget() == command.currentTarget()
            && lock.curatorAllowed();
    }

    private Mono<Long> updateAssessmentPlan(EvaluatorAssessment value) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                UPDATE push_quality_golden_evaluator_plans plan
                   SET status = :status,
                       labeled_count = :labeledCount,
                       oracle_positive_count = :positiveCount,
                       oracle_negative_count = :negativeCount,
                       minimum_slice_count = :minimumSliceCount,
                       agreement_alpha_lower = :agreementAlphaLower,
                       agreement_ci_half_width = :agreementCiHalfWidth,
                       readiness_snapshot = CAST(:readinessSnapshot AS JSONB),
                       readiness_hash = :readinessHash,
                       aggregate_revision = plan.aggregate_revision + 1,
                       updated_by = 'golden-readiness-system',
                       updated_at = now()
                 WHERE plan.id = :planId
                   AND plan.evaluator_code = :evaluatorCode
                   AND plan.status = 'LABELING'
                   AND plan.aggregate_revision = :expectedPlanRevision
                   AND plan.required_target = :requiredTarget
                   AND plan.annotation_batch_id = :batchId
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_annotation_batches batch
                        WHERE batch.id = :batchId
                          AND batch.project_id = plan.project_id
                          AND batch.evaluator_code = plan.evaluator_code
                          AND batch.status = 'READY_TO_PUBLISH'
                          AND batch.aggregate_revision = :expectedBatchRevision
                          AND batch.selected_size = :labeledCount
                          AND batch.adjudicated_size = :labeledCount
                   )
                """)
            .bind("status", value.status())
            .bind("labeledCount", value.labeledCount())
            .bind("positiveCount", value.oraclePositiveCount())
            .bind("negativeCount", value.oracleNegativeCount())
            .bind("minimumSliceCount", value.minimumSliceCount())
            .bind("readinessSnapshot", json.write(
                value.readinessSnapshot(), "readinessSnapshot"
            ))
            .bind("readinessHash", value.readinessHash())
            .bind("planId", value.planId())
            .bind("evaluatorCode", value.evaluatorCode())
            .bind("expectedPlanRevision", value.expectedPlanRevision())
            .bind("requiredTarget", value.requiredTarget())
            .bind("batchId", value.batchId())
            .bind("expectedBatchRevision", value.expectedBatchRevision());
        spec = value.agreementAlphaLower() == null
            ? spec.bindNull("agreementAlphaLower", BigDecimal.class)
            : spec.bind("agreementAlphaLower",
                BigDecimal.valueOf(value.agreementAlphaLower()));
        spec = value.agreementCiHalfWidth() == null
            ? spec.bindNull("agreementCiHalfWidth", BigDecimal.class)
            : spec.bind("agreementCiHalfWidth",
                BigDecimal.valueOf(value.agreementCiHalfWidth()));
        return spec.fetch().rowsUpdated();
    }

    private Mono<Long> insertAssessmentEvent(RecordAssessment command) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-program-event-v1");
        snapshot.put("eventType", "PROGRAM_READINESS_ASSESSED");
        snapshot.put("programId", command.programId());
        snapshot.put("projectId", command.projectId());
        snapshot.put("currentTarget", command.currentTarget());
        snapshot.put("nextTarget", command.nextTarget());
        snapshot.put("recommendation", command.recommendation());
        snapshot.put("readyCount", command.assessments().stream()
            .filter(value -> "READY".equals(value.status())).count());
        snapshot.put("insufficientCount", command.assessments().stream()
            .filter(value -> !"READY".equals(value.status())).count());
        snapshot.put("assessmentHashes", command.assessments().stream()
            .map(EvaluatorAssessment::readinessHash).sorted().toList());
        snapshot.put("requestFingerprint", command.requestFingerprint());
        snapshot.put("curatorUserId", command.actorUserId());
        return database.sql("""
                WITH snapshot(value) AS (
                    SELECT CAST(:snapshot AS JSONB)
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId, :nextRevision,
                       'PROGRAM_READINESS_ASSESSED', 'LABELING', 'LABELING',
                       snapshot.value, encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("snapshot", json.write(snapshot, "readinessEvent"))
            .bind("eventId", command.eventId())
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("nextRevision", command.expectedProgramRevision() + 1)
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private AssessmentResult assessmentResult(
        RecordAssessment command,
        int evaluatorCount,
        boolean replay
    ) {
        int ready = (int) command.assessments().stream()
            .filter(value -> "READY".equals(value.status())).count();
        return new AssessmentResult(
            command.programId(), command.projectId(), "LABELING",
            evaluatorCount, ready, evaluatorCount - ready,
            command.currentTarget(), command.nextTarget(),
            command.recommendation(),
            command.expectedProgramRevision() + 1,
            command.occurredAt(), replay
        );
    }

    private Mono<AssessmentResult> replayAssessment(
        RecordAssessment command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.programId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_READINESS_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        JsonNode value = receipt.response();
        return Mono.just(new AssessmentResult(
            UUID.fromString(value.path("programId").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("evaluatorCount").asInt(),
            value.path("readyCount").asInt(),
            value.path("insufficientCount").asInt(),
            value.path("currentTarget").asInt(),
            value.path("nextTarget").isNull() ? null
                : value.path("nextTarget").asInt(),
            value.path("recommendation").asText(),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("assessedAt").asText()), true
        ));
    }

    private record ExpansionLock(
        String status,
        long aggregateRevision,
        int evaluatorCount,
        int sourceItemCount,
        int targetIncrement,
        int programMaximumTarget,
        int currentTarget,
        int maximumPlanTarget,
        int readyOrInsufficientCount,
        int insufficientCount,
        int readyBatchCount,
        String recommendation,
        Integer recommendedNextTarget,
        boolean curatorAllowed
    ) {
        int nextTarget() {
            return currentTarget + targetIncrement;
        }
    }

    private Mono<ExpansionResult> expandWaveOnce(ExpandWave command) {
        return lockExpansion(command)
            .filter(value -> validExpansionLock(command, value))
            .flatMap(lock -> updateExpansionBatches(command, lock)
                .flatMap(updated -> exactCount(
                    updated, lock.evaluatorCount(),
                    "Golden wave batch expansion conflicted"
                ))
                .then(insertExpansionUnits(command, lock))
                .flatMap(inserted -> exactCount(
                    inserted,
                    (long) lock.evaluatorCount() * lock.targetIncrement(),
                    "Golden wave unit expansion is incomplete"
                ))
                .then(updateExpansionPlans(command, lock))
                .flatMap(updated -> exactCount(
                    updated, lock.evaluatorCount(),
                    "Golden wave plan expansion conflicted"
                ))
                .then(insertExpansionEvent(command, lock))
                .flatMap(inserted -> exactCount(
                    inserted, 1, "Golden wave expansion event was not recorded"
                ))
                .then(updateProgramRevision(
                    command.projectId(), command.programId(),
                    command.expectedProgramRevision(), command.actorId(),
                    command.occurredAt()
                ))
                .flatMap(updated -> exactCount(
                    updated, 1, "Golden wave program revision conflicted"
                ))
                .then(Mono.fromSupplier(() -> new ExpansionResult(
                    command.programId(), command.projectId(), "LABELING",
                    lock.evaluatorCount(), lock.currentTarget(),
                    lock.nextTarget(),
                    lock.evaluatorCount() * lock.targetIncrement(),
                    command.expectedProgramRevision() + 1,
                    command.occurredAt(), false
                )))
                .flatMap(result -> insertReceipt(
                    command.projectId(), command.actorId(),
                    "GOLDEN_LABELING_EXPAND",
                    command.idempotencyKeyHash(),
                    command.requestFingerprint(), command.programId(),
                    command.correlationId(), command.occurredAt(),
                    expansionResponse(result)
                ).thenReturn(result))
            );
    }

    private Mono<ExpansionLock> lockExpansion(ExpandWave command) {
        return database.sql("""
                WITH program AS MATERIALIZED (
                    SELECT value.*
                      FROM push_quality_golden_programs value
                     WHERE value.id = :programId
                       AND value.project_id = :projectId
                     FOR UPDATE
                )
                SELECT program.status, program.aggregate_revision,
                       program.expected_evaluator_count,
                       program.source_item_count, program.target_increment,
                       program.maximum_target_per_evaluator,
                       statistics.current_target,
                       statistics.maximum_plan_target,
                       statistics.ready_or_insufficient_count,
                       statistics.insufficient_count,
                       statistics.ready_batch_count,
                       latest.event_snapshot ->> 'recommendation'
                           AS recommendation,
                       CASE
                           WHEN latest.event_snapshot ->> 'nextTarget'
                                ~ '^[0-9]+$'
                           THEN (latest.event_snapshot ->> 'nextTarget')::INTEGER
                           ELSE NULL
                       END AS recommended_next_target,
                       push_quality_golden_curator_allowed_v761(
                           :actorUserId, program.project_id
                       ) AS curator_allowed
                  FROM program
                  JOIN push_quality_golden_program_events latest
                    ON latest.program_id = program.id
                   AND latest.project_id = program.project_id
                   AND latest.aggregate_revision = program.aggregate_revision
                   AND latest.event_type = 'PROGRAM_READINESS_ASSESSED'
                 CROSS JOIN LATERAL (
                       SELECT min(plan.required_target)::INTEGER
                                  AS current_target,
                              min(plan.maximum_target)::INTEGER
                                  AS maximum_plan_target,
                              count(plan.id) FILTER (
                                  WHERE plan.status IN (
                                      'READY', 'INSUFFICIENT_EVIDENCE'
                                  )
                              )::INTEGER AS ready_or_insufficient_count,
                              count(plan.id) FILTER (
                                  WHERE plan.status = 'INSUFFICIENT_EVIDENCE'
                              )::INTEGER AS insufficient_count,
                              count(batch.id) FILTER (
                                  WHERE batch.status = 'READY_TO_PUBLISH'
                              )::INTEGER AS ready_batch_count
                         FROM push_quality_golden_evaluator_plans plan
                         JOIN push_quality_annotation_batches batch
                           ON batch.id = plan.annotation_batch_id
                          AND batch.project_id = plan.project_id
                          AND batch.evaluator_code = plan.evaluator_code
                        WHERE plan.program_id = program.id
                          AND plan.project_id = program.project_id
                 ) statistics
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("actorUserId", command.actorUserId())
            .map((row, ignored) -> new ExpansionLock(
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "expected_evaluator_count"),
                number(row, "source_item_count"),
                number(row, "target_increment"),
                number(row, "maximum_target_per_evaluator"),
                number(row, "current_target"),
                number(row, "maximum_plan_target"),
                number(row, "ready_or_insufficient_count"),
                number(row, "insufficient_count"),
                number(row, "ready_batch_count"),
                required(row, "recommendation", String.class),
                nullableNumber(row, "recommended_next_target"),
                Boolean.TRUE.equals(row.get("curator_allowed", Boolean.class))
            )).one();
    }

    private static boolean validExpansionLock(
        ExpandWave command,
        ExpansionLock lock
    ) {
        return "LABELING".equals(lock.status())
            && lock.aggregateRevision() == command.expectedProgramRevision()
            && lock.evaluatorCount() > 0
            && lock.readyOrInsufficientCount() == lock.evaluatorCount()
            && lock.insufficientCount() > 0
            && lock.readyBatchCount() == lock.evaluatorCount()
            && lock.nextTarget() <= lock.sourceItemCount()
            && lock.nextTarget() <= lock.programMaximumTarget()
            && lock.nextTarget() <= lock.maximumPlanTarget()
            && ("EXPAND_BY_" + lock.targetIncrement()).equals(
                lock.recommendation()
            )
            && Objects.equals(lock.recommendedNextTarget(), lock.nextTarget())
            && lock.curatorAllowed();
    }

    private Mono<Long> insertExpansionUnits(
        ExpandWave command,
        ExpansionLock lock
    ) {
        return database.sql("""
                WITH ranked_source AS MATERIALIZED (
                    SELECT source.*,
                           row_number() OVER (
                               ORDER BY source.ordinal, source.id
                           ) AS wave_ordinal
                      FROM push_quality_golden_source_items source
                     WHERE source.program_id = :programId
                       AND source.project_id = :projectId
                       AND source.eligibility_status = 'ELIGIBLE'
                )
                INSERT INTO push_quality_annotation_units (
                    id, batch_id, project_id, evaluator_code,
                    golden_program_id, golden_source_item_id,
                    ordinal, frozen_input_hash, stratum,
                    inclusion_probability, sampling_unit_id, cluster_id,
                    sampling_stage, assignment_state, created_at
                )
                SELECT md5('push-quality-golden-labeling-unit-v1:'
                           || plan.id::TEXT || ':' || source.id::TEXT)::UUID,
                       plan.annotation_batch_id, plan.project_id,
                       plan.evaluator_code, plan.program_id, source.id,
                       source.ordinal, source.content_sha256,
                       source.slice_codes ->> 0, 1.0,
                       source.id::TEXT, source.id::TEXT, 1, 'AVAILABLE',
                       :occurredAt
                  FROM push_quality_golden_evaluator_plans plan
                  JOIN ranked_source source
                    ON source.wave_ordinal > :currentTarget
                   AND source.wave_ordinal <= :nextTarget
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
                """)
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("currentTarget", lock.currentTarget())
            .bind("nextTarget", lock.nextTarget())
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateExpansionBatches(
        ExpandWave command,
        ExpansionLock lock
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_batches batch
                   SET status = 'LABELING',
                       target_size = :nextTarget,
                       selected_size = :nextTarget,
                       selected_sample_manifest =
                           push_quality_golden_sample_snapshot_v761(
                               batch.golden_program_id, batch.project_id,
                               :nextTarget
                           ),
                       selected_sample_hash =
                           push_quality_golden_sample_hash_v761(
                               batch.golden_program_id, batch.project_id,
                               :nextTarget
                           ),
                       sampling_design_digest =
                           push_quality_golden_sampling_design_hash_v761(
                               batch.golden_program_id, batch.project_id,
                               batch.golden_evaluator_plan_id, :nextTarget
                           ),
                       remaining_labels = :increment,
                       aggregate_revision = batch.aggregate_revision + 1,
                       updated_at = :occurredAt
                 WHERE batch.golden_program_id = :programId
                   AND batch.project_id = :projectId
                   AND batch.source_type = 'GOLDEN_HELD_OUT'
                   AND batch.status = 'READY_TO_PUBLISH'
                   AND batch.selected_size = :currentTarget
                   AND batch.adjudicated_size = :currentTarget
                """)
            .bind("nextTarget", lock.nextTarget())
            .bind("increment", lock.targetIncrement())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("currentTarget", lock.currentTarget())
            .fetch().rowsUpdated();
    }

    private Mono<Long> updateExpansionPlans(
        ExpandWave command,
        ExpansionLock lock
    ) {
        return database.sql("""
                UPDATE push_quality_golden_evaluator_plans plan
                   SET status = 'LABELING', required_target = :nextTarget,
                       readiness_snapshot = NULL, readiness_hash = NULL,
                       agreement_alpha_lower = NULL,
                       agreement_ci_half_width = NULL,
                       aggregate_revision = plan.aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE plan.program_id = :programId
                   AND plan.project_id = :projectId
                   AND plan.status IN ('READY', 'INSUFFICIENT_EVIDENCE')
                   AND plan.required_target = :currentTarget
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_annotation_batches batch
                        WHERE batch.id = plan.annotation_batch_id
                          AND batch.status = 'LABELING'
                          AND batch.selected_size = :nextTarget
                   )
                """)
            .bind("nextTarget", lock.nextTarget())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("currentTarget", lock.currentTarget())
            .fetch().rowsUpdated();
    }

    private Mono<Long> insertExpansionEvent(
        ExpandWave command,
        ExpansionLock lock
    ) {
        return database.sql("""
                WITH snapshot(value) AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-program-event-v1',
                        'eventType', 'PROGRAM_LABELING_WAVE_EXPANDED',
                        'programId', :programId::TEXT,
                        'projectId', :projectId::TEXT,
                        'previousTarget', :previousTarget,
                        'expandedTarget', :expandedTarget,
                        'increment', :increment,
                        'evaluatorCount', :evaluatorCount,
                        'addedUnits', :increment * :evaluatorCount,
                        'requestFingerprint', :requestFingerprint,
                        'curatorUserId', :actorUserId::TEXT
                    )
                )
                INSERT INTO push_quality_golden_program_events (
                    id, program_id, project_id, aggregate_revision,
                    event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, :programId, :projectId, :nextRevision,
                       'PROGRAM_LABELING_WAVE_EXPANDED',
                       'LABELING', 'LABELING', snapshot.value,
                       encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :actorId, :correlationId, :occurredAt
                  FROM snapshot
                """)
            .bind("programId", command.programId())
            .bind("projectId", command.projectId())
            .bind("previousTarget", lock.currentTarget())
            .bind("expandedTarget", lock.nextTarget())
            .bind("increment", lock.targetIncrement())
            .bind("evaluatorCount", lock.evaluatorCount())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actorUserId", command.actorUserId())
            .bind("eventId", command.eventId())
            .bind("nextRevision", command.expectedProgramRevision() + 1)
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated();
    }

    private Mono<ExpansionResult> replayExpansion(
        ExpandWave command,
        Receipt receipt
    ) {
        if (!receipt.resourceId().equals(command.programId())
            || !receipt.requestHash().equals(command.requestFingerprint())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_WAVE_EXPANSION_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        JsonNode value = receipt.response();
        return Mono.just(new ExpansionResult(
            UUID.fromString(value.path("programId").asText()),
            UUID.fromString(value.path("projectId").asText()),
            value.path("status").asText(),
            value.path("evaluatorCount").asInt(),
            value.path("previousTarget").asInt(),
            value.path("expandedTarget").asInt(),
            value.path("addedUnits").asInt(),
            value.path("aggregateRevision").asLong(),
            Instant.parse(value.path("expandedAt").asText()), true
        ));
    }

    private Mono<Void> lockCommand(
        String operation,
        UUID projectId,
        String actorId,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-golden-wave:' || :operation || ':'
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
            .bind("responseJson", json.write(response, "goldenWaveReceipt"))
            .bind("correlationId", correlationId)
            .bind("createdAt", at(createdAt))
            .fetch().rowsUpdated().then();
    }

    private Mono<Long> updateProgramRevision(
        UUID projectId,
        UUID programId,
        long expectedRevision,
        String actorId,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_quality_golden_programs
                   SET aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE id = :programId
                   AND project_id = :projectId
                   AND status = 'LABELING'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", actorId)
            .bind("occurredAt", at(occurredAt))
            .bind("programId", programId)
            .bind("projectId", projectId)
            .bind("expectedRevision", expectedRevision)
            .fetch().rowsUpdated();
    }

    private static Map<String, Object> assessmentResponse(
        AssessmentResult result
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("programId", result.programId());
        value.put("projectId", result.projectId());
        value.put("status", result.status());
        value.put("evaluatorCount", result.evaluatorCount());
        value.put("readyCount", result.readyCount());
        value.put("insufficientCount", result.insufficientCount());
        value.put("currentTarget", result.currentTarget());
        value.put("nextTarget", result.nextTarget());
        value.put("recommendation", result.recommendation());
        value.put("aggregateRevision", result.aggregateRevision());
        value.put("assessedAt", result.assessedAt().toString());
        value.put("idempotentReplay", false);
        return value;
    }

    private static Map<String, Object> expansionResponse(
        ExpansionResult result
    ) {
        return Map.of(
            "programId", result.programId(),
            "projectId", result.projectId(),
            "status", result.status(),
            "evaluatorCount", result.evaluatorCount(),
            "previousTarget", result.previousTarget(),
            "expandedTarget", result.expandedTarget(),
            "addedUnits", result.addedUnits(),
            "aggregateRevision", result.aggregateRevision(),
            "expandedAt", result.expandedAt().toString(),
            "idempotentReplay", false
        );
    }

    private static Mono<Long> exactCount(
        long actual,
        long expected,
        String message
    ) {
        return actual == expected ? Mono.just(actual)
            : Mono.error(new IllegalStateException(message));
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) throw missing(column);
        return value.intValue();
    }

    private static Integer nullableNumber(Row row, String column) {
        Number value = row.get(column, Number.class);
        return value == null ? null : value.intValue();
    }

    private static double decimal(Row row, String column) {
        BigDecimal value = row.get(column, BigDecimal.class);
        if (value == null) throw missing(column);
        return value.doubleValue();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) throw missing(column);
        return value;
    }

    private static IllegalStateException missing(String column) {
        return new IllegalStateException(
            "Missing required Golden readiness column: " + column
        );
    }
}
