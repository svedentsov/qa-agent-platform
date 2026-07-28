package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStageCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStagingStore;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .FencedBatchCommitter;
import com.svedentsov.qa.pushquality.application.PushImprovementPlanAssembler;
import com.svedentsov.qa.pushquality.application.PushDeterministicRuleEngine;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .ImprovementPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.PreparedPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcRowReaders;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushEvaluationContextRowMapper;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushStoredPlanFindingRowMapper;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc
        .PushStoredPlanFindingRowMapper.StoredPlanFinding;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;
import static com.svedentsov.qa.pushquality.infrastructure.PushEvaluationPersistenceStores.CompletionFactWriter;
import static com.svedentsov.qa.pushquality.infrastructure.PushEvaluationPersistenceStores.ContextReadStore;
import static com.svedentsov.qa.pushquality.infrastructure.PushEvaluationPersistenceStores.ProjectionReadStore;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcBinder.timestamp;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc
        .PushQualitySqlPolicy.liveLeaseStatement;

final class PostgresPushEvaluationPersistence implements
        ContextReadStore,
        CompletionFactWriter,
        ProjectionReadStore {

    private static final int MAX_PERSIST_BATCH = 500;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final PushR2dbcJsonCodec jsonCodec;
    private final PushR2dbcRowReaders rowReaders;
    private final PushEvaluationContextRowMapper evaluationContexts;
    private final PushStoredPlanFindingRowMapper storedPlanFindings;
    private final PushImprovementPlanAssembler improvementPlans;
    private final EvaluationBatchStagingStore batchStaging;
    private final FencedBatchCommitter batchCommitter;

    PostgresPushEvaluationPersistence(
            DatabaseClient database,
            ObjectMapper objectMapper,
            PushImprovementPlanAssembler improvementPlans,
            EvaluationBatchStagingStore batchStaging,
            FencedBatchCommitter batchCommitter
    ) {
        this.database = database;
        this.objectMapper = java.util.Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
        this.jsonCodec = new PushR2dbcJsonCodec(this.objectMapper);
        this.rowReaders = new PushR2dbcRowReaders(jsonCodec);
        this.evaluationContexts = new PushEvaluationContextRowMapper(
                this.objectMapper,
                rowReaders
        );
        this.storedPlanFindings = new PushStoredPlanFindingRowMapper(
                rowReaders
        );
        this.improvementPlans = java.util.Objects.requireNonNull(
                improvementPlans,
                "improvementPlans"
        );
        this.batchStaging = java.util.Objects.requireNonNull(
                batchStaging,
                "batchStaging"
        );
        this.batchCommitter = java.util.Objects.requireNonNull(
                batchCommitter,
                "batchCommitter"
        );
    }

    @Override
    public Mono<EvaluationContext> loadEvaluationContext(
            UUID projectId,
            UUID runId
    ) {
        return loadEvaluationContextForStatus(
                projectId,
                runId,
                "EVALUATING",
                false
        );
    }

    @Override
    public Mono<EvaluationContext> loadCompletedEvaluationContext(
            UUID projectId,
            UUID runId
    ) {
        return loadEvaluationContextForStatus(
                projectId,
                runId,
                "COMPLETED",
                true
        );
    }

    @Override
    public Mono<EvaluationContext> loadAggregationContext(
            UUID projectId,
            UUID runId
    ) {
        return loadEvaluationContextForStatus(
                projectId,
                runId,
                "AGGREGATING",
                true
        );
    }

    private Mono<EvaluationContext> loadEvaluationContextForStatus(
            UUID projectId,
            UUID runId,
            String requiredStatus,
            boolean requireAvailableSource
    ) {
        return database.sql("""
                        SELECT r.id, r.project_id,
                               COALESCE(r.root_run_id, r.id) AS root_run_id,
                               r.parent_run_id, r.run_type, r.owner_id,
                               r.column_mapping_json, r.total_rows, r.profile_version,
                               r.config_fingerprint, r.started_at,
                               r.semantic_approval_id,
                               approval.expires_at
                                   AS semantic_retention_deadline,
                               r.input_snapshot_json,
                               p.platform_profile, p.rules_json,
                               p.thresholds_json,
                               correction.parent_run_id
                                   AS correction_parent_run_id,
                               correction.source_row_id
                                   AS correction_source_row_id,
                               correction.origin_row_id
                                   AS correction_origin_row_id,
                               correction.selected_row_evaluation_id,
                               correction.content_revision_id
                                   AS selected_content_revision_id,
                               source_row.row_number
                                   AS correction_row_number,
                               source_row.user_id_hmac
                                   AS correction_user_id_hmac,
                               correction.selected_content_hash
                                   AS correction_content_hash,
                               correction.child_content_artifact_locator
                                   AS correction_artifact_locator
                          FROM push_evaluation_runs r
                          JOIN push_evaluation_profiles p
                            ON p.id = r.profile_id
                           AND p.project_id = r.project_id
                           AND p.version = r.profile_version
                          LEFT JOIN push_semantic_execution_approvals approval
                            ON approval.id = r.semantic_approval_id
                           AND approval.project_id = r.project_id
                           AND approval.run_id = r.id
                          LEFT JOIN push_corrected_run_inputs correction
                            ON correction.child_run_id = r.id
                          LEFT JOIN push_evaluation_rows source_row
                            ON source_row.id = correction.source_row_id
                           AND source_row.project_id = r.project_id
                           AND source_row.run_id =
                               correction.parent_run_id
                          LEFT JOIN push_content_revisions content
                            ON content.id =
                               correction.content_revision_id
                           AND content.project_id = r.project_id
                           AND content.origin_row_id =
                               correction.origin_row_id
                          WHERE r.id = :runId
                            AND r.project_id = :projectId
                            AND r.status = :requiredStatus
                            AND r.started_at IS NOT NULL
                            AND (
                                NOT :requireAvailableSource
                                OR (
                                    r.source_state = 'AVAILABLE'
                                    AND (
                                        (
                                            r.status = 'AGGREGATING'
                                            AND r.source_expires_at IS NULL
                                        )
                                        OR r.source_expires_at
                                            > clock_timestamp()
                                    )
                                )
                            )
                         """)
                .bind("runId", runId)
                .bind("projectId", projectId)
                .bind("requiredStatus", requiredStatus)
                .bind(
                        "requireAvailableSource",
                        requireAvailableSource
                )
                .map((row, metadata) -> evaluationContexts.map(row))
                .one();
    }

    @Override
    public Mono<Boolean> verifyPersistedCorrection(
            EvaluationContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        if (correction == null) {
            return Mono.just(false);
        }
        UUID expectedRowId = PushStableIds.forRunRow(
                context.runId(),
                correction.rowNumber(),
                "row"
        );
        UUID expectedEvaluationId = PushStableIds.forRunRow(
                context.runId(),
                correction.rowNumber(),
                "row-evaluation"
        );
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_corrected_run_inputs input
                              JOIN push_evaluation_rows child_row
                                ON child_row.id = :expectedRowId
                               AND child_row.project_id = input.project_id
                               AND child_row.run_id = input.child_run_id
                               AND child_row.row_number = :rowNumber
                               AND child_row.origin_row_id =
                                   input.origin_row_id
                               AND child_row.user_id_hmac = :userIdHmac
                               AND child_row.content_hash =
                                   input.selected_content_hash
                               AND child_row.initial_row_evaluation_id =
                                   :expectedEvaluationId
                               AND child_row.latest_row_evaluation_id =
                                   :expectedEvaluationId
                               AND child_row.source_state = 'AVAILABLE'
                               AND child_row.content_visibility =
                                   'AVAILABLE'
                              JOIN push_row_evaluations evaluation
                                ON evaluation.id = :expectedEvaluationId
                               AND evaluation.project_id =
                                   input.project_id
                               AND evaluation.source_run_id =
                                   input.child_run_id
                               AND evaluation.root_run_id = :rootRunId
                               AND evaluation.source_row_id = child_row.id
                               AND evaluation.origin_row_id =
                                   input.origin_row_id
                               AND evaluation.parent_row_evaluation_id =
                                   input.selected_row_evaluation_id
                               AND evaluation.content_revision_id =
                                   input.content_revision_id
                               AND evaluation.trigger = 'BATCH_CHILD'
                               AND evaluation.status = 'COMPLETED'
                               AND evaluation.contributes_to_batch_verdict
                             WHERE input.child_run_id = :runId
                               AND input.project_id = :projectId
                               AND input.source_row_id = :sourceRowId
                               AND input.selected_row_evaluation_id =
                                   :rowEvaluationId
                               AND input.content_revision_id =
                                   :contentRevisionId
                               AND input.selected_content_hash =
                                   :contentHash
                               AND input.child_content_artifact_locator =
                                   :artifactLocator
                        ) AS matches
                        """)
                .bind("expectedRowId", expectedRowId)
                .bind("expectedEvaluationId", expectedEvaluationId)
                .bind("rowNumber", correction.rowNumber())
                .bind("userIdHmac", correction.userIdHmac())
                .bind("rootRunId", context.rootRunId())
                .bind("runId", context.runId())
                .bind("projectId", context.projectId())
                .bind("sourceRowId", correction.sourceRowId())
                .bind(
                        "rowEvaluationId",
                        correction.rowEvaluationId()
                )
                .bind(
                        "contentRevisionId",
                        correction.contentRevisionId()
                )
                .bind("contentHash", correction.contentHash())
                .bind(
                        "artifactLocator",
                        correction.encryptedArtifactLocator()
                )
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("matches", Boolean.class)
                ))
                .one()
                .defaultIfEmpty(false);
    }

    @Override
    public Mono<List<CorpusRow>> loadCorpusRows(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT id, row_number, user_id_hmac, content_hash
                          FROM push_evaluation_rows
                         WHERE project_id = :projectId
                           AND run_id = :runId
                         ORDER BY row_number
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new CorpusRow(
                        row.get("id", UUID.class),
                        rowReaders.read(row).requiredInt("row_number"),
                        row.get("user_id_hmac", String.class),
                        row.get("content_hash", String.class)
                ))
                .all()
                .collectList();
    }

    @Override
    public Mono<Void> persistEvaluations(
            ClaimedJob job,
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations
    ) {
        if (evaluations == null || evaluations.isEmpty()) {
            return Mono.empty();
        }
        if (evaluations.size() > MAX_PERSIST_BATCH) {
            return Mono.error(new IllegalArgumentException(
                    "Push Quality evaluation batch exceeds " + MAX_PERSIST_BATCH + " rows"
            ));
        }
        CheckpointRange checkpoint = checkpointRange(job, context, evaluations);
        EvaluationBatchStageCommand command = prepareBatch(
                job,
                context,
                evaluations,
                checkpoint
        );
        return batchStaging.stage(command)
                .flatMap(batchCommitter::promote)
                .flatMap(receipt -> receipt.replay()
                        ? verifyPromotedBatch(context, evaluations)
                                .thenReturn(receipt)
                        : Mono.just(receipt))
                .onErrorMap(
                        PostgresPushEvaluationPersistence
                                ::isBatchRunNotWritable,
                        error -> new IllegalStateException(
                                "Push Quality evaluation stage is no longer writable",
                                error
                        )
                )
                .onErrorMap(
                        PostgresPushEvaluationPersistence::isBatchFenceLost,
                        error -> new IllegalStateException(
                                "Push Quality evaluation worker lease or checkpoint was lost",
                                error
                        )
                )
                .onErrorMap(
                        PostgresPushEvaluationPersistence
                                ::isBatchReplayMismatch,
                        error -> new IllegalStateException(
                                "Row evaluation idempotency mismatch",
                                error
                        )
                )
                .then();
    }

    private static boolean isBatchRunNotWritable(Throwable error) {
        return messageContains(error, "evaluation batch run is no longer writable");
    }

    private static boolean isBatchFenceLost(Throwable error) {
        return messageContains(error, "evaluation batch staging claim is not live")
                || messageContains(error, "evaluation batch worker lease was lost")
                || messageContains(error, "evaluation batch checkpoint fence was lost")
                || messageContains(
                        error,
                        "evaluation batch final checkpoint fence was lost"
                );
    }

    private static boolean isBatchReplayMismatch(Throwable error) {
        return messageContains(
                error,
                "evaluation batch promotion replay mismatch"
        ) || messageContains(
                error,
                "evaluation batch staging idempotency mismatch"
        );
    }

    private static boolean messageContains(Throwable error, String expected) {
        for (Throwable current = error;
             current != null;
             current = current.getCause()) {
            if (current.getMessage() != null
                    && current.getMessage().contains(expected)) {
                return true;
            }
        }
        return false;
    }

    private EvaluationBatchStageCommand prepareBatch(
            ClaimedJob job,
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations,
            CheckpointRange checkpoint
    ) {
        if (context.batchSemantic() != null
                && context.batchSemantic().versions().available()) {
            throw new IllegalArgumentException(
                    "Semantic rows must use the per-row completion protocol"
            );
        }
        List<Map<String, Object>> rows = new ArrayList<>(evaluations.size());
        for (PersistedRowEvaluation evaluation : evaluations) {
            PreparedPlan remediation = improvementPlans.assemble(
                    evaluation.rowEvaluationId(),
                    evaluation.findings(),
                    Locale.forLanguageTag("ru")
            );
            rows.add(stagedRow(context, evaluation, remediation));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", "push-evaluation-batch-v1");
        payload.put(
                "context",
                stagedContext(job, context, checkpoint)
        );
        payload.put("rows", List.copyOf(rows));

        String canonicalPayload = canonicalPayload(payload);
        String payloadHash = PushMetricContracts.sha256(canonicalPayload);
        UUID batchId = PushStableIds.forFact(
                job.leaseToken(),
                "evaluation-batch",
                context.runId() + ":"
                        + checkpoint.previous() + ":"
                        + checkpoint.next()
        );
        return new EvaluationBatchStageCommand(
                batchId,
                context.projectId(),
                context.runId(),
                job.leaseOwner(),
                job.leaseToken(),
                checkpoint.previous(),
                checkpoint.next(),
                evaluations.size(),
                payloadHash,
                canonicalPayload
        );
    }

    private static Map<String, Object> stagedContext(
            ClaimedJob job,
            EvaluationContext context,
            CheckpointRange checkpoint
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("projectId", context.projectId().toString());
        result.put("runId", context.runId().toString());
        result.put("rootRunId", context.rootRunId().toString());
        result.put(
                "parentRunId",
                context.parentRunId() == null
                        ? null
                        : context.parentRunId().toString()
        );
        result.put("runType", context.runType().name());
        result.put("ownerId", context.ownerId());
        result.put("leaseOwner", job.leaseOwner());
        result.put("leaseToken", job.leaseToken().toString());
        result.put("previousCheckpoint", checkpoint.previous());
        result.put("nextCheckpoint", checkpoint.next());
        result.put("expectedRows", context.expectedRows());
        result.put("profileVersion", context.profileVersion());
        result.put("configFingerprint", context.configFingerprint());
        result.put("startedAt", context.startedAt().toString());
        result.put(
                "evaluationTrigger",
                evaluationTrigger(context.runType())
        );
        result.put(
                "ruleVersion",
                PushDeterministicRuleEngine.RULE_SET_VERSION
        );
        result.put("recommendationPolicyVersion", REMEDIATION_VERSION);
        result.put("metricCatalogVersion", METRIC_CATALOG_VERSION);
        result.put("metricDefinitionVersion", METRIC_DEFINITION_VERSION);
        return Collections.unmodifiableMap(result);
    }

    private Map<String, Object> stagedRow(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            PreparedPlan remediation
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rowId", evaluation.rowId().toString());
        result.put("originRowId", evaluation.originRowId().toString());
        result.put(
                "contentRevisionId",
                evaluation.contentRevisionId().toString()
        );
        result.put(
                "rowEvaluationId",
                evaluation.rowEvaluationId().toString()
        );
        UUID selectedParent = selectedParentEvaluationId(
                context,
                evaluation.originRowId()
        );
        result.put(
                "selectedParentEvaluationId",
                selectedParent == null ? null : selectedParent.toString()
        );
        result.put("rowNumber", evaluation.rowNumber());
        result.put("userIdHmac", evaluation.userIdHmac());
        result.put("contentHash", evaluation.contentHash());
        result.put(
                "evaluationFingerprint",
                evaluation.evaluationFingerprint()
        );
        result.put(
                "attemptId",
                PushStableIds.forFact(
                        evaluation.rowEvaluationId(),
                        "attempt",
                        "1"
                ).toString()
        );
        result.put("systemVerdict", evaluation.decision().verdict().name());
        result.put(
                "systemReviewState",
                evaluation.decision().requiresHumanReview()
                        ? "PENDING"
                        : "UNREVIEWED"
        );
        result.put(
                "qualityScore",
                evaluation.decision().softScore().total()
        );
        result.put(
                "maxSeverity",
                evaluation.decision().maximumSeverity() == null
                        ? null
                        : evaluation.decision().maximumSeverity().name()
        );
        result.put(
                "requiresHumanReview",
                evaluation.decision().requiresHumanReview()
        );
        result.put("displayMetrics", displayMetrics(evaluation));
        result.put("improvementPlan", remediation.improvementPlan());
        result.put(
                "populationFingerprint",
                rowPopulationFingerprint(context, evaluation)
        );
        result.put("evaluatedAt", evaluation.evaluatedAt().toString());
        result.put(
                "findings",
                stagedFindings(evaluation, remediation)
        );
        result.put("metrics", rowMetrics(context, evaluation));
        return Collections.unmodifiableMap(result);
    }

    private List<Map<String, Object>> stagedFindings(
            PersistedRowEvaluation evaluation,
            PreparedPlan prepared
    ) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (IndexedFinding indexed : indexedFindings(evaluation)) {
            RuleFinding finding = indexed.finding();
            UUID id = findingId(evaluation, indexed);
            Remediation remediation = prepared.remediation(id);
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", id.toString());
            value.put("ruleCode", finding.ruleCode());
            value.put("ruleVersion", finding.ruleVersion());
            value.put("severity", finding.severity().name());
            value.put(
                    "verificationStatus",
                    finding.requiresHumanReview()
                            ? "MANUAL_REQUIRED"
                            : "NOT_REQUIRED"
            );
            value.put("evidence", finding.evidence());
            value.put("details", finding.details());
            value.put("remediationStatus", remediation.status().name());
            value.put(
                    "remediationReasonCode",
                    remediation.reasonCode() == null
                            ? null
                            : remediation.reasonCode().name()
            );
            value.put(
                    "remediationActionCode",
                    remediation.actionCode() == null
                            ? null
                            : remediation.actionCode().name()
            );
            value.put(
                    "remediationTargetFields",
                    remediation.targetFields()
            );
            value.put("remediationGuidance", remediation.guidance());
            value.put(
                    "remediationConstraints",
                    remediation.constraints()
            );
            value.put(
                    "requiresExternalFact",
                    remediation.requiresExternalFact()
            );
            value.put("remediationSource", remediation.source().name());
            value.put(
                    "remediationValidationStatus",
                    remediation.validationStatus().name()
            );
            value.put(
                    "remediationDefinitionVersion",
                    remediation.definitionVersion()
            );
            result.add(Collections.unmodifiableMap(value));
        }
        return List.copyOf(result);
    }

    private String canonicalPayload(Map<String, Object> payload) {
        try {
            JsonNode source = objectMapper.valueToTree(payload);
            return canonicalize(source).toString();
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                    "Could not serialize evaluation batch staging payload",
                    exception
            );
        }
    }

    private static JsonNode canonicalize(JsonNode source) {
        if (source.isObject()) {
            ObjectNode target = JsonNodeFactory.instance.objectNode();
            List<String> fields = new ArrayList<>();
            source.fieldNames().forEachRemaining(fields::add);
            Collections.sort(fields);
            for (String field : fields) {
                target.set(field, canonicalize(source.get(field)));
            }
            return target;
        }
        if (source.isArray()) {
            ArrayNode target = JsonNodeFactory.instance.arrayNode();
            source.forEach(value -> target.add(canonicalize(value)));
            return target;
        }
        return source.deepCopy();
    }

    private Mono<Void> verifyPromotedBatch(
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations
    ) {
        return Flux.fromIterable(evaluations)
                .concatMap(evaluation -> {
                    PreparedPlan remediation = improvementPlans.assemble(
                            evaluation.rowEvaluationId(),
                            evaluation.findings(),
                            Locale.forLanguageTag("ru")
                    );
                    return verifyRowEvaluation(
                            context,
                            evaluation,
                            remediation
                    )
                            .then(verifyReviewProjection(context, evaluation))
                            .then(verifyAttempt(evaluation))
                            .thenMany(Flux.fromIterable(
                                    indexedFindings(evaluation)
                            ).concatMap(indexed -> verifyFinding(
                                    context,
                                    evaluation,
                                    indexed,
                                    remediation
                            ), 1))
                            .then(verifyFindingCount(evaluation))
                            .then(verifyRowMetrics(context, evaluation))
                            .then(verifyProjection(context, evaluation));
                }, 1)
                .then();
    }

    @Override
    public Mono<Void> persistEvaluationDraft(
            ClaimedJob job,
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        CheckpointRange checkpoint = checkpointRange(
                job,
                context,
                List.of(evaluation)
        );
        Mono<Void> work = lockWritableRun(context)
                .then(lockWritableClaim(job, checkpoint))
                .then(persistEvaluation(context, evaluation, false));
        return work;
    }

    @Override
    public Mono<Void> completeSemanticEvaluation(
            ClaimedJob job,
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        CheckpointRange checkpoint = checkpointRange(
                job,
                context,
                List.of(evaluation)
        );
        Mono<Void> work = lockWritableRun(context)
                .then(lockWritableClaim(job, checkpoint))
                .then(loadSemanticImprovementPlan(
                        context,
                        evaluation,
                        semantic
                ).flatMap(improvementPlan ->
                        completeSemanticRowEvaluation(
                                context,
                                evaluation,
                                semantic,
                                improvementPlan
                        )
                                .then(projectRow(
                                        context,
                                        evaluation,
                                        semantic
                                ))
                                .then(projectSemanticRow(
                                        context,
                                        evaluation,
                                        semantic
                                ))
                                .then(projectSemanticReview(
                                        context,
                                        evaluation,
                                        semantic
                                ))
                ))
                .then(fenceCheckpoint(job, checkpoint));
        return work;
    }

    @Override
    public Mono<Long> countCompletedEvaluations(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT count(*) AS evaluation_count
                          FROM push_row_evaluations
                         WHERE project_id = :projectId
                           AND source_run_id = :runId
                           AND contributes_to_batch_verdict
                           AND status = 'COMPLETED'
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("evaluation_count"))
                .one()
                .defaultIfEmpty(0L);
    }

    @Override
    public Mono<Map<String, Long>> loadFindingCounts(
            UUID projectId,
            UUID runId
    ) {
        return database.sql("""
                        SELECT severity, rule_code,
                               COUNT(*) AS finding_count
                          FROM push_evaluation_findings
                         WHERE project_id = :projectId
                           AND run_id = :runId
                         GROUP BY severity, rule_code
                         ORDER BY severity, rule_code
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> Map.entry(
                        row.get("severity", String.class)
                                + "|"
                                + row.get("rule_code", String.class),
                        rowReaders.read(row).requiredLong("finding_count")
                ))
                .all()
                .collect(
                        () -> new LinkedHashMap<String, Long>(),
                        (counts, entry) ->
                                counts.put(
                                        entry.getKey(),
                                        entry.getValue()
                                )
                )
                .map(Map::copyOf);
    }

    @Override
    public Mono<BatchFacts> loadBatchFacts(UUID projectId, UUID runId) {
        Mono<Integer> partialFailures = database.sql("""
                        SELECT partial_failure_count
                          FROM push_evaluation_runs
                         WHERE id = :runId
                           AND project_id = :projectId
                           AND status = 'AGGREGATING'
                        """)
                .bind("runId", runId)
                .bind("projectId", projectId)
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredInt("partial_failure_count"))
                .one();
        Mono<Integer> batchThreshold = database.sql("""
                        SELECT COALESCE(
                                   (profile.thresholds_json
                                       ->> 'batchThreshold')::integer,
                                   0
                               ) AS batch_threshold
                          FROM push_evaluation_runs run
                          JOIN push_evaluation_profiles profile
                            ON profile.id = run.profile_id
                           AND profile.project_id = run.project_id
                           AND profile.version = run.profile_version
                         WHERE run.id = :runId
                           AND run.project_id = :projectId
                           AND run.status = 'AGGREGATING'
                        """)
                .bind("runId", runId)
                .bind("projectId", projectId)
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredInt("batch_threshold"))
                .one();
        Mono<List<BatchRow>> rows = database.sql("""
                        SELECT id, quality_score, effective_verdict
                          FROM push_evaluation_rows
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND initial_row_evaluation_id IS NOT NULL
                         ORDER BY row_number
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new BatchRow(
                        row.get("id", UUID.class),
                        rowReaders.read(row).requiredDecimal("quality_score"),
                        Verdict.valueOf(row.get("effective_verdict", String.class))
                ))
                .all()
                .collectList();
        return Mono.zip(rows, partialFailures, batchThreshold)
                .map(tuple -> new BatchFacts(
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3()
                ));
    }

    private Mono<Void> lockWritableRun(EvaluationContext context) {
        return database.sql("""
                        SELECT 1 AS writable
                          FROM push_evaluation_runs
                         WHERE id = :runId
                           AND project_id = :projectId
                           AND owner_id = :ownerId
                           AND status = 'EVALUATING'
                           AND started_at = :startedAt
                           AND total_rows = :expectedRows
                           AND profile_version = :profileVersion
                           AND config_fingerprint = :configFingerprint
                         FOR UPDATE
                        """)
                .bind("runId", context.runId())
                .bind("projectId", context.projectId())
                .bind("ownerId", context.ownerId())
                .bind("startedAt", timestamp(context.startedAt()))
                .bind("expectedRows", context.expectedRows())
                .bind("profileVersion", context.profileVersion())
                .bind("configFingerprint", context.configFingerprint())
                .map((row, metadata) -> true)
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality evaluation stage is no longer writable"
                )))
                .then();
    }

    private Mono<Void> lockWritableClaim(
            ClaimedJob job,
            CheckpointRange checkpoint
    ) {
        return database.sql(liveLeaseStatement("""
                        SELECT checkpoint_row_number
                          FROM push_evaluation_jobs
                         WHERE run_id = :runId
                           AND project_id = :projectId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND checkpoint_row_number IN (
                               :previousCheckpoint,
                               :nextCheckpoint
                           )
                         FOR UPDATE
                        """))
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("previousCheckpoint", checkpoint.previous())
                .bind("nextCheckpoint", checkpoint.next())
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredInt("checkpoint_row_number"))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality evaluation worker lease or checkpoint was lost"
                )))
                .then();
    }

    private Mono<Void> fenceCheckpoint(
            ClaimedJob job,
            CheckpointRange checkpoint
    ) {
        return database.sql(liveLeaseStatement("""
                        UPDATE push_evaluation_jobs
                           SET checkpoint_row_number = :nextCheckpoint,
                               updated_at = GREATEST(updated_at, clock_timestamp())
                         WHERE run_id = :runId
                           AND project_id = :projectId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND checkpoint_row_number IN (
                               :previousCheckpoint,
                               :nextCheckpoint
                           )
                        """))
                .bind("nextCheckpoint", checkpoint.next())
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("previousCheckpoint", checkpoint.previous())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality evaluation final batch fence was lost"
                        )));
    }

    private static CheckpointRange checkpointRange(
            ClaimedJob job,
            EvaluationContext context,
            List<PersistedRowEvaluation> evaluations
    ) {
        if (job == null
                || job.runStatus() != RunStatus.EVALUATING
                || !job.runId().equals(context.runId())
                || !job.projectId().equals(context.projectId())) {
            throw new IllegalArgumentException(
                    "Push Quality evaluation claim does not match its context"
            );
        }
        int first = evaluations.getFirst().rowNumber();
        int expected = first;
        for (PersistedRowEvaluation evaluation : evaluations) {
            if (evaluation == null || evaluation.rowNumber() != expected) {
                throw new IllegalArgumentException(
                        "Push Quality evaluation batch must be contiguous and ordered"
                );
            }
            expected++;
        }
        int last = expected - 1;
        if (first < 1 || last > context.expectedRows()) {
            throw new IllegalArgumentException(
                    "Push Quality evaluation checkpoint is outside the run"
            );
        }
        return new CheckpointRange(first - 1, last);
    }

    private Mono<Void> persistEvaluation(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return persistEvaluation(context, evaluation, true);
    }

    private Mono<Void> persistEvaluation(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            boolean project
    ) {
        PreparedPlan remediation = improvementPlans.assemble(
                evaluation.rowEvaluationId(),
                evaluation.findings(),
                Locale.forLanguageTag("ru")
        );
        return insertRowEvaluation(context, evaluation, remediation)
                .then(verifyRowEvaluation(
                        context,
                        evaluation,
                        remediation
                ))
                .then(insertReviewProjection(context, evaluation))
                .then(verifyReviewProjection(context, evaluation))
                .then(insertAttempt(evaluation))
                .then(verifyAttempt(evaluation))
                .thenMany(Flux.fromIterable(indexedFindings(evaluation))
                        .concatMap(indexed -> insertFinding(
                                        context,
                                        evaluation,
                                        indexed,
                                        remediation
                                )
                                .then(verifyFinding(
                                        context,
                                        evaluation,
                                        indexed,
                                        remediation
                                )), 1))
                .then(verifyFindingCount(evaluation))
                .then(insertRowMetrics(context, evaluation))
                .then(verifyRowMetrics(context, evaluation))
                .then(project
                        ? projectRow(context, evaluation)
                        : Mono.empty());
    }

    private Mono<Void> completeSemanticRowEvaluation(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic,
            ImprovementPlan improvementPlan
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'COMPLETED',
                               system_verdict = :systemVerdict,
                               quality_score = :qualityScore,
                               max_severity = :maxSeverity,
                               display_metrics_json =
                                   CAST(:displayMetrics AS jsonb),
                               semantic_state = :semanticState,
                               calibration_status = :calibrationStatus,
                               latest_semantic_execution_id =
                                   :latestSemanticExecutionId,
                               cache_status = :cacheStatus,
                               failure_code = :failureCode,
                               improvement_plan_json =
                                   CAST(:improvementPlan AS jsonb),
                               requires_human_review =
                                   requires_human_review
                                   OR :semanticReviewRequired,
                               completed_at = clock_timestamp(),
                               version = version + 1
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :runId
                           AND source_row_id = :rowId
                           AND status = 'EVALUATING'
                           AND semantic_state = 'RUNNING'
                           AND version = 0
                        """)
                .bind("semanticState", semantic.state().name())
                .bind(
                        "systemVerdict",
                        effectiveSemanticVerdict(evaluation, semantic)
                )
                .bind(
                        "qualityScore",
                        evaluation.decision().softScore().total()
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics(evaluation, semantic),
                                "semantic profile display metrics"
                        )
                )
                .bind(
                        "calibrationStatus",
                        semantic.calibrationStatus().name()
                )
                .bind("cacheStatus", semantic.cacheStatus().name())
                .bind(
                        "improvementPlan",
                        jsonCodec.write(
                                improvementPlan,
                                "semantic improvement plan"
                        )
                )
                .bind(
                        "semanticReviewRequired",
                        semantic.reviewRequired()
                )
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId());
        spec = evaluation.decision().maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind(
                        "maxSeverity",
                        evaluation.decision().maximumSeverity().name()
                );
        spec = semantic.latestSemanticExecutionId() == null
                ? spec.bindNull(
                        "latestSemanticExecutionId",
                        UUID.class
                )
                : spec.bind(
                        "latestSemanticExecutionId",
                        semantic.latestSemanticExecutionId()
                );
        spec = semantic.failureCode() == null
                ? spec.bindNull("failureCode", String.class)
                : spec.bind("failureCode", semantic.failureCode());
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Batch semantic row completion fence was lost"
                        )));
    }

    private Mono<ImprovementPlan> loadSemanticImprovementPlan(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        return database.sql("""
                        SELECT id, rule_code, severity, source,
                               remediation_status,
                               remediation_reason_code,
                               remediation_action_code,
                               remediation_target_fields,
                               remediation_guidance,
                               remediation_constraints_json,
                               requires_external_fact,
                               remediation_source,
                               remediation_validation_status,
                               remediation_definition_version
                          FROM push_evaluation_findings
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND row_id = :rowId
                           AND row_evaluation_id = :rowEvaluationId
                         ORDER BY id
                        """)
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .map((row, metadata) -> storedPlanFindings.map(row))
                .all()
                .collectList()
                .map(findings -> {
                    long deterministicCount = findings.stream()
                            .filter(item -> "DETERMINISTIC".equals(
                                    item.source()
                            ))
                            .count();
                    long semanticCount = findings.stream()
                            .filter(item -> "SEMANTIC".equals(
                                    item.source()
                            ))
                            .count();
                    boolean unsupportedSource = findings.stream()
                            .anyMatch(item ->
                                    !"DETERMINISTIC".equals(item.source())
                                            && !"SEMANTIC".equals(
                                            item.source()
                                    ));
                    if (unsupportedSource
                            || deterministicCount
                            != evaluation.findings().size()
                            || semanticCount
                            != semantic.acceptedFindingCount()) {
                        throw new IllegalStateException(
                                "Batch semantic finding projection fence "
                                        + "was lost"
                        );
                    }
                    return improvementPlans.assembleStored(
                            findings.stream()
                                    .map(StoredPlanFinding::finding)
                                    .toList(),
                            Locale.forLanguageTag("ru")
                    );
                });
    }

    private Mono<Void> projectSemanticRow(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        boolean requiresReview = evaluation.decision()
                .requiresHumanReview() || semantic.reviewRequired();
        return database.sql("""
                        UPDATE push_evaluation_rows
                           SET system_verdict = CASE
                                   WHEN :requiresReview
                                       AND system_verdict = 'PASS'
                                   THEN 'REVIEW'
                                   ELSE system_verdict
                               END,
                               effective_verdict = CASE
                                   WHEN :requiresReview
                                       AND effective_verdict = 'PASS'
                                   THEN 'REVIEW'
                                   ELSE effective_verdict
                               END,
                               semantic_state = :semanticState,
                               requires_human_review = :requiresReview,
                               review_state = CASE
                                   WHEN :requiresReview
                                       AND review_state = 'UNREVIEWED'
                                   THEN 'PENDING'
                                   ELSE review_state
                               END,
                               row_version = row_version + 1,
                               updated_at = clock_timestamp()
                         WHERE id = :rowId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND initial_row_evaluation_id =
                               :rowEvaluationId
                           AND latest_row_evaluation_id =
                               :rowEvaluationId
                           AND semantic_state = 'NOT_REQUESTED'
                        """)
                .bind("semanticState", semantic.state().name())
                .bind("requiresReview", requiresReview)
                .bind("rowId", evaluation.rowId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Batch semantic row projection fence was lost"
                        )));
    }

    private Mono<Void> projectSemanticReview(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        boolean requiresReview = evaluation.decision()
                .requiresHumanReview() || semantic.reviewRequired();
        String effectiveVerdict = requiresReview
                && evaluation.decision().verdict() == Verdict.PASS
                ? Verdict.REVIEW.name()
                : evaluation.decision().verdict().name();
        String reviewState = requiresReview
                ? "PENDING"
                : "UNREVIEWED";
        return database.sql("""
                        UPDATE push_row_review_projections
                           SET effective_verdict = :effectiveVerdict,
                               review_state = :reviewState,
                               updated_at = clock_timestamp()
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND review_version = 0
                        """)
                .bind("effectiveVerdict", effectiveVerdict)
                .bind("reviewState", reviewState)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated <= 1
                        ? verifySemanticReviewProjection(
                                context,
                                evaluation,
                                effectiveVerdict,
                                reviewState
                        )
                        : Mono.error(new IllegalStateException(
                                "Batch semantic review projection fence "
                                        + "was lost"
                        )));
    }

    private Mono<Void> verifySemanticReviewProjection(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            String effectiveVerdict,
            String reviewState
    ) {
        return database.sql("""
                        SELECT count(*) AS matching
                          FROM push_row_review_projections
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND (
                               review_version > 0
                               OR (
                                   review_version = 0
                                   AND effective_verdict =
                                       :effectiveVerdict
                                   AND review_state = :reviewState
                               )
                           )
                        """)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("effectiveVerdict", effectiveVerdict)
                .bind("reviewState", reviewState)
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Batch semantic review projection "
                                        + "idempotency mismatch"
                        )));
    }

    private Mono<Long> insertRowMetrics(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return database.sql("""
                        INSERT INTO push_row_metric_results (
                            id, project_id, run_id, row_id,
                            row_evaluation_id, metric_key,
                            metric_definition_version,
                            metric_catalog_version, status, value_type,
                            numeric_value, boolean_value, text_value,
                            reason_code, config_fingerprint,
                            population_fingerprint, created_at
                        )
                        SELECT (item ->> 'id')::uuid,
                               :projectId,
                               :runId,
                               :rowId,
                               :rowEvaluationId,
                               item ->> 'metricKey',
                               :definitionVersion,
                               :catalogVersion,
                               item ->> 'status',
                               item ->> 'valueType',
                               CASE
                                   WHEN item ->> 'valueType' = 'NUMBER'
                                    AND item ->> 'status' = 'AVAILABLE'
                                   THEN (item ->> 'numericValue')::numeric
                                   ELSE NULL
                               END,
                               CASE
                                   WHEN item ->> 'valueType' = 'BOOLEAN'
                                    AND item ->> 'status' = 'AVAILABLE'
                                   THEN (item ->> 'booleanValue')::boolean
                                   ELSE NULL
                               END,
                               CASE
                                   WHEN item ->> 'valueType' = 'TEXT'
                                    AND item ->> 'status' = 'AVAILABLE'
                                   THEN item ->> 'textValue'
                                   ELSE NULL
                               END,
                               item ->> 'reasonCode',
                               :configFingerprint,
                               :populationFingerprint,
                               :createdAt
                          FROM jsonb_array_elements(
                              CAST(:metrics AS jsonb)
                          ) item
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("definitionVersion", METRIC_DEFINITION_VERSION)
                .bind("catalogVersion", METRIC_CATALOG_VERSION)
                .bind("configFingerprint", context.configFingerprint())
                .bind(
                        "populationFingerprint",
                        rowPopulationFingerprint(context, evaluation)
                )
                .bind("createdAt", timestamp(evaluation.evaluatedAt()))
                .bind(
                        "metrics",
                        jsonCodec.write(
                                rowMetrics(context, evaluation),
                                "row evaluation metrics"
                        )
                )
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> verifyRowMetrics(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        List<Map<String, Object>> metrics = rowMetrics(
                context,
                evaluation
        );
        return database.sql("""
                        SELECT count(*) AS matching
                          FROM push_row_metric_results metric
                         WHERE metric.project_id = :projectId
                           AND metric.run_id = :runId
                           AND metric.row_id = :rowId
                           AND metric.row_evaluation_id = :rowEvaluationId
                           AND metric.metric_definition_version =
                               :definitionVersion
                           AND metric.metric_catalog_version =
                               :catalogVersion
                           AND metric.config_fingerprint =
                               :configFingerprint
                           AND metric.population_fingerprint =
                               :populationFingerprint
                           AND metric.created_at = :createdAt
                           AND EXISTS (
                               SELECT 1
                                 FROM jsonb_array_elements(
                                     CAST(:metrics AS jsonb)
                                 ) item
                                WHERE (item ->> 'id')::uuid = metric.id
                                  AND item ->> 'metricKey' =
                                      metric.metric_key
                                  AND item ->> 'status' = metric.status
                                  AND item ->> 'valueType' =
                                      metric.value_type
                                  AND CASE
                                      WHEN metric.value_type = 'NUMBER'
                                       AND metric.status = 'AVAILABLE'
                                      THEN metric.numeric_value =
                                          (item ->> 'numericValue')::numeric
                                      WHEN metric.value_type = 'BOOLEAN'
                                       AND metric.status = 'AVAILABLE'
                                      THEN metric.boolean_value =
                                          (item ->> 'booleanValue')::boolean
                                      WHEN metric.value_type = 'TEXT'
                                       AND metric.status = 'AVAILABLE'
                                      THEN metric.text_value =
                                          item ->> 'textValue'
                                      ELSE metric.reason_code =
                                          item ->> 'reasonCode'
                                  END
                           )
                        """)
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("definitionVersion", METRIC_DEFINITION_VERSION)
                .bind("catalogVersion", METRIC_CATALOG_VERSION)
                .bind("configFingerprint", context.configFingerprint())
                .bind(
                        "populationFingerprint",
                        rowPopulationFingerprint(context, evaluation)
                )
                .bind("createdAt", timestamp(evaluation.evaluatedAt()))
                .bind(
                        "metrics",
                        jsonCodec.write(metrics, "row semantic metrics")
                )
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == metrics.size()
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row metric idempotency mismatch"
                        )));
    }

    private List<Map<String, Object>> rowMetrics(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        List<Map<String, Object>> values = new java.util.ArrayList<>();
        values.add(numberMetric(
                evaluation,
                "batch_quality_score",
                evaluation.decision().softScore().total()
        ));
        values.add(textMetric(
                evaluation,
                "row_verdict_distribution",
                evaluation.decision().verdict().name()
        ));
        values.add(booleanMetric(
                evaluation,
                "exact_duplicate_rate",
                evaluation.duplicateSignal().exactContentGroupSize() > 1
        ));
        values.add(booleanMetric(
                evaluation,
                "outlier_rows",
                evaluation.decision().softScore().total()
                        .compareTo(BigDecimal.valueOf(65)) < 0
                        || evaluation.decision().verdict() == Verdict.BLOCK
        ));
        var measurements = evaluation.contentMeasurements();
        values.add(measurements.available()
                ? numberMetric(
                        evaluation,
                        "title_grapheme_histogram",
                        measurements.titleGraphemes()
                )
                : missingMetric(
                        evaluation,
                        "title_grapheme_histogram",
                        "NUMBER",
                        "CONTENT_MEASUREMENTS_NOT_AVAILABLE"
                ));
        values.add(measurements.available()
                ? numberMetric(
                        evaluation,
                        "description_grapheme_histogram",
                        measurements.descriptionGraphemes()
                )
                : missingMetric(
                        evaluation,
                        "description_grapheme_histogram",
                        "NUMBER",
                        "CONTENT_MEASUREMENTS_NOT_AVAILABLE"
                ));
        Integer margin = providerMargin(
                context.providerLimits(),
                evaluation
        );
        values.add(margin == null
                ? missingMetric(
                        evaluation,
                        "provider_limit_margin_histogram",
                        "NUMBER",
                        "PROVIDER_HARD_LIMIT_NOT_CONFIGURED"
                )
                : numberMetric(
                        evaluation,
                        "provider_limit_margin_histogram",
                        margin
                ));
        evaluation.decision().softScore().dimensions()
                .entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> values.add(numberMetric(
                        evaluation,
                        "quality_dimension_summary." + entry.getKey(),
                        entry.getValue()
                )));
        return List.copyOf(values);
    }

    private Map<String, Object> numberMetric(
            PersistedRowEvaluation evaluation,
            String key,
            Object value
    ) {
        return metric(
                evaluation,
                key,
                "AVAILABLE",
                "NUMBER",
                value,
                null,
                null,
                null
        );
    }

    private Map<String, Object> booleanMetric(
            PersistedRowEvaluation evaluation,
            String key,
            boolean value
    ) {
        return metric(
                evaluation,
                key,
                "AVAILABLE",
                "BOOLEAN",
                null,
                value,
                null,
                null
        );
    }

    private Map<String, Object> textMetric(
            PersistedRowEvaluation evaluation,
            String key,
            String value
    ) {
        return metric(
                evaluation,
                key,
                "AVAILABLE",
                "TEXT",
                null,
                null,
                value,
                null
        );
    }

    private Map<String, Object> missingMetric(
            PersistedRowEvaluation evaluation,
            String key,
            String type,
            String reason
    ) {
        return metric(
                evaluation,
                key,
                "MISSING",
                type,
                null,
                null,
                null,
                reason
        );
    }

    private Map<String, Object> metric(
            PersistedRowEvaluation evaluation,
            String key,
            String status,
            String type,
            Object numeric,
            Boolean bool,
            String text,
            String reason
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(
                "id",
                PushStableIds.forFact(
                        evaluation.rowEvaluationId(),
                        "row-metric",
                        key + ":" + METRIC_DEFINITION_VERSION
                ).toString()
        );
        value.put("metricKey", key);
        value.put("status", status);
        value.put("valueType", type);
        value.put("numericValue", numeric);
        value.put("booleanValue", bool);
        value.put("textValue", text);
        value.put("reasonCode", reason);
        return java.util.Collections.unmodifiableMap(value);
    }

    private static Integer providerMargin(
            ProviderLimitProfile limits,
            PersistedRowEvaluation evaluation
    ) {
        var measurements = evaluation.contentMeasurements();
        if (!measurements.available()) {
            return null;
        }
        Integer title = limits.titleGraphemeHardMax() == null
                ? null
                : limits.titleGraphemeHardMax()
                - measurements.titleGraphemes();
        Integer description =
                limits.descriptionGraphemeHardMax() == null
                        ? null
                        : limits.descriptionGraphemeHardMax()
                        - measurements.descriptionGraphemes();
        if (title == null) {
            return description;
        }
        if (description == null) {
            return title;
        }
        return Math.min(title, description);
    }

    private static String rowPopulationFingerprint(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return PushMetricContracts.sha256(
                context.projectId() + "\0"
                        + context.runId() + "\0"
                        + evaluation.rowId() + "\0"
                        + evaluation.rowEvaluationId() + "\0"
                        + context.configFingerprint()
        );
    }

    private Mono<Long> insertReviewProjection(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return database.sql("""
                        INSERT INTO push_row_review_projections (
                            row_evaluation_id, project_id, effective_verdict,
                            review_state, review_version, updated_at
                        )
                        SELECT :rowEvaluationId,
                               :projectId,
                               COALESCE(
                                   snapshot.effective_verdict,
                                   :systemVerdict
                               ),
                               COALESCE(
                                   snapshot.review_state,
                                   :systemReviewState
                               ),
                               COALESCE(snapshot.review_version, 0),
                               :updatedAt
                          FROM (VALUES (1)) AS admission(singleton)
                          LEFT JOIN push_corrected_run_review_snapshots snapshot
                            ON snapshot.child_run_id = :runId
                           AND snapshot.project_id = :projectId
                           AND snapshot.origin_row_id = :originRowId
                        ON CONFLICT (row_evaluation_id) DO NOTHING
                        """)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("originRowId", evaluation.originRowId())
                .bind(
                        "systemVerdict",
                        evaluation.decision().verdict().name()
                )
                .bind(
                        "systemReviewState",
                        evaluation.decision().requiresHumanReview()
                                ? "PENDING"
                                : "UNREVIEWED"
                )
                .bind("updatedAt", timestamp(evaluation.evaluatedAt()))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> verifyReviewProjection(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return database.sql("""
                        SELECT count(*) AS matching
                          FROM push_row_review_projections projection
                          LEFT JOIN push_corrected_run_review_snapshots snapshot
                            ON snapshot.child_run_id = :runId
                           AND snapshot.project_id = :projectId
                           AND snapshot.origin_row_id = :originRowId
                         WHERE projection.row_evaluation_id = :rowEvaluationId
                           AND projection.project_id = :projectId
                           AND projection.effective_verdict = COALESCE(
                               snapshot.effective_verdict,
                               :systemVerdict
                           )
                           AND projection.review_state = COALESCE(
                               snapshot.review_state,
                               :systemReviewState
                           )
                           AND projection.review_version =
                               COALESCE(snapshot.review_version, 0)
                           AND projection.updated_at = :updatedAt
                        """)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("originRowId", evaluation.originRowId())
                .bind(
                        "systemVerdict",
                        evaluation.decision().verdict().name()
                )
                .bind(
                        "systemReviewState",
                        evaluation.decision().requiresHumanReview()
                                ? "PENDING"
                                : "UNREVIEWED"
                )
                .bind("updatedAt", timestamp(evaluation.evaluatedAt()))
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row review projection idempotency mismatch"
                        )));
    }

    private Mono<Long> insertRowEvaluation(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            PreparedPlan remediation
    ) {
        var decision = evaluation.decision();
        BatchSemanticContext semantic = context.batchSemantic();
        boolean semanticDraft = semantic != null
                && semantic.versions().available();
        SemanticVersionSnapshot versions = semanticDraft
                ? semantic.versions()
                : null;
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        WITH lineage AS (
                            SELECT CASE
                                WHEN CAST(
                                    :selectedParentEvaluationId AS uuid
                                ) IS NOT NULL
                                THEN CAST(
                                    :selectedParentEvaluationId AS uuid
                                )
                                ELSE (
                                    SELECT parent.id
                                      FROM push_row_evaluations parent
                                     WHERE parent.project_id = :projectId
                                       AND parent.root_run_id = :rootRunId
                                       AND parent.origin_row_id =
                                           :originRowId
                                       AND parent.source_run_id =
                                           CAST(:parentRunId AS uuid)
                                       AND parent
                                           .contributes_to_batch_verdict
                                     ORDER BY parent.revision_number DESC
                                     LIMIT 1
                                )
                            END AS parent_id,
                            COALESCE((
                                SELECT MAX(previous.revision_number)
                                  FROM push_row_evaluations previous
                                 WHERE previous.project_id = :projectId
                                   AND previous.root_run_id = :rootRunId
                                   AND previous.origin_row_id = :originRowId
                            ), 0) + 1 AS next_revision
                        )
                        INSERT INTO push_row_evaluations (
                            id, project_id, source_run_id, root_run_id,
                            source_row_id, origin_row_id,
                            parent_row_evaluation_id, content_revision_id,
                            revision_number, trigger, status,
                            contributes_to_batch_verdict, system_verdict,
                            quality_score, max_severity,
                            requires_human_review, display_metrics_json,
                            semantic_state,
                            profile_version, rule_version,
                            prompt_version, rubric_version,
                            model_capability_profile_version,
                            model_fingerprint,
                            calibration_profile_version,
                            calibration_status, recommendation_policy_version,
                            improvement_plan_json, evaluation_fingerprint,
                            semantic_cache_policy, cache_status, attempt_count,
                            approval_id,
                            idempotency_key_hash, created_by,
                            created_at, started_at, completed_at
                        )
                        SELECT
                            :id, :projectId, :sourceRunId, :rootRunId,
                            :sourceRowId, :originRowId,
                            CASE
                                WHEN :runType = 'INITIAL' THEN NULL
                                ELSE lineage.parent_id
                            END,
                            :contentRevisionId,
                            CASE
                                WHEN :runType = 'INITIAL' THEN 1
                                ELSE lineage.next_revision
                            END,
                            :trigger, :evaluationStatus,
                            TRUE, :systemVerdict,
                            :qualityScore, :maxSeverity,
                            :requiresHumanReview,
                            CAST(:displayMetrics AS jsonb),
                            :semanticState,
                            :profileVersion, :ruleVersion,
                            :promptVersion, :rubricVersion,
                            :modelCapabilityProfileVersion,
                            :modelFingerprint,
                            :calibrationProfileVersion,
                            'NOT_APPLICABLE', :recommendationPolicyVersion,
                            CAST(:improvementPlan AS jsonb), :evaluationFingerprint,
                            :semanticCachePolicy, :cacheStatus, 1,
                            :approvalId,
                            :idempotencyKeyHash, :createdBy,
                            :evaluatedAt, :evaluatedAt, :completedAt
                          FROM lineage
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("id", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("sourceRunId", context.runId())
                .bind("rootRunId", context.rootRunId())
                .bind("runType", context.runType().name())
                .bind("trigger", evaluationTrigger(context.runType()))
                .bind(
                        "evaluationStatus",
                        semanticDraft ? "EVALUATING" : "COMPLETED"
                )
                .bind(
                        "semanticState",
                        semanticDraft ? "RUNNING" : "NOT_REQUESTED"
                )
                .bind("sourceRowId", evaluation.rowId())
                .bind("originRowId", evaluation.originRowId())
                .bind("contentRevisionId", evaluation.contentRevisionId())
                .bind("systemVerdict", decision.verdict().name())
                .bind("qualityScore", decision.softScore().total())
                .bind(
                        "requiresHumanReview",
                        decision.requiresHumanReview()
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics(evaluation),
                                "evaluation display metrics"
                        )
                )
                .bind("profileVersion", context.profileVersion())
                .bind("ruleVersion", PushDeterministicRuleEngine.RULE_SET_VERSION)
                .bind("recommendationPolicyVersion", REMEDIATION_VERSION)
                .bind(
                        "semanticCachePolicy",
                        semanticDraft
                                ? semantic.cachePolicy().name()
                                : "BYPASS"
                )
                .bind(
                        "cacheStatus",
                        semanticDraft ? "MISS" : "BYPASSED"
                )
                .bind(
                        "improvementPlan",
                        jsonCodec.write(
                                remediation.improvementPlan(),
                                "evaluation improvement plan"
                        )
                )
                .bind("evaluationFingerprint", evaluation.evaluationFingerprint())
                .bind("idempotencyKeyHash", evaluation.evaluationFingerprint())
                .bind("createdBy", context.ownerId())
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()));
        spec = bindSemanticDraft(
                spec,
                semanticDraft ? semantic : null,
                versions,
                evaluation.evaluatedAt()
        );
        spec = context.parentRunId() == null
                ? spec.bindNull("parentRunId", UUID.class)
                : spec.bind("parentRunId", context.parentRunId());
        UUID selectedParent = selectedParentEvaluationId(
                context,
                evaluation.originRowId()
        );
        spec = selectedParent == null
                ? spec.bindNull(
                        "selectedParentEvaluationId",
                        UUID.class
                )
                : spec.bind(
                        "selectedParentEvaluationId",
                        selectedParent
                );
        spec = decision.maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind("maxSeverity", decision.maximumSeverity().name());
        return spec.fetch().rowsUpdated();
    }

    private static DatabaseClient.GenericExecuteSpec bindSemanticDraft(
            DatabaseClient.GenericExecuteSpec spec,
            BatchSemanticContext semantic,
            SemanticVersionSnapshot versions,
            Instant evaluatedAt
    ) {
        if (semantic == null || versions == null) {
            return spec
                    .bindNull("promptVersion", String.class)
                    .bindNull("rubricVersion", String.class)
                    .bindNull(
                            "modelCapabilityProfileVersion",
                            String.class
                    )
                    .bindNull("modelFingerprint", String.class)
                    .bindNull(
                            "calibrationProfileVersion",
                            String.class
                    )
                    .bindNull("approvalId", UUID.class)
                    .bind("completedAt", timestamp(evaluatedAt));
        }
        return spec
                .bind("promptVersion", versions.promptVersion())
                .bind("rubricVersion", versions.rubricVersion())
                .bind(
                        "modelCapabilityProfileVersion",
                        versions.modelCapabilityProfileVersion()
                )
                .bind("modelFingerprint", versions.modelFingerprint())
                .bind(
                        "calibrationProfileVersion",
                        versions.calibrationProfileVersion()
                )
                .bind("approvalId", semantic.approvalId())
                .bindNull("completedAt", OffsetDateTime.class);
    }

    private Mono<Void> verifyRowEvaluation(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            PreparedPlan remediation
    ) {
        BatchSemanticContext semantic = context.batchSemantic();
        boolean semanticDraft = semantic != null
                && semantic.versions().available();
        SemanticVersionSnapshot versions = semanticDraft
                ? semantic.versions()
                : null;
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        SELECT count(*) AS matching
                          FROM push_row_evaluations
                         WHERE id = :id
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND root_run_id = :rootRunId
                           AND source_row_id = :sourceRowId
                           AND origin_row_id = :originRowId
                           AND parent_row_evaluation_id IS NOT DISTINCT FROM (
                               SELECT CASE
                                   WHEN CAST(
                                       :selectedParentEvaluationId AS uuid
                                   ) IS NOT NULL
                                   THEN CAST(
                                       :selectedParentEvaluationId AS uuid
                                   )
                                   ELSE (
                                       SELECT parent.id
                                         FROM push_row_evaluations parent
                                        WHERE parent.project_id =
                                            :projectId
                                          AND parent.root_run_id =
                                            :rootRunId
                                          AND parent.origin_row_id =
                                            :originRowId
                                          AND parent.source_run_id =
                                            CAST(:parentRunId AS uuid)
                                          AND parent
                                              .contributes_to_batch_verdict
                                        ORDER BY
                                            parent.revision_number DESC
                                        LIMIT 1
                                   )
                               END
                           )
                           AND content_revision_id = :contentRevisionId
                           AND revision_number = (
                               SELECT MAX(latest.revision_number)
                                 FROM push_row_evaluations latest
                                WHERE latest.project_id = :projectId
                                  AND latest.root_run_id = :rootRunId
                                  AND latest.origin_row_id = :originRowId
                           )
                           AND trigger = :trigger
                           AND status = :evaluationStatus
                           AND contributes_to_batch_verdict
                           AND system_verdict = :systemVerdict
                           AND quality_score = :qualityScore
                           AND max_severity IS NOT DISTINCT FROM :maxSeverity
                           AND requires_human_review =
                               :requiresHumanReview
                           AND display_metrics_json =
                               CAST(:displayMetrics AS jsonb)
                           AND semantic_state = :semanticState
                           AND profile_version = :profileVersion
                           AND rule_version = :ruleVersion
                           AND prompt_version IS NOT DISTINCT FROM
                               CAST(:promptVersion AS varchar)
                           AND rubric_version IS NOT DISTINCT FROM
                               CAST(:rubricVersion AS varchar)
                           AND model_capability_profile_version
                               IS NOT DISTINCT FROM
                               CAST(:modelCapabilityProfileVersion AS varchar)
                           AND model_fingerprint IS NOT DISTINCT FROM
                               CAST(:modelFingerprint AS varchar)
                           AND calibration_profile_version
                               IS NOT DISTINCT FROM
                               CAST(:calibrationProfileVersion AS varchar)
                           AND calibration_status = 'NOT_APPLICABLE'
                           AND recommendation_policy_version = :recommendationPolicyVersion
                           AND improvement_plan_json = CAST(:improvementPlan AS jsonb)
                           AND evaluation_fingerprint = :fingerprint
                           AND semantic_cache_policy =
                               :semanticCachePolicy
                           AND cache_status = :cacheStatus
                           AND latest_semantic_execution_id IS NULL
                           AND approval_id IS NOT DISTINCT FROM
                               CAST(:approvalId AS uuid)
                           AND attempt_count = 1
                           AND version = 0
                           AND idempotency_key_hash = :fingerprint
                           AND failure_code IS NULL
                           AND created_by = :createdBy
                           AND created_at = :evaluatedAt
                           AND started_at = :evaluatedAt
                           AND completed_at IS NOT DISTINCT FROM
                               CAST(:completedAt AS timestamptz)
                        """)
                .bind("id", evaluation.rowEvaluationId())
                .bind("projectId", context.projectId())
                .bind("sourceRunId", context.runId())
                .bind("rootRunId", context.rootRunId())
                .bind("trigger", evaluationTrigger(context.runType()))
                .bind(
                        "evaluationStatus",
                        semanticDraft ? "EVALUATING" : "COMPLETED"
                )
                .bind(
                        "semanticState",
                        semanticDraft ? "RUNNING" : "NOT_REQUESTED"
                )
                .bind("sourceRowId", evaluation.rowId())
                .bind("originRowId", evaluation.originRowId())
                .bind("contentRevisionId", evaluation.contentRevisionId())
                .bind("systemVerdict", evaluation.decision().verdict().name())
                .bind("qualityScore", evaluation.decision().softScore().total())
                .bind(
                        "requiresHumanReview",
                        evaluation.decision().requiresHumanReview()
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics(evaluation),
                                "semantic display metrics"
                        )
                )
                .bind("profileVersion", context.profileVersion())
                .bind("ruleVersion", PushDeterministicRuleEngine.RULE_SET_VERSION)
                .bind("recommendationPolicyVersion", REMEDIATION_VERSION)
                .bind(
                        "semanticCachePolicy",
                        semanticDraft
                                ? semantic.cachePolicy().name()
                                : "BYPASS"
                )
                .bind(
                        "cacheStatus",
                        semanticDraft ? "MISS" : "BYPASSED"
                )
                .bind(
                        "improvementPlan",
                        jsonCodec.write(
                                remediation.improvementPlan(),
                                "semantic improvement plan"
                        )
                )
                .bind("fingerprint", evaluation.evaluationFingerprint())
                .bind("createdBy", context.ownerId())
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()));
        spec = bindSemanticDraft(
                spec,
                semanticDraft ? semantic : null,
                versions,
                evaluation.evaluatedAt()
        );
        spec = context.parentRunId() == null
                ? spec.bindNull("parentRunId", UUID.class)
                : spec.bind("parentRunId", context.parentRunId());
        UUID selectedParent = selectedParentEvaluationId(
                context,
                evaluation.originRowId()
        );
        spec = selectedParent == null
                ? spec.bindNull(
                        "selectedParentEvaluationId",
                        UUID.class
                )
                : spec.bind(
                        "selectedParentEvaluationId",
                        selectedParent
                );
        spec = evaluation.decision().maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind(
                        "maxSeverity",
                        evaluation.decision().maximumSeverity().name()
                );
        return spec.map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row evaluation idempotency mismatch"
                        )));
    }

    private Mono<Long> insertAttempt(PersistedRowEvaluation evaluation) {
        UUID attemptId = PushStableIds.forFact(
                evaluation.rowEvaluationId(),
                "attempt",
                "1"
        );
        return database.sql("""
                        INSERT INTO push_row_evaluation_attempts (
                            id, row_evaluation_id, attempt_number, trigger,
                            status, cache_status, started_at, completed_at
                        ) VALUES (
                            :id, :rowEvaluationId, 1, 'INITIAL',
                            'COMPLETED', 'BYPASSED', :evaluatedAt, :evaluatedAt
                        )
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("id", attemptId)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> verifyAttempt(PersistedRowEvaluation evaluation) {
        UUID attemptId = PushStableIds.forFact(
                evaluation.rowEvaluationId(),
                "attempt",
                "1"
        );
        return database.sql("""
                        SELECT count(*) AS matching
                          FROM push_row_evaluation_attempts
                         WHERE id = :id
                           AND row_evaluation_id = :rowEvaluationId
                           AND attempt_number = 1
                           AND trigger = 'INITIAL'
                           AND status = 'COMPLETED'
                           AND cache_status = 'BYPASSED'
                           AND semantic_execution_id IS NULL
                           AND failure_code IS NULL
                           AND started_at = :evaluatedAt
                           AND completed_at = :evaluatedAt
                        """)
                .bind("id", attemptId)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()))
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row evaluation attempt idempotency mismatch"
                        )));
    }

    private Mono<Long> insertFinding(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed,
            PreparedPlan prepared
    ) {
        RuleFinding finding = indexed.finding();
        UUID findingId = findingId(evaluation, indexed);
        Remediation remediation = prepared.remediation(findingId);
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_evaluation_findings (
                            id, project_id, run_id, row_id, row_evaluation_id,
                            rule_code, severity, verification_status,
                            calibration_status, evidence, details_json,
                            source, rule_version, remediation_status,
                            remediation_reason_code,
                            remediation_action_code, remediation_target_fields,
                            remediation_guidance,
                            remediation_constraints_json, requires_external_fact,
                            remediation_source, remediation_validation_status,
                            remediation_definition_version, created_at
                        ) VALUES (
                            :id, :projectId, :runId, :rowId, :rowEvaluationId,
                            :ruleCode, :severity, :verificationStatus,
                            'NOT_APPLICABLE', CAST(:evidence AS jsonb),
                            CAST(:details AS jsonb), 'DETERMINISTIC', :ruleVersion,
                            :remediationStatus, :remediationReasonCode,
                            :remediationActionCode,
                            CAST(:targetFields AS jsonb),
                            :remediationGuidance,
                            CAST(:constraints AS jsonb), :requiresExternalFact,
                            :remediationSource, :remediationValidationStatus,
                            :remediationDefinitionVersion, :createdAt
                        )
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("id", findingId)
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("ruleCode", finding.ruleCode())
                .bind("severity", finding.severity().name())
                .bind(
                        "verificationStatus",
                        finding.requiresHumanReview() ? "MANUAL_REQUIRED" : "NOT_REQUIRED"
                )
                .bind(
                        "evidence",
                        jsonCodec.write(finding.evidence(), "finding evidence")
                )
                .bind(
                        "details",
                        jsonCodec.write(finding.details(), "finding details")
                )
                .bind("ruleVersion", finding.ruleVersion())
                .bind("createdAt", timestamp(evaluation.evaluatedAt()));
        return bindRemediation(spec, remediation)
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> verifyFinding(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed,
            PreparedPlan prepared
    ) {
        RuleFinding finding = indexed.finding();
        UUID findingId = findingId(evaluation, indexed);
        Remediation remediation = prepared.remediation(findingId);
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        SELECT count(*) AS matching
                          FROM push_evaluation_findings
                         WHERE id = :id
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND row_id = :rowId
                           AND row_evaluation_id = :rowEvaluationId
                           AND rule_code = :ruleCode
                           AND severity = :severity
                           AND verification_status = :verificationStatus
                           AND calibration_status = 'NOT_APPLICABLE'
                           AND calibrated_reliability IS NULL
                           AND calibration_profile_version IS NULL
                           AND evidence = CAST(:evidence AS jsonb)
                           AND details_json = CAST(:details AS jsonb)
                           AND source = 'DETERMINISTIC'
                           AND rule_version = :ruleVersion
                           AND remediation_status = :remediationStatus
                           AND remediation_reason_code
                               IS NOT DISTINCT FROM :remediationReasonCode
                           AND remediation_action_code
                               IS NOT DISTINCT FROM :remediationActionCode
                           AND remediation_target_fields
                               = CAST(:targetFields AS jsonb)
                           AND remediation_guidance
                               IS NOT DISTINCT FROM :remediationGuidance
                           AND remediation_constraints_json
                               = CAST(:constraints AS jsonb)
                           AND requires_external_fact
                               = :requiresExternalFact
                           AND remediation_source = :remediationSource
                           AND remediation_validation_status
                               = :remediationValidationStatus
                           AND remediation_definition_version
                               = :remediationDefinitionVersion
                           AND created_at = :createdAt
                        """)
                .bind("id", findingId)
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowId", evaluation.rowId())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("ruleCode", finding.ruleCode())
                .bind("severity", finding.severity().name())
                .bind(
                        "verificationStatus",
                        finding.requiresHumanReview() ? "MANUAL_REQUIRED" : "NOT_REQUIRED"
                )
                .bind(
                        "evidence",
                        jsonCodec.write(finding.evidence(), "finding evidence")
                )
                .bind(
                        "details",
                        jsonCodec.write(finding.details(), "finding details")
                )
                .bind("ruleVersion", finding.ruleVersion())
                .bind("createdAt", timestamp(evaluation.evaluatedAt()));
        return bindRemediation(spec, remediation)
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row finding idempotency mismatch"
                        )));
    }

    private DatabaseClient.GenericExecuteSpec bindRemediation(
            DatabaseClient.GenericExecuteSpec spec,
            Remediation remediation
    ) {
        spec = spec
                .bind("remediationStatus", remediation.status().name())
                .bind(
                        "targetFields",
                        jsonCodec.write(
                                remediation.targetFields(),
                                "remediation target fields"
                        )
                )
                .bind(
                        "constraints",
                        jsonCodec.write(
                                remediation.constraints(),
                                "remediation constraints"
                        )
                )
                .bind(
                        "requiresExternalFact",
                        remediation.requiresExternalFact()
                )
                .bind("remediationSource", remediation.source().name())
                .bind(
                        "remediationValidationStatus",
                        remediation.validationStatus().name()
                )
                .bind(
                        "remediationDefinitionVersion",
                        remediation.definitionVersion()
                );
        spec = remediation.reasonCode() == null
                ? spec.bindNull("remediationReasonCode", String.class)
                : spec.bind(
                        "remediationReasonCode",
                        remediation.reasonCode().name()
                );
        spec = remediation.actionCode() == null
                ? spec.bindNull("remediationActionCode", String.class)
                : spec.bind(
                        "remediationActionCode",
                        remediation.actionCode().name()
                );
        return remediation.guidance() == null
                ? spec.bindNull("remediationGuidance", String.class)
                : spec.bind(
                        "remediationGuidance",
                        remediation.guidance()
                );
    }

    private Mono<Void> verifyFindingCount(PersistedRowEvaluation evaluation) {
        return database.sql("""
                        SELECT count(*) AS finding_count
                          FROM push_evaluation_findings
                         WHERE row_evaluation_id = :rowEvaluationId
                        """)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("finding_count"))
                .one()
                .flatMap(count -> count == evaluation.findings().size()
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row finding idempotency mismatch"
                        )));
    }

    private Mono<Void> projectRow(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        return projectRow(context, evaluation, null);
    }

    private Mono<Void> projectRow(
            EvaluationContext context,
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        Map<String, Object> displayMetrics = displayMetrics(
                evaluation,
                semantic
        );

        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE push_evaluation_rows
                           SET initial_row_evaluation_id = :rowEvaluationId,
                               latest_row_evaluation_id = :rowEvaluationId,
                               system_verdict = :systemVerdict,
                               effective_verdict = COALESCE((
                                   SELECT snapshot.effective_verdict
                                     FROM push_corrected_run_review_snapshots
                                          snapshot
                                    WHERE snapshot.child_run_id = :runId
                                      AND snapshot.project_id = :projectId
                                      AND snapshot.origin_row_id = :originRowId
                               ), :systemVerdict),
                               quality_score = :qualityScore,
                               max_severity = :maxSeverity,
                               requires_human_review = :requiresReview,
                               review_state = COALESCE((
                                   SELECT snapshot.review_state
                                     FROM push_corrected_run_review_snapshots
                                          snapshot
                                    WHERE snapshot.child_run_id = :runId
                                      AND snapshot.project_id = :projectId
                                      AND snapshot.origin_row_id = :originRowId
                               ), :systemReviewState),
                               review_version = COALESCE((
                                   SELECT snapshot.review_version
                                     FROM push_corrected_run_review_snapshots
                                          snapshot
                                    WHERE snapshot.child_run_id = :runId
                                      AND snapshot.project_id = :projectId
                                      AND snapshot.origin_row_id = :originRowId
                               ), 0),
                               display_metrics_json = CAST(:displayMetrics AS jsonb),
                               row_version = row_version + 1,
                               updated_at = :evaluatedAt
                         WHERE id = :rowId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND origin_row_id = :originRowId
                           AND content_hash = :contentHash
                           AND user_id_hmac = :userIdHmac
                           AND initial_row_evaluation_id IS NULL
                        """)
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("systemVerdict", evaluation.decision().verdict().name())
                .bind("qualityScore", evaluation.decision().softScore().total())
                .bind("requiresReview", evaluation.decision().requiresHumanReview())
                .bind(
                        "systemReviewState",
                        evaluation.decision().requiresHumanReview()
                                ? "PENDING"
                                : "UNREVIEWED"
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics,
                                "batch display metrics"
                        )
                )
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()))
                .bind("rowId", evaluation.rowId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("originRowId", evaluation.originRowId())
                .bind("contentHash", evaluation.contentHash())
                .bind("userIdHmac", evaluation.userIdHmac());
        spec = evaluation.decision().maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind(
                        "maxSeverity",
                        evaluation.decision().maximumSeverity().name()
                );
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : verifyProjection(context, evaluation));
    }

    private Mono<Void> verifyProjection(
            EvaluationContext context,
            PersistedRowEvaluation evaluation
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        SELECT count(*) AS matching
                          FROM push_evaluation_rows
                         WHERE id = :rowId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND row_number = :rowNumber
                           AND origin_row_id = :originRowId
                           AND user_id_hmac = :userIdHmac
                           AND content_hash = :contentHash
                           AND initial_row_evaluation_id = :rowEvaluationId
                           AND latest_row_evaluation_id = :rowEvaluationId
                           AND system_verdict = :systemVerdict
                           AND effective_verdict = COALESCE((
                               SELECT snapshot.effective_verdict
                                 FROM push_corrected_run_review_snapshots
                                      snapshot
                                WHERE snapshot.child_run_id = :runId
                                  AND snapshot.project_id = :projectId
                                  AND snapshot.origin_row_id = :originRowId
                           ), :systemVerdict)
                           AND quality_score = :qualityScore
                           AND max_severity IS NOT DISTINCT FROM :maxSeverity
                           AND cluster_id IS NULL
                           AND requires_human_review = :requiresReview
                           AND semantic_state = 'NOT_REQUESTED'
                           AND review_state = COALESCE((
                               SELECT snapshot.review_state
                                 FROM push_corrected_run_review_snapshots
                                      snapshot
                                WHERE snapshot.child_run_id = :runId
                                  AND snapshot.project_id = :projectId
                                  AND snapshot.origin_row_id = :originRowId
                           ), :systemReviewState)
                           AND source_state = 'AVAILABLE'
                           AND content_visibility = 'AVAILABLE'
                           AND display_metrics_json = CAST(:displayMetrics AS jsonb)
                           AND row_version = 1
                           AND review_version = COALESCE((
                               SELECT snapshot.review_version
                                 FROM push_corrected_run_review_snapshots
                                      snapshot
                                WHERE snapshot.child_run_id = :runId
                                  AND snapshot.project_id = :projectId
                                  AND snapshot.origin_row_id = :originRowId
                           ), 0)
                           AND updated_at = :evaluatedAt
                        """)
                .bind("rowId", evaluation.rowId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowNumber", evaluation.rowNumber())
                .bind("originRowId", evaluation.originRowId())
                .bind("userIdHmac", evaluation.userIdHmac())
                .bind("contentHash", evaluation.contentHash())
                .bind("rowEvaluationId", evaluation.rowEvaluationId())
                .bind("systemVerdict", evaluation.decision().verdict().name())
                .bind("qualityScore", evaluation.decision().softScore().total())
                .bind("requiresReview", evaluation.decision().requiresHumanReview())
                .bind(
                        "systemReviewState",
                        evaluation.decision().requiresHumanReview()
                                ? "PENDING"
                                : "UNREVIEWED"
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics(evaluation),
                                "batch semantic display metrics"
                        )
                )
                .bind("evaluatedAt", timestamp(evaluation.evaluatedAt()));
        spec = evaluation.decision().maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind(
                        "maxSeverity",
                        evaluation.decision().maximumSeverity().name()
                );
        return spec.map((row, metadata) -> rowReaders.read(row)
                        .requiredLong("matching"))
                .one()
                .flatMap(matching -> matching == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row projection idempotency mismatch"
                        )));
    }

    private static UUID findingId(
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed
    ) {
        RuleFinding finding = indexed.finding();
        return PushStableIds.forFact(
                evaluation.rowEvaluationId(),
                "finding",
                indexed.index() + ":" + finding.ruleCode()
                        + ":" + finding.ruleVersion()
        );
    }

    private static Map<String, Object> displayMetrics(
            PersistedRowEvaluation evaluation
    ) {
        return displayMetrics(evaluation, null);
    }

    private static Map<String, Object> displayMetrics(
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        Map<String, Object> displayMetrics = new LinkedHashMap<>();
        var measurements = evaluation.contentMeasurements();
        if (measurements.available()) {
            displayMetrics.put(
                    "titleCodePoints",
                    measurements.titleCodePoints()
            );
            displayMetrics.put(
                    "titleGraphemes",
                    measurements.titleGraphemes()
            );
            displayMetrics.put(
                    "titleUtf8Bytes",
                    measurements.titleUtf8Bytes()
            );
            displayMetrics.put(
                    "descriptionCodePoints",
                    measurements.descriptionCodePoints()
            );
            displayMetrics.put(
                    "descriptionGraphemes",
                    measurements.descriptionGraphemes()
            );
            displayMetrics.put(
                    "descriptionUtf8Bytes",
                    measurements.descriptionUtf8Bytes()
            );
            displayMetrics.put(
                    "payloadUtf8Bytes",
                    measurements.payloadUtf8Bytes()
            );
            displayMetrics.put("truncated", false);
            displayMetrics.put(
                    "providerHardLimitExceeded",
                    measurements.providerHardLimitExceeded()
            );
        }
        displayMetrics.put(
                "scoreDefinitionVersion",
                evaluation.decision().softScore().definitionVersion()
        );
        displayMetrics.put("thresholdVersion", THRESHOLD_VERSION);
        displayMetrics.put("hardGatePolicyVersion", HARD_GATE_POLICY_VERSION);
        displayMetrics.put("dimensions", evaluation.decision().softScore().dimensions());
        if (semantic != null && !semantic.profileEvaluations().isEmpty()) {
            Map<String, Object> effectiveWeights = new LinkedHashMap<>();
            Map<String, Object> contributions = new LinkedHashMap<>();
            semantic.profileEvaluations().forEach(result -> {
                effectiveWeights.put(
                        result.code(),
                        result.effectiveWeightPercent() == null
                                ? BigDecimal.ZERO
                                : result.effectiveWeightPercent()
                );
                contributions.put(
                        result.code(),
                        result.contribution() == null
                                ? BigDecimal.ZERO
                                : result.contribution()
                );
            });
            displayMetrics.put(
                    "profileEvaluations",
                    semantic.profileEvaluations()
            );
            displayMetrics.put(
                    "profileEffectiveWeights",
                    effectiveWeights
            );
            displayMetrics.put("profileContributions", contributions);
            displayMetrics.put(
                    "profileMissingResultPolicy",
                    "EXCLUDE_AND_REWEIGHT"
            );
        }
        displayMetrics.put(
                "deterministicHardGateCount",
                evaluation.decision().deterministicHardGateCount()
        );
        displayMetrics.put(
                "exactContentGroupFingerprint",
                evaluation.duplicateSignal().exactContentGroupFingerprint()
        );
        displayMetrics.put(
                "exactContentGroupSize",
                evaluation.duplicateSignal().exactContentGroupSize()
        );
        displayMetrics.put(
                "recipientGroupFingerprint",
                evaluation.duplicateSignal().recipientGroupFingerprint()
        );
        displayMetrics.put(
                "recipientGroupSize",
                evaluation.duplicateSignal().recipientGroupSize()
        );
        return displayMetrics;
    }

    private static String effectiveSemanticVerdict(
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        Verdict verdict = evaluation.decision().verdict();
        return semantic.reviewRequired() && verdict == Verdict.PASS
                ? Verdict.REVIEW.name()
                : verdict.name();
    }

    private List<IndexedFinding> indexedFindings(
            PersistedRowEvaluation evaluation
    ) {
        java.util.ArrayList<IndexedFinding> indexed = new java.util.ArrayList<>();
        for (int index = 0; index < evaluation.findings().size(); index++) {
            indexed.add(new IndexedFinding(index, evaluation.findings().get(index)));
        }
        return List.copyOf(indexed);
    }

    private static UUID selectedParentEvaluationId(
            EvaluationContext context,
            UUID originRowId
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        return correction != null
                && correction.originRowId().equals(originRowId)
                ? correction.rowEvaluationId()
                : null;
    }

    private static String evaluationTrigger(RunType runType) {
        return switch (runType) {
            case INITIAL -> "BATCH_INITIAL";
            case FULL_RESCORE -> "FULL_RESCORE";
            case ROW_CORRECTION -> "BATCH_CHILD";
        };
    }

    private record IndexedFinding(int index, RuleFinding finding) {
    }

    private record CheckpointRange(int previous, int next) {
    }
}
