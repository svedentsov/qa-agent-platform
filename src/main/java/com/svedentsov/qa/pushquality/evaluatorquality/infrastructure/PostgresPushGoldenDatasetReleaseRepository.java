package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiExecution;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenSourceIntentFidelityService;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

/** PostgreSQL implementation of one-dataset-at-a-time Golden publication. */
@Repository
public class PostgresPushGoldenDatasetReleaseRepository
    implements PushGoldenDatasetReleasePort {

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenDatasetReleaseRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        ObjectMapper requiredMapper = Objects.requireNonNull(mapper, "mapper");
        this.json = new PushR2dbcJsonCodec(requiredMapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<ReleaseContext> findContext(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT golden.id, golden.program_id, golden.project_id,
                       golden.evaluator_code,
                       golden.anchor_evaluator_version_id,
                       golden.anchor_evaluator_version_number,
                       golden.status, golden.aggregate_revision,
                       golden.labeled_count, golden.registry_hash,
                       golden.source_manifest_hash, golden.readiness_hash,
                       golden.contamination_status,
                       attestation.id AS attestation_id,
                       attestation.evidence_hash AS attestation_hash,
                       golden.oracle_contract_hash,
                       golden.compatibility_policy_hash,
                       candidate.id AS candidate_id,
                       candidate.dataset_id, candidate.revision_id,
                       candidate.revision_content_hash,
                       candidate.oracle_manifest_hash,
                       candidate.release_hash,
                       golden.published_at, golden.authority_model,
                       golden.authority_manifest_hash,
                       CASE WHEN candidate.id IS NOT NULL THEN candidate.assurance_model
                            WHEN golden.authority_model = 'AI_OPERATED' THEN 'INDEPENDENT_CONTROL'
                            WHEN golden.authority_model = 'HUMAN_INDEPENDENT' THEN 'HUMAN_REVIEW'
                            ELSE NULL END AS assurance_model,
                       candidate.release_execution_receipt_id
                  FROM push_quality_golden_datasets golden
             LEFT JOIN push_quality_golden_dataset_attestations attestation
                    ON attestation.id = golden.latest_attestation_id
                   AND attestation.golden_dataset_id = golden.id
                   AND attestation.project_id = golden.project_id
                   AND attestation.evaluator_code = golden.evaluator_code
             LEFT JOIN push_quality_golden_dataset_release_candidates candidate
                    ON candidate.golden_dataset_id = golden.id
                   AND candidate.project_id = golden.project_id
                   AND candidate.evaluator_code = golden.evaluator_code
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new ReleaseContext(
                required(row, "id", UUID.class),
                required(row, "program_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "anchor_evaluator_version_id", UUID.class),
                number(row, "anchor_evaluator_version_number"),
                required(row, "status", String.class),
                required(row, "aggregate_revision", Long.class),
                number(row, "labeled_count"),
                row.get("registry_hash", String.class),
                row.get("source_manifest_hash", String.class),
                row.get("readiness_hash", String.class),
                required(row, "contamination_status", String.class),
                row.get("attestation_id", UUID.class),
                row.get("attestation_hash", String.class),
                required(row, "oracle_contract_hash", String.class),
                required(row, "compatibility_policy_hash", String.class),
                row.get("candidate_id", UUID.class),
                row.get("dataset_id", UUID.class),
                row.get("revision_id", UUID.class),
                row.get("revision_content_hash", String.class),
                row.get("oracle_manifest_hash", String.class),
                row.get("release_hash", String.class),
                nullableInstant(row, "published_at"),
                required(row, "authority_model", String.class),
                row.get("authority_manifest_hash", String.class),
                required(row, "assurance_model", String.class),
                row.get("release_execution_receipt_id", UUID.class)
            )).one();
    }

    @Override
    public Flux<ReleaseSource> listReleaseSources(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT source.id,
                       row_number() OVER (
                           ORDER BY wave.wave_number, unit.ordinal, unit.id
                       )::INTEGER AS release_ordinal,
                       source.source_key,
                       source.artifact_locator,
                       source.content_sha256, source.normalized_sha256,
                       unit.slice_codes, oracle.oracle_snapshot,
                       oracle.oracle_hash, oracle.final_label
                  FROM push_quality_golden_dataset_oracles oracle
                  JOIN push_quality_golden_dataset_annotation_units unit
                    ON unit.id = oracle.unit_id
                   AND unit.wave_id = oracle.wave_id
                   AND unit.golden_dataset_id = oracle.golden_dataset_id
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = unit.wave_id
                   AND wave.golden_dataset_id = unit.golden_dataset_id
                  JOIN push_quality_golden_dataset_source_items source
                    ON source.id = unit.source_item_id
                   AND source.golden_dataset_id = unit.golden_dataset_id
                   AND source.project_id = unit.project_id
                 WHERE oracle.project_id = :projectId
                   AND oracle.golden_dataset_id = :goldenDatasetId
                   AND unit.assignment_state = 'ADJUDICATED'
                 ORDER BY release_ordinal
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> new ReleaseSource(
                required(row, "id", UUID.class),
                number(row, "release_ordinal"),
                required(row, "source_key", String.class),
                required(row, "artifact_locator", String.class),
                required(row, "content_sha256", String.class),
                required(row, "normalized_sha256", String.class),
                json.read(row.get("slice_codes"), "slice_codes"),
                json.read(row.get("oracle_snapshot"), "oracle_snapshot"),
                required(row, "oracle_hash", String.class),
                required(row, "final_label", String.class)
            )).all();
    }

    @Override
    public Mono<ReleaseCandidate> materialize(MaterializeRelease command) {
        Objects.requireNonNull(command, "command");
        return transactions.transactional(Mono.defer(() ->
            requireSourceIntentFidelity(command)
                .then(lock(command.goldenDatasetId(), 76941))
                .then(findCandidateByDataset(
                    command.projectId(), command.goldenDatasetId(), false
                ).map(Optional::of).defaultIfEmpty(Optional.empty()))
                .flatMap(existing -> existing.isPresent()
                    ? replayCandidate(command, existing.get())
                    : materializeOnce(command))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            error -> conflict(
                releaseConstraintCode(error), error
            )
        );
    }

    private Mono<Void> requireSourceIntentFidelity(MaterializeRelease command) {
        return database.sql("""
                SELECT public.push_quality_golden_source_intent_fidelity_passes_v870(
                    golden.project_id, golden.program_id, golden.id, NULL::uuid
                ) AS passed
                  FROM push_quality_golden_datasets golden
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                """)
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("passed", Boolean.class)
            ))
            .one()
            .filter(Boolean.TRUE::equals)
            .switchIfEmpty(Mono.error(PushGoldenSourceIntentFidelityService.notReached()))
            .then();
    }

    private Mono<ReleaseCandidate> replayCandidate(
        MaterializeRelease command,
        ReleaseCandidate existing
    ) {
        return database.sql("""
                SELECT request_fingerprint
                  FROM push_quality_golden_dataset_release_candidates
                 WHERE id = :candidateId
                   AND golden_dataset_id = :goldenDatasetId
                """)
            .bind("candidateId", existing.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .map((row, ignored) -> required(
                row, "request_fingerprint", String.class
            )).one()
            .flatMap(fingerprint -> existing.candidateId().equals(
                    command.candidateId()
                ) && fingerprint.equals(command.requestFingerprint())
                ? Mono.just(existing.replayed())
                : Mono.error(conflict(
                    "GOLDEN_DATASET_RELEASE_IDEMPOTENCY_CONFLICT", null
                )));
    }

    private Mono<ReleaseCandidate> materializeOnce(
        MaterializeRelease command
    ) {
        return lockMaterialization(command)
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_DATASET_RELEASE_NOT_READY_OR_STALE", null
            )))
            .then(insertDataset(command))
            .thenMany(Flux.fromIterable(command.sources())
                .concatMap(source -> insertDatasetItem(command, source)))
            .then(computeRevisionHash(command))
            .flatMap(contentHash -> insertRevision(command, contentHash)
                .thenMany(Flux.fromIterable(command.sources())
                    .concatMap(source -> insertRevisionItem(command, source)))
                .then(materializeCandidate(command, contentHash))
                .then(insertRevisionCleanProjection(command))
                .then(insertMaterializationEvent(command))
                .then(touchDataset(command))
                .then(findCandidateByDataset(
                    command.projectId(), command.goldenDatasetId(), false
                )));
    }

    private Mono<Void> materializeCandidate(
        MaterializeRelease command,
        String contentHash
    ) {
        if (!"AI_OPERATED".equals(command.authorityModel())) {
            return insertCandidate(command, contentHash);
        }
        return computeAiReleaseHash(command, contentHash)
            .flatMap(releaseHash -> insertMaterializationReceipt(
                    command, releaseHash
                )
                .then(insertAiCandidate(command, contentHash, releaseHash)));
    }

    private Mono<Long> lockMaterialization(MaterializeRelease command) {
        if ("AI_OPERATED".equals(command.authorityModel())) {
            return lockAiMaterialization(command);
        }
        return database.sql("""
                SELECT golden.aggregate_revision
                  FROM push_quality_golden_datasets golden
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = golden.id
                   AND curator.project_id = golden.project_id
                   AND curator.evaluator_code = golden.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                  JOIN project_memberships membership
                    ON membership.id = curator.membership_id
                   AND membership.project_id = curator.project_id
                   AND membership.user_id = curator.participant_user_id
                   AND membership.revoked_at IS NULL
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                   AND golden.status = 'READY_TO_PUBLISH'
                   AND golden.aggregate_revision = :expectedRevision
                   AND golden.contamination_status = 'CLEAN'
                   AND golden.readiness_hash IS NOT NULL
                   AND golden.source_manifest_hash IS NOT NULL
                   AND golden.labeled_count = :itemCount
                   AND public.push_quality_golden_source_intent_fidelity_passes_v870(
                       golden.project_id, golden.program_id, golden.id, NULL::uuid
                   )
                   AND push_quality_golden_curator_allowed_v761(
                       :actorUserId, golden.project_id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_dataset_release_candidates value
                        WHERE value.golden_dataset_id = golden.id
                   )
                 FOR UPDATE OF golden
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .bind("itemCount", command.sources().size())
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            )).one();
    }

    private Mono<Long> lockAiMaterialization(MaterializeRelease command) {
        PushGoldenAiExecution execution = Objects.requireNonNull(
            command.aiExecution(), "aiExecution"
        );
        return database.sql("""
                SELECT golden.aggregate_revision
                  FROM push_quality_golden_datasets golden
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = golden.id
                   AND curator.project_id = golden.project_id
                   AND curator.evaluator_code = golden.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.principal_type = 'AI_AGENT'
                   AND curator.ai_principal_grant_id = :principalGrantId
                   AND curator.revoked_at IS NULL
                  JOIN push_quality_golden_ai_principal_grants grant_row
                    ON grant_row.id = curator.ai_principal_grant_id
                   AND grant_row.project_id = curator.project_id
                   AND grant_row.principal_user_id =
                       curator.participant_user_id
                   AND grant_row.workflow_role = curator.participant_role
                   AND grant_row.revoked_at IS NULL
                  JOIN iam_users principal
                    ON principal.id = grant_row.principal_user_id
                   AND principal.account_type = 'SERVICE'
                   AND principal.identity_source = 'SERVICE'
                   AND principal.status = 'ACTIVE'
                   AND NOT principal.interactive_login_allowed
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                   AND golden.authority_model = 'AI_OPERATED'
                   AND golden.authority_manifest_hash =
                       :authorityManifestHash
                   AND golden.status = 'READY_TO_PUBLISH'
                   AND golden.aggregate_revision = :expectedRevision
                   AND golden.contamination_status = 'CLEAN'
                   AND golden.readiness_hash IS NOT NULL
                   AND golden.source_manifest_hash IS NOT NULL
                   AND golden.labeled_count = :itemCount
                   AND public.push_quality_golden_source_intent_fidelity_passes_v870(
                       golden.project_id, golden.program_id, golden.id, NULL::uuid
                   )
                   AND push_quality_golden_curator_allowed_v761(
                       :actorUserId, golden.project_id
                   )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_dataset_release_candidates value
                        WHERE value.golden_dataset_id = golden.id
                   )
                 FOR UPDATE OF golden
                """)
            .bind("principalGrantId", execution.principalGrantId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("authorityManifestHash", command.authorityManifestHash())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .bind("itemCount", command.sources().size())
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
                )
                SELECT :datasetId, golden.project_id,
                       concat('Golden ', golden.evaluator_code, ' ',
                              left(golden.id::TEXT, 8)),
                       concat('Independent HELD_OUT release for ',
                              golden.evaluator_code, ' anchored at ',
                              golden.anchor_evaluator_version_id::TEXT),
                       'HELD_OUT', 'ACTIVE', 1, :actorId, :occurredAt,
                       :actorId, :occurredAt
                  FROM push_quality_golden_datasets golden
                 WHERE golden.id = :goldenDatasetId
                   AND golden.project_id = :projectId
                """)
            .bind("datasetId", command.datasetId())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated(),
            "Golden dataset release target was not inserted");
    }

    private Mono<Void> insertDatasetItem(
        MaterializeRelease command,
        MaterializedSource source
    ) {
        return evaluatorCode(command.goldenDatasetId()).flatMap(code -> {
            String decision = runtimeDecision(source.finalLabel());
            DatabaseClient.GenericExecuteSpec statement = database.sql("""
                    INSERT INTO push_quality_dataset_items (
                        id, project_id, dataset_id, item_name,
                        push_title, push_body, user_id,
                        insight_title, insight_description, subject_group_key,
                        locale, platform, campaign_type, overall_verdict,
                        evaluator_expectations, label_status, lifecycle,
                        revision, created_by, created_at,
                        updated_by, updated_at
                    ) VALUES (
                        :itemId, :projectId, :datasetId,
                        concat('Golden ', :evaluatorCode, ' ',
                               :ordinal::TEXT),
                        :title, :description, :inputId,
                        :insightTitle, :insightDescription, :subjectGroupKey,
                        'und', 'PUSH', 'GOLDEN_HELD_OUT', :overallVerdict,
                        jsonb_build_object(
                            :evaluatorCode, jsonb_build_object(
                                'decision', :overallVerdict,
                                'minimumScore', NULL,
                                'maximumScore', NULL,
                                'findingCodes', '[]'::JSONB
                            )
                        ),
                        'ADJUDICATED', 'ACTIVE', 1,
                        :actorId, :occurredAt, :actorId, :occurredAt
                    )
                    """)
                .bind("itemId", source.id())
                .bind("projectId", command.projectId())
                .bind("datasetId", command.datasetId())
                .bind("evaluatorCode", code)
                .bind("ordinal", source.ordinal())
                .bind("title", source.content().title())
                .bind("description", source.content().description())
                .bind("inputId", source.id().toString())
                .bind("subjectGroupKey", source.id().toString())
                .bind("overallVerdict", decision)
                .bind("actorId", command.actorId())
                .bind("occurredAt", at(command.occurredAt()));
            if (source.content().insightTitle() == null) {
                statement = statement
                    .bindNull("insightTitle", String.class)
                    .bindNull("insightDescription", String.class);
            } else {
                statement = statement
                    .bind("insightTitle", source.content().insightTitle())
                    .bind("insightDescription",
                        source.content().insightDescription());
            }
            return exact(
                statement.fetch().rowsUpdated(),
                "Golden dataset release item was not inserted"
            );
        });
    }

    private Mono<String> evaluatorCode(UUID goldenDatasetId) {
        return database.sql("""
                SELECT evaluator_code
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> required(
                row, "evaluator_code", String.class
            )).one();
    }

    private Mono<String> computeRevisionHash(MaterializeRelease command) {
        return database.sql("""
                WITH rows AS (
                    SELECT row_number() OVER (
                               ORDER BY wave.wave_number,
                                        unit.ordinal, unit.id
                           )::INTEGER AS ordinal,
                           source.id, source.content_sha256,
                           source.normalized_sha256, source.slice_codes,
                           oracle.oracle_hash
                      FROM push_quality_golden_dataset_oracles oracle
                      JOIN push_quality_golden_dataset_annotation_units unit
                        ON unit.id = oracle.unit_id
                       AND unit.golden_dataset_id = oracle.golden_dataset_id
                      JOIN push_quality_golden_dataset_waves wave
                        ON wave.id = unit.wave_id
                       AND wave.golden_dataset_id = unit.golden_dataset_id
                      JOIN push_quality_golden_dataset_source_items source
                        ON source.id = unit.source_item_id
                       AND source.golden_dataset_id = unit.golden_dataset_id
                     WHERE oracle.golden_dataset_id = :goldenDatasetId
                       AND oracle.project_id = :projectId
                ), snapshot AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-dataset-revision-content-v1',
                        'goldenDatasetId', :goldenDatasetId::TEXT,
                        'projectId', :projectId::TEXT,
                        'datasetId', :datasetId::TEXT,
                        'revisionId', :revisionId::TEXT,
                        'items', jsonb_agg(jsonb_build_object(
                            'id', id,
                            'ordinal', ordinal,
                            'contentSha256', content_sha256,
                            'normalizedSha256', normalized_sha256,
                            'sliceCodes', slice_codes,
                            'oracleHash', oracle_hash
                        ) ORDER BY ordinal)
                    ) AS value
                      FROM rows
                )
                SELECT encode(digest(convert_to(
                           value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex') AS content_hash
                  FROM snapshot
                 WHERE jsonb_array_length(value -> 'items') = :itemCount
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("itemCount", command.sources().size())
            .map((row, ignored) -> required(
                row, "content_hash", String.class
            )).one()
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_DATASET_RELEASE_CONTENT_INCOMPLETE", null
            )));
    }

    private Mono<Void> insertRevision(
        MaterializeRelease command,
        String contentHash
    ) {
        return exact(database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    created_by, created_at
                ) VALUES (
                    :revisionId, :projectId, :datasetId, 1, 1,
                    'HELD_OUT', :itemCount, :contentHash,
                    :actorId, :occurredAt
                )
                """)
            .bind("revisionId", command.revisionId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("itemCount", command.sources().size())
            .bind("contentHash", contentHash)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden dataset release revision was not inserted");
    }

    private Mono<Void> insertRevisionItem(
        MaterializeRelease command,
        MaterializedSource source
    ) {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("title", source.content().title());
        input.put("body", source.content().description());
        input.put("locale", "und");
        input.put("platform", "PUSH");
        input.put("campaignType", "GOLDEN_HELD_OUT");
        input.put("id", source.id().toString());
        input.put("insightTitle", source.content().insightTitle());
        input.put("insightDescription", source.content().insightDescription());
        input.put("subjectGroupKey", source.id().toString());
        input.put("sourceRunId", null);
        input.put("artifactLocator", null);
        return evaluatorCode(command.goldenDatasetId()).flatMap(code -> {
            String decision = runtimeDecision(source.finalLabel());
            return exact(database.sql("""
                    INSERT INTO push_quality_dataset_revision_items (
                        revision_id, item_id, ordinal, item_revision,
                        item_name, input_snapshot, oracle_snapshot,
                        label_status, project_id, dataset_id
                    ) VALUES (
                        :revisionId, :itemId, :ordinal, 1,
                        concat('Golden ', :evaluatorCode, ' ',
                               :ordinal::TEXT),
                        CAST(:input AS JSONB),
                        jsonb_build_object(
                            'overallVerdict', :overallVerdict,
                            'evaluatorExpectations', jsonb_build_object(
                                :evaluatorCode, jsonb_build_object(
                                    'decision', :overallVerdict,
                                    'minimumScore', NULL,
                                    'maximumScore', NULL,
                                    'findingCodes', '[]'::JSONB
                                )
                            )
                        ),
                        'ADJUDICATED', :projectId, :datasetId
                    )
                    """)
                .bind("revisionId", command.revisionId())
                .bind("itemId", source.id())
                .bind("ordinal", source.ordinal())
                .bind("evaluatorCode", code)
                .bind("input", json.write(
                    input, "goldenDatasetReleaseInput"
                ))
                .bind("overallVerdict", decision)
                .bind("projectId", command.projectId())
                .bind("datasetId", command.datasetId())
                .fetch().rowsUpdated(),
                "Golden dataset revision item was not inserted");
        });
    }

    private static String runtimeDecision(String finalLabel) {
        return switch (finalLabel) {
            case "PASS" -> "PASS";
            case "FAIL" -> "BLOCK";
            default -> throw new IllegalArgumentException(
                "Unsupported Golden final label: " + finalLabel
            );
        };
    }

    private Mono<Void> insertCandidate(
        MaterializeRelease command,
        String contentHash
    ) {
        return exact(database.sql("""
                WITH golden AS MATERIALIZED (
                    SELECT value.*, attestation.evidence_hash
                      FROM push_quality_golden_datasets value
                      JOIN push_quality_golden_dataset_attestations attestation
                        ON attestation.id = value.latest_attestation_id
                       AND attestation.golden_dataset_id = value.id
                     WHERE value.id = :goldenDatasetId
                       AND value.project_id = :projectId
                ), oracle_manifest AS MATERIALIZED (
                    SELECT push_quality_golden_ds_oracle_manifest_v769(
                               :goldenDatasetId
                           ) AS value
                ), prepared AS (
                    SELECT golden.*,
                           encode(digest(convert_to(
                               oracle_manifest.value::TEXT, 'UTF8'
                           ), 'sha256'), 'hex') AS oracle_manifest_hash,
                           jsonb_build_object(
                               'schemaVersion',
                                   'push-quality-golden-dataset-release-v1',
                               'goldenDatasetId', golden.id::TEXT,
                               'programId', golden.program_id::TEXT,
                               'projectId', golden.project_id::TEXT,
                               'evaluatorCode', golden.evaluator_code,
                               'anchorEvaluatorVersionId',
                                   golden.anchor_evaluator_version_id::TEXT,
                               'anchorEvaluatorVersionNumber',
                                   golden.anchor_evaluator_version_number,
                               'datasetId', :datasetId::TEXT,
                               'revisionId', :revisionId::TEXT,
                               'itemCount', :itemCount,
                               'revisionContentHash', :contentHash,
                               'registryHash', golden.registry_hash,
                               'sourceManifestHash',
                                   golden.source_manifest_hash,
                               'readinessHash', golden.readiness_hash,
                               'attestationHash',
                                   golden.evidence_hash,
                               'oracleContractHash',
                                   golden.oracle_contract_hash,
                               'compatibilityPolicyHash',
                                   golden.compatibility_policy_hash,
                               'oracleManifestHash', encode(digest(convert_to(
                                   oracle_manifest.value::TEXT, 'UTF8'
                               ), 'sha256'), 'hex'),
                               'systemRecommendation', 'READY_TO_PUBLISH'
                           ) AS snapshot
                      FROM golden
                      CROSS JOIN oracle_manifest
                )
                INSERT INTO push_quality_golden_dataset_release_candidates (
                    id, golden_dataset_id, project_id, evaluator_code,
                    anchor_evaluator_version_id, dataset_id, revision_id,
                    system_recommendation, item_count,
                    revision_content_hash, oracle_manifest_hash,
                    release_snapshot, release_hash,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_by_user_id,
                    correlation_id, created_at
                )
                SELECT :candidateId, id, project_id, evaluator_code,
                       anchor_evaluator_version_id, :datasetId, :revisionId,
                       'READY_TO_PUBLISH', :itemCount, :contentHash,
                       oracle_manifest_hash, snapshot,
                       encode(digest(convert_to(
                           snapshot::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       :requestFingerprint, :idempotencyKeyHash,
                       :actorId, :actorUserId, :correlationId, :occurredAt
                  FROM prepared
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("itemCount", command.sources().size())
            .bind("contentHash", contentHash)
            .bind("candidateId", command.candidateId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("actorUserId", command.actorUserId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden dataset release candidate was not inserted");
    }

    private Mono<String> computeAiReleaseHash(
        MaterializeRelease command,
        String contentHash
    ) {
        return database.sql("""
                WITH golden AS MATERIALIZED (
                    SELECT value.*, attestation.evidence_hash
                      FROM push_quality_golden_datasets value
                      JOIN push_quality_golden_dataset_attestations attestation
                        ON attestation.id = value.latest_attestation_id
                       AND attestation.golden_dataset_id = value.id
                     WHERE value.id = :goldenDatasetId
                       AND value.project_id = :projectId
                       AND value.authority_model = 'AI_OPERATED'
                       AND value.authority_manifest_hash =
                           :authorityManifestHash
                ), oracle_manifest AS MATERIALIZED (
                    SELECT push_quality_golden_ds_oracle_manifest_v769(
                               :goldenDatasetId
                           ) AS value
                ), prepared AS (
                    SELECT jsonb_build_object(
                               'schemaVersion',
                                   'push-quality-golden-dataset-release-v2',
                               'goldenDatasetId', golden.id::TEXT,
                               'programId', golden.program_id::TEXT,
                               'projectId', golden.project_id::TEXT,
                               'evaluatorCode', golden.evaluator_code,
                               'anchorEvaluatorVersionId',
                                   golden.anchor_evaluator_version_id::TEXT,
                               'anchorEvaluatorVersionNumber',
                                   golden.anchor_evaluator_version_number,
                               'datasetId', :datasetId::TEXT,
                               'revisionId', :revisionId::TEXT,
                               'itemCount', :itemCount,
                               'revisionContentHash', :contentHash,
                               'registryHash', golden.registry_hash,
                               'sourceManifestHash',
                                   golden.source_manifest_hash,
                               'readinessHash', golden.readiness_hash,
                               'attestationHash', golden.evidence_hash,
                               'oracleContractHash',
                                   golden.oracle_contract_hash,
                               'compatibilityPolicyHash',
                                   golden.compatibility_policy_hash,
                               'oracleManifestHash', encode(digest(convert_to(
                                   oracle_manifest.value::TEXT, 'UTF8'
                               ), 'sha256'), 'hex'),
                               'systemRecommendation', 'READY_TO_PUBLISH',
                               'authorityModel', golden.authority_model,
                               'authorityManifestHash',
                                   golden.authority_manifest_hash,
                               'assuranceModel', 'INDEPENDENT_CONTROL',
                               'releaseExecutionReceiptId',
                                   :releaseExecutionReceiptId::TEXT
                           ) AS snapshot
                      FROM golden
                      CROSS JOIN oracle_manifest
                )
                SELECT encode(digest(convert_to(
                           snapshot::TEXT, 'UTF8'
                       ), 'sha256'), 'hex') AS release_hash
                  FROM prepared
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("authorityManifestHash", command.authorityManifestHash())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("itemCount", command.sources().size())
            .bind("contentHash", contentHash)
            .bind("releaseExecutionReceiptId",
                command.releaseExecutionReceiptId())
            .map((row, ignored) -> required(
                row, "release_hash", String.class
            )).one();
    }

    private Mono<Void> insertMaterializationReceipt(
        MaterializeRelease command,
        String releaseHash
    ) {
        PushGoldenAiExecution execution = Objects.requireNonNull(
            command.aiExecution(), "aiExecution"
        );
        return database.sql("""
                SELECT push_quality_golden_record_ai_execution_v771(
                    :receiptId, :goldenDatasetId, :projectId,
                    :evaluatorCode, :principalGrantId,
                    'MATERIALIZE_RELEASE', :candidateId,
                    :inputHash, :releaseHash, :traceId,
                    :attestationStrength, :actorUserId,
                    :requestFingerprint, :idempotencyKeyHash,
                    :occurredAt
                ) AS receipt_id
                """)
            .bind("receiptId", command.releaseExecutionReceiptId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("principalGrantId", execution.principalGrantId())
            .bind("candidateId", command.candidateId())
            .bind("inputHash", execution.inputHash())
            .bind("releaseHash", releaseHash)
            .bind("traceId", execution.traceId())
            .bind("attestationStrength", execution.attestationStrength())
            .bind("actorUserId", command.actorUserId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("occurredAt", at(command.occurredAt()))
            .map((row, ignored) -> required(
                row, "receipt_id", UUID.class
            )).one()
            .filter(command.releaseExecutionReceiptId()::equals)
            .switchIfEmpty(Mono.error(conflict(
                "GOLDEN_DATASET_AI_RELEASE_RECEIPT_CONFLICT", null
            )))
            .then();
    }

    private Mono<Void> insertAiCandidate(
        MaterializeRelease command,
        String contentHash,
        String releaseHash
    ) {
        return exact(database.sql("""
                WITH golden AS MATERIALIZED (
                    SELECT value.*, attestation.evidence_hash
                      FROM push_quality_golden_datasets value
                      JOIN push_quality_golden_dataset_attestations attestation
                        ON attestation.id = value.latest_attestation_id
                       AND attestation.golden_dataset_id = value.id
                     WHERE value.id = :goldenDatasetId
                       AND value.project_id = :projectId
                       AND value.authority_model = 'AI_OPERATED'
                       AND value.authority_manifest_hash =
                           :authorityManifestHash
                ), oracle_manifest AS MATERIALIZED (
                    SELECT push_quality_golden_ds_oracle_manifest_v769(
                               :goldenDatasetId
                           ) AS value
                ), prepared AS (
                    SELECT golden.*,
                           encode(digest(convert_to(
                               oracle_manifest.value::TEXT, 'UTF8'
                           ), 'sha256'), 'hex') AS oracle_manifest_hash,
                           jsonb_build_object(
                               'schemaVersion',
                                   'push-quality-golden-dataset-release-v2',
                               'goldenDatasetId', golden.id::TEXT,
                               'programId', golden.program_id::TEXT,
                               'projectId', golden.project_id::TEXT,
                               'evaluatorCode', golden.evaluator_code,
                               'anchorEvaluatorVersionId',
                                   golden.anchor_evaluator_version_id::TEXT,
                               'anchorEvaluatorVersionNumber',
                                   golden.anchor_evaluator_version_number,
                               'datasetId', :datasetId::TEXT,
                               'revisionId', :revisionId::TEXT,
                               'itemCount', :itemCount,
                               'revisionContentHash', :contentHash,
                               'registryHash', golden.registry_hash,
                               'sourceManifestHash',
                                   golden.source_manifest_hash,
                               'readinessHash', golden.readiness_hash,
                               'attestationHash', golden.evidence_hash,
                               'oracleContractHash',
                                   golden.oracle_contract_hash,
                               'compatibilityPolicyHash',
                                   golden.compatibility_policy_hash,
                               'oracleManifestHash', encode(digest(convert_to(
                                   oracle_manifest.value::TEXT, 'UTF8'
                               ), 'sha256'), 'hex'),
                               'systemRecommendation', 'READY_TO_PUBLISH',
                               'authorityModel', golden.authority_model,
                               'authorityManifestHash',
                                   golden.authority_manifest_hash,
                               'assuranceModel', 'INDEPENDENT_CONTROL',
                               'releaseExecutionReceiptId',
                                   :releaseExecutionReceiptId::TEXT
                           ) AS snapshot
                      FROM golden
                      CROSS JOIN oracle_manifest
                ), sealed AS (
                    SELECT prepared.*, receipt.principal_user_id,
                           encode(digest(convert_to(
                               snapshot::TEXT, 'UTF8'
                           ), 'sha256'), 'hex') AS computed_release_hash
                      FROM prepared
                      JOIN push_quality_golden_ai_execution_receipts receipt
                        ON receipt.id = :releaseExecutionReceiptId
                       AND receipt.golden_dataset_id = prepared.id
                       AND receipt.project_id = prepared.project_id
                       AND receipt.evaluator_code = prepared.evaluator_code
                       AND receipt.workflow_role = 'CURATOR'
                       AND receipt.operation_type = 'MATERIALIZE_RELEASE'
                       AND receipt.subject_id = :candidateId
                       AND receipt.output_hash = :releaseHash
                )
                INSERT INTO push_quality_golden_dataset_release_candidates (
                    id, golden_dataset_id, project_id, evaluator_code,
                    anchor_evaluator_version_id, dataset_id, revision_id,
                    system_recommendation, item_count,
                    revision_content_hash, oracle_manifest_hash,
                    release_snapshot, release_hash,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_by_user_id,
                    correlation_id, created_at,
                    authority_model, authority_manifest_hash,
                    assurance_model, release_execution_receipt_id
                )
                SELECT :candidateId, id, project_id, evaluator_code,
                       anchor_evaluator_version_id, :datasetId, :revisionId,
                       'READY_TO_PUBLISH', :itemCount, :contentHash,
                       oracle_manifest_hash, snapshot,
                       computed_release_hash, :requestFingerprint,
                       :idempotencyKeyHash, principal_user_id::TEXT,
                       principal_user_id, :correlationId, :occurredAt,
                       'AI_OPERATED', authority_manifest_hash,
                       'INDEPENDENT_CONTROL', :releaseExecutionReceiptId
                  FROM sealed
                 WHERE computed_release_hash = :releaseHash
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("authorityManifestHash", command.authorityManifestHash())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("itemCount", command.sources().size())
            .bind("contentHash", contentHash)
            .bind("candidateId", command.candidateId())
            .bind("releaseExecutionReceiptId",
                command.releaseExecutionReceiptId())
            .bind("releaseHash", releaseHash)
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "AI Golden release candidate was not inserted");
    }

    private Mono<Void> insertRevisionCleanProjection(
        MaterializeRelease command
    ) {
        return exact(database.sql("""
                INSERT INTO
                    push_evaluator_quality_revision_contamination_events (
                        id, project_id, revision_id, event_sequence,
                        target_status, reason_code, rationale, actor_id,
                        request_hash, idempotency_key_hash, occurred_at
                    )
                SELECT :eventId, candidate.project_id,
                       candidate.revision_id, 1, 'CLEAN', NULL,
                       concat(
                           'Projected from independent per-evaluator CLEAN ',
                           'attestation ', attestation.evidence_hash, '.'
                       ),
                       :actorId, :requestHash,
                       encode(digest(convert_to(
                           'golden-clean-projection:' || candidate.id::TEXT,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       :occurredAt
                  FROM push_quality_golden_dataset_release_candidates candidate
                  JOIN push_quality_golden_datasets golden
                    ON golden.id = candidate.golden_dataset_id
                   AND golden.project_id = candidate.project_id
                   AND golden.evaluator_code = candidate.evaluator_code
                  JOIN push_quality_golden_dataset_attestations attestation
                    ON attestation.id = golden.latest_attestation_id
                   AND attestation.golden_dataset_id = golden.id
                   AND attestation.project_id = golden.project_id
                   AND attestation.evaluator_code = golden.evaluator_code
                   AND attestation.target_status = 'CLEAN'
                 WHERE candidate.id = :candidateId
                   AND candidate.golden_dataset_id = :goldenDatasetId
                   AND candidate.project_id = :projectId
                   AND golden.contamination_status = 'CLEAN'
                """)
            .bind("eventId", command.contaminationEventId())
            .bind("actorId", command.actorId())
            .bind("requestHash", command.requestFingerprint())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("candidateId", command.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated(),
            "Golden dataset revision CLEAN projection was not inserted");
    }

    private Mono<Void> insertMaterializationEvent(
        MaterializeRelease command
    ) {
        return exact(database.sql("""
                WITH candidate AS (
                    SELECT value.*, golden.program_id
                      FROM push_quality_golden_dataset_release_candidates value
                      JOIN push_quality_golden_datasets golden
                        ON golden.id = value.golden_dataset_id
                     WHERE value.id = :candidateId
                       AND value.golden_dataset_id = :goldenDatasetId
                ), snapshot AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-dataset-event-v1',
                        'eventType',
                            'GOLDEN_DATASET_RELEASE_MATERIALIZED',
                        'goldenDatasetId', golden_dataset_id::TEXT,
                        'programId', program_id::TEXT,
                        'evaluatorCode', evaluator_code,
                        'candidateId', id::TEXT,
                        'datasetId', dataset_id::TEXT,
                        'revisionId', revision_id::TEXT,
                        'itemCount', item_count,
                        'releaseHash', release_hash,
                        'requestFingerprint', :requestFingerprint
                    ) AS value
                      FROM candidate
                )
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status, to_status,
                    event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                )
                SELECT :eventId, candidate.golden_dataset_id,
                       candidate.project_id, candidate.evaluator_code,
                       :expectedRevision + 1,
                       'GOLDEN_DATASET_RELEASE_MATERIALIZED',
                       'READY_TO_PUBLISH', 'READY_TO_PUBLISH',
                       snapshot.value, encode(digest(convert_to(
                           snapshot.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'), :actorId,
                       :correlationId, :occurredAt
                  FROM candidate
                  CROSS JOIN snapshot
                """)
            .bind("candidateId", command.candidateId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("eventId", command.eventId())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated(),
            "Golden dataset release event was not inserted");
    }

    private Mono<Void> touchDataset(MaterializeRelease command) {
        return exact(database.sql("""
                UPDATE push_quality_golden_datasets
                   SET aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :occurredAt
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                   AND status = 'READY_TO_PUBLISH'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .fetch().rowsUpdated(),
            "Golden dataset release CAS failed");
    }

    private Mono<ReleaseCandidate> findCandidateByDataset(
        UUID projectId,
        UUID goldenDatasetId,
        boolean replay
    ) {
        return database.sql("""
                SELECT candidate.id, candidate.golden_dataset_id,
                       candidate.project_id, candidate.evaluator_code,
                       candidate.anchor_evaluator_version_id,
                       candidate.dataset_id, candidate.revision_id,
                       'MATERIALIZED' AS status,
                       candidate.item_count,
                       candidate.revision_content_hash,
                       candidate.oracle_manifest_hash,
                       candidate.release_hash,
                       golden.aggregate_revision, candidate.created_at,
                       candidate.authority_model,
                       candidate.authority_manifest_hash,
                       candidate.assurance_model,
                       candidate.release_execution_receipt_id
                  FROM push_quality_golden_dataset_release_candidates candidate
                  JOIN push_quality_golden_datasets golden
                    ON golden.id = candidate.golden_dataset_id
                   AND golden.project_id = candidate.project_id
                 WHERE candidate.golden_dataset_id = :goldenDatasetId
                   AND candidate.project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> candidate(row, replay)).one();
    }

    private Mono<Void> lock(UUID id, int namespace) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(
                    :namespace, hashtext(:identity)
                ) AS locked
                """)
            .bind("namespace", namespace)
            .bind("identity", id.toString())
            .fetch().rowsUpdated().then();
    }

    private static ReleaseCandidate candidate(Row row, boolean replay) {
        return new ReleaseCandidate(
            required(row, "id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "anchor_evaluator_version_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "revision_id", UUID.class),
            required(row, "status", String.class),
            number(row, "item_count"),
            required(row, "revision_content_hash", String.class),
            required(row, "oracle_manifest_hash", String.class),
            required(row, "release_hash", String.class),
            required(row, "aggregate_revision", Long.class),
            instant(row, "created_at"), replay,
            required(row, "authority_model", String.class),
            row.get("authority_manifest_hash", String.class),
            required(row, "assurance_model", String.class),
            row.get("release_execution_receipt_id", UUID.class)
        );
    }

    private static Mono<Void> exact(
        Mono<Long> rows,
        String message
    ) {
        return rows.flatMap(count -> count == 1
                ? Mono.<Void>empty()
                : Mono.error(new IllegalStateException(message)))
            .switchIfEmpty(Mono.empty());
    }

    /** A database rejection must identify its rule without putting SQL, rows or model values into progress/API errors. */
    private static String releaseConstraintCode(Throwable error) {
        for (Throwable cause=error;cause!=null;cause=cause.getCause()) {
            if (!(cause instanceof io.r2dbc.spi.R2dbcException)) continue;
            String message=cause.getMessage();
            if (message!=null && message.matches("GOLDEN_[A-Z0-9_]{2,150}")) return message;
            if (cause instanceof io.r2dbc.postgresql.api.PostgresqlException postgres) {
                var details=postgres.getErrorDetails();
                String constraint=details.getConstraintName().orElse(null);
                if (constraint!=null && constraint.matches("[a-z0-9_]{1,100}"))
                    return "GOLDEN_SQL_CONSTRAINT_"+constraint.toUpperCase(java.util.Locale.ROOT);
                // A trigger's structured location is safe metadata. Never expose detail,
                // query or message fields: they can contain complete dataset values.
                var location=java.util.regex.Pattern.compile("^PL/pgSQL function ([a-z0-9_]{1,100})\\(")
                    .matcher(details.getWhere().orElse(""));
                if (location.find()) return "GOLDEN_SQL_RULE_"+location.group(1).toUpperCase(java.util.Locale.ROOT);
            }
            if (message!=null) {
                var constraint=java.util.regex.Pattern.compile("^new row for relation \"[a-z0-9_]+\" violates check constraint \"([a-z0-9_]{1,100})\"$")
                    .matcher(message);
                if (constraint.matches()) return "GOLDEN_SQL_CONSTRAINT_"+constraint.group(1).toUpperCase(java.util.Locale.ROOT);
            }
        }
        return "GOLDEN_DATASET_RELEASE_CONSTRAINT_VIOLATION";
    }

    private static PushQualityFailure conflict(
        String code,
        Throwable cause
    ) {
        return cause == null
            ? new PushQualityFailure(CONFLICT, code)
            : new PushQualityFailure(CONFLICT, code, cause);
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

    private static <T> T required(
        Row row,
        String column,
        Class<T> type
    ) {
        return Objects.requireNonNull(
            row.get(column, type), column + " is required"
        );
    }
}
