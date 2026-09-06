package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.OracleAuthorityModel;
import com.svedentsov.qa.pushquality.application.PushSemanticTaskRuntimePolicy;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresPushEvaluatorQualityComparisonRepository
    implements PushEvaluatorQualityComparisonPort {

    private static final String COST_CURRENCY = "USD";

    private static final String COMPARISON_COLUMNS = """
        id, project_id, evaluator_code, purpose, comparison_type,
        baseline_version_id, baseline_version_number,
        baseline_artifact_digest, candidate_version_id,
        candidate_version_number, candidate_artifact_digest,
        candidate_author_id, policy_version_id, status,
        request_fingerprint, content_hash, metric_snapshot_hash,
        recommendation, recommendation_reasons,
        baseline_head_revision_at_creation, aggregate_revision,
        failure_code, created_by, created_at, updated_at, ready_at
        """;

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityComparisonRepository(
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

    @Override
    public Mono<EvaluatorVersionRef> findVersion(
        String evaluatorCode,
        UUID versionId
    ) {
        return database.sql("""
                SELECT version.id, version.version_number,
                       version.content_digest, version.created_by
                  FROM push_evaluator_template_versions version
                 WHERE version.evaluator_code = :evaluatorCode
                   AND version.id = :versionId
                """)
            .bind("evaluatorCode", evaluatorCode)
            .bind("versionId", versionId)
            .map((row, ignored) -> version(row))
            .one();
    }

    @Override
    public Mono<UUID> findProfilePublication(UUID projectId) {
        return database.sql("""
                SELECT event.publication_id
                  FROM push_evaluator_profile_default_events event
                  JOIN push_evaluator_profile_publications publication
                    ON publication.id = event.publication_id
                   AND publication.project_id = event.project_id
                 WHERE event.project_id = :projectId
                 ORDER BY event.selected_at DESC, event.id DESC
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .map((row, ignored) -> required(row, "publication_id", UUID.class))
            .one();
    }

    @Override
    public Mono<EvaluatorVersionRef> findBaseline(
        UUID projectId,
        String evaluatorCode,
        BaselineMode mode,
        ManualRunIdentity manualRun
    ) {
        if (mode == BaselineMode.NONE) return Mono.empty();
        if (mode == BaselineMode.MANUAL_RUN) {
            if (manualRun == null) return Mono.empty();
            return database.sql("""
                    WITH matching AS (
                        SELECT version.id, version.version_number,
                               version.content_digest,
                               version.created_by
                          FROM push_quality_dataset_test_runs run
                          LEFT JOIN push_evaluation_runs operational
                            ON operational.id = run.operational_run_id
                           AND operational.project_id = run.project_id
                          JOIN push_quality_dataset_test_run_bindings binding
                            ON binding.run_id = run.id
                           AND binding.project_id = run.project_id
                          JOIN push_evaluator_template_versions version
                            ON version.id = binding.evaluator_version_id
                           AND version.evaluator_code = binding.evaluator_code
                         WHERE run.project_id = :projectId
                           AND (
                               :runKind = 'DATASET_TEST_RUN'
                               AND run.id = :runId
                               OR :runKind = 'OPERATIONAL_RUN'
                               AND operational.id = :runId
                           )
                           AND binding.evaluator_code = :evaluatorCode
                           AND run.status IN ('COMPLETED', 'PARTIAL')
                    )
                    SELECT id, version_number, content_digest, created_by
                      FROM matching
                     WHERE (SELECT count(*) FROM matching) = 1
                    """)
                .bind("projectId", projectId)
                .bind("runKind", manualRun.kind().name())
                .bind("runId", manualRun.runId())
                .bind("evaluatorCode", evaluatorCode)
                .map((row, ignored) -> version(row))
                .one();
        }
        String idColumn = mode == BaselineMode.PREVIOUS_APPROVED
            ? "approved_version_id" : "golden_version_id";
        String numberColumn = mode == BaselineMode.PREVIOUS_APPROVED
            ? "approved_version_number" : "golden_version_number";
        String digestColumn = mode == BaselineMode.PREVIOUS_APPROVED
            ? "approved_artifact_digest" : "golden_artifact_digest";
        String authorityPredicate = mode == BaselineMode.PREVIOUS_APPROVED
            ? """
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_quality_eligible_approvals eligible
                        WHERE eligible.decision_id = head.approved_decision_id
                          AND eligible.project_id = head.project_id
                          AND eligible.evaluator_code = head.evaluator_code
                          AND eligible.candidate_version_id
                              = head.approved_version_id
                          AND eligible.candidate_version_number
                              = head.approved_version_number
                          AND eligible.candidate_artifact_digest
                              = head.approved_artifact_digest
                   )
                """
            : "";
        String query = """
                SELECT head.%s AS id, head.%s AS version_number,
                       head.%s AS content_digest, version.created_by
                  FROM push_evaluator_quality_baseline_heads head
                  JOIN push_evaluator_template_versions version
                    ON version.id = head.%s
                   AND version.evaluator_code = head.evaluator_code
                 WHERE head.project_id = :projectId
                   AND head.evaluator_code = :evaluatorCode
                   AND head.%s IS NOT NULL
                """.formatted(
                    idColumn, numberColumn, digestColumn, idColumn, idColumn
                ) + authorityPredicate;
        return database.sql(query)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> version(row))
            .one();
    }

    @Override
    public Mono<RateCardResolution> findRateCard(
        UUID projectId,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        Instant effectiveAt
    ) {
        return database.sql("""
                WITH binding AS (
                    SELECT value -> 'executionConfiguration' ->> 'mechanism'
                               AS mechanism
                      FROM push_evaluator_profile_publications publication
                     CROSS JOIN LATERAL jsonb_array_elements(
                           publication.evaluator_bindings_json
                     ) value
                     WHERE publication.project_id = :projectId
                       AND publication.id = :profilePublicationId
                       AND value ->> 'evaluatorCode' = :evaluatorCode
                       AND (value ->> 'evaluatorVersionId')::uuid
                           = :evaluatorVersionId
                )
                SELECT NULL::uuid AS rate_card_version_id,
                       'NONE'::varchar AS provider,
                       'NONE'::varchar AS model,
                       'USD'::char(3) AS currency,
                       0::numeric AS input_token_rate,
                       0::numeric AS output_token_rate,
                       FALSE AS model_call_required
                  FROM binding
                 WHERE mechanism = 'DETERMINISTIC'
                UNION ALL
                SELECT rate.id, rate.provider, rate.model, rate.currency,
                       rate.input_token_rate, rate.output_token_rate,
                       TRUE AS model_call_required
                  FROM binding
                  JOIN LATERAL (
                        SELECT card.id, card.provider, card.model,
                               card.currency, card.input_token_rate,
                               card.output_token_rate
                          FROM push_evaluator_quality_rate_card_versions card
                         WHERE card.provider = 'OLLAMA'
                           AND card.model = :model
                           AND card.currency = :currency
                           AND card.effective_from <= :effectiveAt
                           AND (
                               card.effective_until IS NULL
                               OR card.effective_until > :effectiveAt
                           )
                         ORDER BY card.effective_from DESC, card.id DESC
                         LIMIT 1
                  ) rate ON binding.mechanism = 'LLM'
                """)
            .bind("projectId", projectId)
            .bind("profilePublicationId", profilePublicationId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("evaluatorVersionId", evaluatorVersionId)
            .bind("model", PushSemanticTaskRuntimePolicy.PINNED_MODEL)
            .bind("currency", COST_CURRENCY)
            .bind("effectiveAt", at(effectiveAt))
            .map((row, ignored) -> new RateCardResolution(
                row.get("rate_card_version_id", UUID.class),
                required(row, "provider", String.class),
                required(row, "model", String.class),
                required(row, "currency", String.class).trim(),
                required(row, "input_token_rate", BigDecimal.class),
                required(row, "output_token_rate", BigDecimal.class),
                Boolean.TRUE.equals(row.get("model_call_required", Boolean.class))
            ))
            .one();
    }

    @Override
    public Mono<PolicyResolution> findPolicy(
        UUID projectId,
        String evaluatorCode,
        UUID policyVersionId
    ) {
        return database.sql("""
                SELECT id, version_number, content_hash, status, task_type,
                       policy_json
                  FROM push_evaluator_quality_policy_versions
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND id = :policyVersionId
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("policyVersionId", policyVersionId)
            .map((row, ignored) -> new PolicyResolution(
                required(row, "id", UUID.class),
                required(row, "version_number", Long.class),
                required(row, "content_hash", String.class),
                "PUBLISHED".equals(required(row, "status", String.class)),
                TaskType.valueOf(required(row, "task_type", String.class)),
                json.read(required(row, "policy_json", Json.class), "policy_json")
            ))
            .one();
    }

    @Override
    public Mono<EvidenceResolution> findEvidence(
        UUID projectId,
        UUID revisionId
    ) {
        return database.sql("""
                SELECT revision.dataset_id, revision.id AS revision_id,
                       revision.purpose, revision.item_count,
                       revision.content_sha256,
                       revision.contamination_status,
                       CASE
                           WHEN revision.purpose = 'PRODUCTION_MONITORING'
                               THEN 'HUMAN_INDEPENDENT'
                           WHEN revision.purpose = 'HELD_OUT'
                               THEN COALESCE(golden.authority_model, 'UNKNOWN')
                           ELSE 'UNKNOWN'
                       END AS oracle_authority_model,
                       COALESCE(bool_and(item.label_status = 'ADJUDICATED'), FALSE)
                           AS all_adjudicated,
                       batch.id AS annotation_batch_id,
                       batch.status AS annotation_batch_status,
                       batch.selected_sample_hash,
                       batch.sampling_design_digest,
                       batch.target_size, batch.adjudicated_size,
                       batch.remaining_labels,
                       batch.pilot_snapshot_id,
                       batch.pilot_hash AS batch_pilot_hash,
                       pilot.status AS pilot_status,
                       pilot.snapshot_hash AS pilot_snapshot_hash,
                       ess.effective_sample_size
                  FROM push_evaluator_quality_dataset_revision_evidence revision
                  LEFT JOIN push_quality_golden_datasets golden
                    ON golden.project_id = revision.project_id
                   AND golden.published_dataset_id = revision.dataset_id
                   AND golden.published_revision_id = revision.id
                  LEFT JOIN push_quality_dataset_revision_items item
                    ON item.revision_id = revision.id
                   AND item.project_id = revision.project_id
                   AND item.dataset_id = revision.dataset_id
                  LEFT JOIN push_quality_annotation_batches batch
                    ON batch.published_revision_id = revision.id
                   AND batch.project_id = revision.project_id
                  LEFT JOIN push_evaluator_quality_annotation_pilots pilot
                    ON pilot.id = batch.pilot_snapshot_id
                   AND pilot.project_id = batch.project_id
                   AND pilot.evaluator_code = batch.evaluator_code
                   AND pilot.policy_version_id = batch.policy_version_id
                  LEFT JOIN LATERAL (
                        SELECT sum(stratum_ess)::double precision
                                   AS effective_sample_size
                          FROM (
                                SELECT power(sum(cluster_weight), 2)
                                           / nullif(
                                               sum(power(cluster_weight, 2)), 0
                                           ) AS stratum_ess
                                  FROM (
                                        SELECT unit.stratum, unit.cluster_id,
                                               sum(
                                                   1::numeric
                                                   / unit.inclusion_probability
                                               ) AS cluster_weight
                                          FROM push_quality_annotation_units unit
                                         WHERE unit.batch_id = batch.id
                                           AND unit.project_id = batch.project_id
                                           AND unit.assignment_state = 'ADJUDICATED'
                                         GROUP BY unit.stratum, unit.cluster_id
                                  ) clusters
                                 GROUP BY stratum
                          ) strata
                  ) ess ON batch.id IS NOT NULL
                 WHERE revision.project_id = :projectId
                   AND revision.id = :revisionId
                 GROUP BY revision.dataset_id, revision.id, revision.purpose,
                          revision.item_count, revision.content_sha256,
                          revision.contamination_status,
                          golden.authority_model,
                          batch.id, batch.status, batch.selected_sample_hash,
                          batch.sampling_design_digest, batch.target_size,
                          batch.adjudicated_size, batch.remaining_labels,
                          batch.pilot_snapshot_id, batch.pilot_hash,
                          pilot.status, pilot.snapshot_hash,
                          ess.effective_sample_size
                """)
            .bind("projectId", projectId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> new EvidenceResolution(
                required(row, "dataset_id", UUID.class),
                required(row, "revision_id", UUID.class),
                required(row, "purpose", String.class),
                OracleAuthorityModel.valueOf(required(
                    row, "oracle_authority_model", String.class
                )),
                required(row, "item_count", Integer.class),
                required(row, "content_sha256", String.class),
                Boolean.TRUE.equals(row.get("all_adjudicated", Boolean.class)),
                row.get("annotation_batch_id", UUID.class),
                row.get("annotation_batch_status", String.class),
                row.get("selected_sample_hash", String.class),
                row.get("sampling_design_digest", String.class),
                row.get("target_size", Integer.class),
                row.get("adjudicated_size", Integer.class),
                row.get("remaining_labels", Integer.class),
                row.get("effective_sample_size", Double.class),
                row.get("pilot_snapshot_id", UUID.class),
                row.get("pilot_status", String.class),
                row.get("batch_pilot_hash", String.class),
                row.get("pilot_snapshot_hash", String.class),
                required(row, "contamination_status", String.class)
            ))
            .one();
    }

    @Override
    public Mono<Boolean> isGoldenEvidenceCompatible(
        UUID projectId,
        UUID revisionId,
        String evaluatorCode,
        UUID evaluatorVersionId
    ) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM push_quality_golden_datasets golden
                    JOIN push_evaluator_quality_dataset_revision_evidence evidence
                      ON evidence.project_id=golden.project_id AND evidence.id=:revisionId
                     AND evidence.purpose='HELD_OUT' AND evidence.contamination_status='CLEAN'
                    WHERE golden.project_id=:projectId AND golden.evaluator_code=:evaluatorCode
                      AND golden.contamination_status='CLEAN'
                      AND (
                        golden.status='PUBLISHED'
                        AND golden.published_revision_id=evidence.id
                        AND golden.published_dataset_id=evidence.dataset_id
                        AND EXISTS (
                            SELECT 1 FROM push_quality_golden_working_release_receipts receipt
                            JOIN push_quality_golden_working_successors successor
                              ON successor.id=receipt.successor_id AND successor.state='RELEASED'
                             AND successor.project_id=receipt.project_id
                             AND successor.golden_dataset_id=receipt.golden_dataset_id
                             AND successor.released_revision_id=receipt.dataset_revision_id
                            JOIN push_evaluator_quality_dataset_revision_evidence control
                              ON control.id=receipt.control_revision_id AND control.project_id=receipt.project_id
                             AND control.dataset_id=receipt.control_dataset_id
                             AND control.purpose='HELD_OUT' AND control.contamination_status='CLEAN'
                            WHERE receipt.project_id=golden.project_id AND receipt.golden_dataset_id=golden.id
                              AND receipt.evaluator_code=golden.evaluator_code
                              AND receipt.dataset_revision_id=evidence.id
                              AND receipt.content_sha256=evidence.content_sha256
                              AND receipt.release_hash=golden.published_release_hash
                              AND (receipt.evaluator_version_id=:evaluatorVersionId OR EXISTS (
                                  SELECT 1 FROM push_quality_golden_oracle_compatibility_decisions compatibility
                                   WHERE compatibility.golden_dataset_id=golden.id
                                     AND compatibility.project_id=golden.project_id
                                     AND compatibility.evaluator_code=golden.evaluator_code
                                     AND compatibility.anchor_evaluator_version_id=receipt.evaluator_version_id
                                     AND compatibility.candidate_evaluator_version_id=:evaluatorVersionId
                                     AND compatibility.verdict='COMPATIBLE'
                              ))
                        )
                        OR golden.status='READY_TO_PUBLISH' AND EXISTS (
                            SELECT 1 FROM push_quality_golden_dataset_release_candidates candidate
                             WHERE candidate.golden_dataset_id=golden.id AND candidate.project_id=golden.project_id
                               AND candidate.evaluator_code=golden.evaluator_code
                               AND candidate.revision_id=evidence.id AND candidate.dataset_id=evidence.dataset_id
                               AND candidate.anchor_evaluator_version_id=:evaluatorVersionId
                        )
                      )
                ) AS compatible
                """)
            .bind("projectId", projectId)
            .bind("revisionId", revisionId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("evaluatorVersionId", evaluatorVersionId)
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("compatible", Boolean.class)
            ))
            .one()
            .defaultIfEmpty(false);
    }

    @Override
    public Mono<Long> baselineHeadRevision(UUID projectId, String evaluatorCode) {
        return database.sql("""
                SELECT aggregate_revision
                  FROM push_evaluator_quality_baseline_heads
                 WHERE project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                """)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> required(row, "aggregate_revision", Long.class))
            .one();
    }

    @Override
    public Mono<ResolvedPreflight> savePreflight(ResolvedPreflight preflight) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_preflights (
                    id, project_id, evaluator_code, actor_id,
                    request_json, request_hash, resolved_json, resolved_hash,
                    eligible, reason_codes, created_at, expires_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, :actorId,
                    :requestJson, :requestHash, :resolvedJson, :resolvedHash,
                    :eligible, :reasonCodes, :createdAt, :expiresAt
                )
                RETURNING resolved_json
                """)
            .bind("id", preflight.preflightId())
            .bind("projectId", preflight.projectId())
            .bind("evaluatorCode", preflight.evaluatorCode())
            .bind("actorId", preflight.actorId())
            .bind("requestJson", Json.of(write(preflight.request())))
            .bind("requestHash", preflight.requestHash())
            .bind("resolvedJson", Json.of(write(preflight)))
            .bind("resolvedHash", preflight.resolvedHash())
            .bind("eligible", preflight.eligible())
            .bind("reasonCodes", Json.of(write(preflight.reasonCodes())))
            .bind("createdAt", at(preflight.createdAt()))
            .bind("expiresAt", at(preflight.expiresAt()))
            .map((row, ignored) -> readPreflight(row))
            .one();
    }

    @Override
    public Mono<ResolvedPreflight> findPreflight(
        UUID projectId,
        String evaluatorCode,
        UUID preflightId,
        String actorId,
        Instant now
    ) {
        return database.sql("""
                SELECT resolved_json
                  FROM push_evaluator_quality_preflights
                 WHERE id = :preflightId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND actor_id = :actorId
                   AND expires_at > :now
                """)
            .bind("preflightId", preflightId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("actorId", actorId)
            .bind("now", at(now))
            .map((row, ignored) -> readPreflight(row))
            .one();
    }

    @Override
    public Mono<StoredComparison> create(CreateComparison command) {
        return transactions.transactional(Mono.defer(() -> lock(command)
            .then(findReceipt(command))
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(receipt -> {
                if (receipt.isPresent()) {
                    return receipt.get().requestHash().equals(command.requestHash())
                        ? findComparison(receipt.get().resourceId())
                        : Mono.empty();
                }
                return insertComparison(command)
                    .flatMap(comparison -> insertEvidenceRefs(command)
                        .then(insertSlots(command))
                        .then(insertReceipt(command))
                        .thenReturn(comparison));
            })));
    }

    private Mono<Void> lock(CreateComparison command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-evaluator-quality-comparison:'
                    || :projectId::TEXT || ':' || :actorId || ':'
                    || :idempotencyKeyHash,
                    738
                ))
                """)
            .bind("projectId", command.preflight().projectId())
            .bind("actorId", command.preflight().actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private record Receipt(UUID resourceId, String requestHash) {
    }

    private Mono<Receipt> findReceipt(CreateComparison command) {
        return database.sql("""
                SELECT resource_id, request_hash
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = 'COMPARISON_CREATE'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.preflight().projectId())
            .bind("actorId", command.preflight().actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class)
            ))
            .one();
    }

    private Mono<StoredComparison> insertComparison(CreateComparison command) {
        ResolvedPreflight preflight = command.preflight();
        EvaluatorVersionRef baseline = preflight.baseline();
        GenericExecuteSpec sql = database.sql("""
                INSERT INTO push_evaluator_quality_comparisons (
                    id, project_id, evaluator_code, purpose, comparison_type,
                    baseline_version_id, baseline_version_number,
                    baseline_artifact_digest, candidate_version_id,
                    candidate_version_number, candidate_artifact_digest,
                    candidate_author_id, policy_version_id, status,
                    request_fingerprint, idempotency_key_hash,
                    baseline_head_revision_at_creation, aggregate_revision,
                    created_by, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, :purpose, :comparisonType,
                    :baselineVersionId, :baselineVersionNumber,
                    :baselineArtifactDigest, :candidateVersionId,
                    :candidateVersionNumber, :candidateArtifactDigest,
                    :candidateAuthorId, :policyVersionId, 'RUN_SLOTS_RESERVED',
                    :requestFingerprint, :idempotencyKeyHash,
                    :baselineHeadRevision, 1, :actorId, :now, :now
                )
                RETURNING %s
                """.formatted(COMPARISON_COLUMNS))
            .bind("id", command.comparisonId())
            .bind("projectId", preflight.projectId())
            .bind("evaluatorCode", preflight.evaluatorCode())
            .bind("purpose", preflight.request().purpose().name())
            .bind("comparisonType", preflight.request().type().name())
            .bind("candidateVersionId", preflight.candidate().versionId())
            .bind("candidateVersionNumber", preflight.candidate().versionNumber())
            .bind("candidateArtifactDigest", preflight.candidate().artifactDigest())
            .bind("candidateAuthorId", preflight.candidate().authorId())
            .bind("policyVersionId", preflight.policy().id())
            .bind("requestFingerprint", preflight.resolvedHash())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("baselineHeadRevision", preflight.baselineHeadRevision())
            .bind("actorId", preflight.actorId())
            .bind("now", at(command.now()));
        sql = bindNullable(sql, "baselineVersionId",
            baseline == null ? null : baseline.versionId());
        sql = bindNullable(sql, "baselineVersionNumber",
            baseline == null ? null : baseline.versionNumber());
        sql = bindNullable(sql, "baselineArtifactDigest",
            baseline == null ? null : baseline.artifactDigest());
        return sql.map((row, ignored) -> comparison(row)).one();
    }

    private Mono<Void> insertSlots(CreateComparison command) {
        ResolvedPreflight preflight = command.preflight();
        return Flux.fromIterable(preflight.evidence())
            .concatMap(evidence -> {
                Mono<Void> candidate = insertSlot(
                    command, evidence, preflight.candidate(), "CANDIDATE"
                );
                if (preflight.request().type() == ComparisonType.INITIAL_BASELINE) {
                    return candidate;
                }
                return insertSlot(
                    command, evidence, preflight.baseline(), "BASELINE"
                ).then(candidate);
            })
            .then();
    }

    private Mono<Void> insertEvidenceRefs(CreateComparison command) {
        return Flux.fromIterable(command.preflight().evidence())
            .concatMap(evidence -> {
                GenericExecuteSpec sql = database.sql("""
                        INSERT INTO push_evaluator_quality_comparison_evidence_refs (
                            comparison_id, project_id, evaluator_code,
                            source_type, dataset_id, dataset_revision_id,
                            oracle_authority_model,
                            population_fingerprint, manifest_digest,
                            sampling_design_digest, label_status,
                            labeled_count, target_count, remaining_count,
                            effective_sample_size, created_at
                        ) VALUES (
                            :comparisonId, :projectId, :evaluatorCode,
                            :sourceType, :datasetId, :datasetRevisionId,
                            :oracleAuthorityModel,
                            :populationFingerprint, :manifestDigest,
                            :samplingDesignDigest, :labelStatus,
                            :labeledCount, :targetCount, :remainingCount,
                            :effectiveSampleSize, :now
                        )
                        """)
                    .bind("comparisonId", command.comparisonId())
                    .bind("projectId", command.preflight().projectId())
                    .bind("evaluatorCode", command.preflight().evaluatorCode())
                    .bind("sourceType", evidence.revision().source().name())
                    .bind("datasetId", evidence.revision().datasetId())
                    .bind("datasetRevisionId",
                        evidence.revision().datasetRevisionId())
                    .bind("oracleAuthorityModel",
                        evidence.revision().oracleAuthorityModel().name())
                    .bind("populationFingerprint",
                        evidence.revision().populationFingerprint())
                    .bind("manifestDigest",
                        evidence.revision().manifestDigest())
                    .bind("labelStatus", evidence.labelStatus())
                    .bind("labeledCount", evidence.labeledCount())
                    .bind("targetCount", evidence.targetCount())
                    .bind("remainingCount", evidence.remainingCount())
                    .bind("now", at(command.now()));
                String design = evidence.revision().samplingDesignDigest();
                sql = design == null
                    ? sql.bindNull("samplingDesignDigest", String.class)
                    : sql.bind("samplingDesignDigest", design);
                Double effective = evidence.effectiveSampleSize();
                sql = effective == null
                    ? sql.bindNull("effectiveSampleSize", Double.class)
                    : sql.bind("effectiveSampleSize", effective);
                return sql.fetch().rowsUpdated();
            })
            .then();
    }

    private Mono<Void> insertSlot(
        CreateComparison command,
        ResolvedEvidence evidence,
        EvaluatorVersionRef version,
        String side
    ) {
        String source = evidence.revision().source().name();
        String natural = command.comparisonId() + ":" + source + ":" + side
            + ":" + evidence.revision().datasetRevisionId() + ":"
            + version.versionId() + ":" + version.artifactDigest();
        UUID slotId = UUID.nameUUIDFromBytes(
            ("push-evaluator-quality-slot-v1:" + natural)
                .getBytes(StandardCharsets.UTF_8)
        );
        String fingerprint = PushEvaluatorQualityPolicyService.sha256Text(
            "push-evaluator-quality-slot-request-v1:" + natural
        );
        String idempotency = PushEvaluatorQualityPolicyService.sha256Text(
            "push-evaluator-quality-slot-launch-v1:" + slotId
        );
        return database.sql("""
                INSERT INTO push_evaluator_quality_comparison_run_slots (
                    id, comparison_id, project_id, evaluator_code,
                    source_type, side, dataset_id, dataset_revision_id,
                    profile_publication_id,
                    evaluator_version_id, evaluator_version_number,
                    artifact_digest, request_fingerprint,
                    idempotency_key_hash, status, fencing_token,
                    aggregate_revision, attempt, created_at, updated_at
                ) VALUES (
                    :id, :comparisonId, :projectId, :evaluatorCode,
                    :sourceType, :side, :datasetId, :datasetRevisionId,
                    :profilePublicationId,
                    :evaluatorVersionId, :evaluatorVersionNumber,
                    :artifactDigest, :requestFingerprint,
                    :idempotencyKeyHash, 'RESERVED', 0, 1, 1, :now, :now
                )
                """)
            .bind("id", slotId)
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.preflight().projectId())
            .bind("evaluatorCode", command.preflight().evaluatorCode())
            .bind("sourceType", source)
            .bind("side", side)
            .bind("datasetId", evidence.revision().datasetId())
            .bind("datasetRevisionId", evidence.revision().datasetRevisionId())
            .bind("profilePublicationId", command.preflight().profilePublicationId())
            .bind("evaluatorVersionId", version.versionId())
            .bind("evaluatorVersionNumber", version.versionNumber())
            .bind("artifactDigest", version.artifactDigest())
            .bind("requestFingerprint", fingerprint)
            .bind("idempotencyKeyHash", idempotency)
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertReceipt(CreateComparison command) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, 'COMPARISON_CREATE',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    :responseJson, :correlationId, :now
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.preflight().projectId())
            .bind("actorId", command.preflight().actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestHash())
            .bind("resourceId", command.comparisonId())
            .bind("responseJson", Json.of(write(java.util.Map.of(
                "comparisonId", command.comparisonId(),
                "status", "RUN_SLOTS_RESERVED"
            ))))
            .bind("correlationId", command.correlationId())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<StoredComparison> findComparison(UUID id) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_comparisons
                 WHERE id = :id
                """.formatted(COMPARISON_COLUMNS))
            .bind("id", id)
            .map((row, ignored) -> comparison(row))
            .one();
    }

    private StoredComparison comparison(Row row) {
        UUID baselineId = row.get("baseline_version_id", UUID.class);
        EvaluatorVersionRef baseline = baselineId == null ? null
            : new EvaluatorVersionRef(
                baselineId,
                required(row, "baseline_version_number", Integer.class),
                required(row, "baseline_artifact_digest", String.class),
                "baseline-author-hidden"
            );
        return new StoredComparison(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            ComparisonType.valueOf(required(row, "comparison_type", String.class)),
            ComparisonPurpose.valueOf(required(row, "purpose", String.class)),
            ComparisonStatus.valueOf(required(row, "status", String.class)),
            baseline,
            new EvaluatorVersionRef(
                required(row, "candidate_version_id", UUID.class),
                required(row, "candidate_version_number", Integer.class),
                required(row, "candidate_artifact_digest", String.class),
                required(row, "candidate_author_id", String.class)
            ),
            required(row, "policy_version_id", UUID.class),
            required(row, "request_fingerprint", String.class),
            row.get("content_hash", String.class),
            row.get("metric_snapshot_hash", String.class),
            row.get("recommendation", String.class),
            nullableJson(row, "recommendation_reasons"),
            required(row, "baseline_head_revision_at_creation", Long.class),
            required(row, "aggregate_revision", Long.class),
            row.get("failure_code", String.class),
            required(row, "created_by", String.class),
            instant(row, "created_at"),
            instant(row, "updated_at"),
            nullableInstant(row, "ready_at")
        );
    }

    private EvaluatorVersionRef version(Row row) {
        return new EvaluatorVersionRef(
            required(row, "id", UUID.class),
            required(row, "version_number", Integer.class),
            required(row, "content_digest", String.class),
            required(row, "created_by", String.class)
        );
    }

    private ResolvedPreflight readPreflight(Row row) {
        try {
            return mapper.readValue(
                required(row, "resolved_json", Json.class).asString(),
                ResolvedPreflight.class
            );
        } catch (Exception failure) {
            throw new IllegalStateException(
                "Stored evaluator quality preflight is invalid",
                failure
            );
        }
    }

    private com.fasterxml.jackson.databind.JsonNode nullableJson(
        Row row,
        String column
    ) {
        Json value = row.get(column, Json.class);
        return value == null ? null : json.read(value, column);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalArgumentException("Cannot encode comparison JSON", failure);
        }
    }

    private static GenericExecuteSpec bindNullable(
        GenericExecuteSpec sql,
        String name,
        Object value
    ) {
        if (value != null) return sql.bind(name, value);
        return switch (name) {
            case "baselineVersionId" -> sql.bindNull(name, UUID.class);
            case "baselineVersionNumber" -> sql.bindNull(name, Integer.class);
            default -> sql.bindNull(name, String.class);
        };
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
