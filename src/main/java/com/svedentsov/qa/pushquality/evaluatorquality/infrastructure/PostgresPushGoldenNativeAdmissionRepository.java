package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Settings;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceSettingsPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeSourceCandidatePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeSourceCandidatePort.PreparationResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeSourceCandidatePort.StageCandidate;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/** Participates in the caller's admission/bootstrap transaction. Payloads and requests never pass through this metadata projection. */
@Repository
public class PostgresPushGoldenNativeAdmissionRepository implements
    PushGoldenNativeAdmissionPort, PushGoldenNativeSourceCandidatePort {
    private final DatabaseClient database;
    public PostgresPushGoldenNativeAdmissionRepository(DatabaseClient database) { this.database=database; }

    @Override public Mono<Void> lockProgram(UUID project,UUID program) {
        return database.sql("SELECT pg_advisory_xact_lock(hashtextextended('native-golden-start:'||:project::TEXT||':'||:program::TEXT,0))")
            .bind("project",project).bind("program",program).fetch().rowsUpdated().then();
    }
    @Override public Mono<Admission> find(UUID project,UUID run) {
        return database.sql("SELECT * FROM push_quality_golden_native_admissions WHERE run_id=:run AND project_id=:project")
            .bind("run",run).bind("project",project).map((row,ignored)->admission(row)).one();
    }
    @Override public Flux<Target> targets(UUID project,UUID program) {
        return database.sql("""
                SELECT d.id,d.evaluator_code,d.aggregate_revision,d.source_manifest_hash,d.authority_manifest_hash,d.source_item_count,d.status,d.authority_model,
                    CASE WHEN prior.run_id IS NULL THEN w.id END AS ready_wave_id,
                    prior.run_id AS previous_run_id,prior.revision AS previous_dataset_revision,prior.failure_code AS preserved_failure_code
                FROM push_quality_golden_datasets d
                LEFT JOIN push_quality_golden_dataset_waves w ON w.golden_dataset_id=d.id AND w.project_id=d.project_id
                    AND w.wave_number=d.current_wave_number AND w.status='READY' AND d.status='READY_TO_PUBLISH'
                LEFT JOIN LATERAL (
                    SELECT p.run_id,p.revision,p.status,p.failure_code FROM push_quality_golden_pipeline_runs r
                    JOIN push_quality_golden_pipeline_run_datasets p ON p.run_id=r.id AND p.golden_dataset_id=d.id
                    WHERE r.project_id=d.project_id AND r.program_id=d.program_id
                        AND r.status IN ('FAILED','COMPLETED_WITH_REJECTIONS','CANCELLED') AND r.completed_at IS NOT NULL
                    ORDER BY r.started_at DESC,r.id DESC LIMIT 1
                ) prior ON prior.status='FAILED' AND prior.failure_code IS NOT NULL AND (
                    d.status IN ('LABELING','INSUFFICIENT_EVIDENCE')
                    OR (d.status='READY_TO_PUBLISH' AND w.id IS NULL AND prior.failure_code IN (
                        'GOLDEN_CONTROL_GENERATION_ATTEMPTS_EXHAUSTED',
                        'GOLDEN_CONTROL_RESPONSE_ATTEMPTS_EXHAUSTED',
                        'GOLDEN_INDEPENDENT_CONTROL_FAILED',
                        'GOLDEN_WORKING_INDEPENDENT_CONTROL_FAILED')))
                WHERE d.project_id=:project AND d.program_id=:program AND d.status<>'CANCELLED'
                ORDER BY d.evaluator_code,d.id
                """).bind("project",project).bind("program",program).map((row,ignored)-> {
                if (!"AI_OPERATED".equals(row.get("authority_model",String.class)) || row.get("source_manifest_hash",String.class)==null
                    || row.get("source_item_count",Integer.class)<1 || (!"CORPUS_FROZEN".equals(row.get("status",String.class))
                        && row.get("ready_wave_id",UUID.class)==null && row.get("previous_run_id",UUID.class)==null))
                    throw failure("GOLDEN_NATIVE_SOURCE_PREPARATION_REQUIRED");
                return new Target(row.get("id",UUID.class),row.get("evaluator_code",String.class),row.get("aggregate_revision",Long.class),
                    row.get("source_manifest_hash",String.class),row.get("authority_manifest_hash",String.class),row.get("source_item_count",Integer.class),checkpoint(row));
            }).all();
    }
    @Override public Flux<Role> roles(UUID project,UUID dataset) {
        return database.sql("""
                SELECT g.id,g.workflow_role,g.provider,g.model,g.instruction_hash,i.principal_grant_id AS instruction_grant
                FROM push_quality_golden_dataset_participants p
                JOIN push_quality_golden_ai_principal_grants g ON g.id=p.ai_principal_grant_id
                    AND g.project_id=p.project_id AND g.workflow_role=p.participant_role AND g.revoked_at IS NULL
                LEFT JOIN push_quality_golden_ai_role_instructions i ON i.principal_grant_id=g.id
                WHERE p.project_id=:project AND p.golden_dataset_id=:dataset AND p.revoked_at IS NULL ORDER BY g.workflow_role
                """).bind("project",project).bind("dataset",dataset).map((row,ignored)-> {
                if (row.get("instruction_grant",UUID.class)==null) throw failure("GOLDEN_NATIVE_ROLE_INSTRUCTION_MISSING");
                return new Role(row.get("id",UUID.class),row.get("workflow_role",String.class),row.get("provider",String.class),
                    row.get("model",String.class),row.get("instruction_hash",String.class));
            }).all();
    }
    @Override public Mono<FrozenTarget> frozenControlSettings(UUID project,UUID dataset) {
        return database.sql("""
            SELECT c.run_id FROM push_quality_golden_native_controls c
            JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id AND a.project_id=:project
            WHERE c.golden_dataset_id=:dataset ORDER BY c.attempt_number DESC,c.created_at DESC LIMIT 1
            """).bind("project",project).bind("dataset",dataset).map((row,meta)->row.get("run_id",UUID.class)).one()
            .flatMap(run->find(project,run).flatMap(admission->database.sql("""
                SELECT s.*,g.instruction_hash,o.settings_source,o.project_revision,o.evaluator_revision
                FROM push_quality_golden_inference_settings s
                JOIN push_quality_golden_ai_principal_grants g ON g.id=s.principal_grant_id
                JOIN push_quality_golden_native_setting_origins o ON o.run_id=s.run_id AND o.golden_dataset_id=s.golden_dataset_id AND o.role=s.role
                WHERE s.run_id=:run AND s.project_id=:project AND s.golden_dataset_id=:dataset ORDER BY s.role
                """).bind("run",run).bind("project",project).bind("dataset",dataset).map((row,meta)->{
                    var value=new Settings(row.get("provider",String.class),row.get("model",String.class),row.get("context_tokens",Integer.class),
                        row.get("maximum_output_tokens",Integer.class),row.get("temperature",java.math.BigDecimal.class),row.get("timeout_seconds",Integer.class));
                    if (!PushGoldenInferenceSettingsPort.fingerprint(value).equals(row.get("settings_hash",String.class)))
                        throw failure("GOLDEN_INFERENCE_SETTINGS_HASH_MISMATCH");
                    return new RoleSettings(new Role(row.get("principal_grant_id",UUID.class),row.get("role",String.class),value.provider(),value.model(),
                        row.get("instruction_hash",String.class)),value,row.get("settings_source",String.class),
                        row.get("project_revision",Long.class),row.get("evaluator_revision",Long.class));
                }).all().collectList().map(values->new FrozenTarget(admission.policy(),values))));
    }
    @Override public Mono<Void> register(Admission admission,List<ResolvedTarget> targets) {
        var policy=admission.policy();
        return database.sql("""
                INSERT INTO push_quality_golden_native_admissions(run_id,project_id,program_id,initiated_by_user_id,configuration_hash,
                    context_tokens,maximum_output_tokens,timeout_seconds,packet_size,maximum_attempts)
                VALUES(:run,:project,:program,:actor,:hash,:context,:output,:timeout,:packet,:attempts)
                """).bind("run",admission.runId()).bind("project",admission.projectId()).bind("program",admission.programId())
            .bind("actor",admission.initiatedBy()).bind("hash",admission.configurationHash()).bind("context",policy.contextTokens())
            .bind("output",policy.maximumOutputTokens()).bind("timeout",policy.timeoutSeconds()).bind("packet",policy.packetSize())
            .bind("attempts",policy.maximumAttempts()).fetch().rowsUpdated()
            .thenMany(Flux.fromIterable(targets).concatMap(resolved -> {
                var target=resolved.target();
                var insert=database.sql("""
                        INSERT INTO push_quality_golden_native_targets(run_id,golden_dataset_id,evaluator_code,admitted_revision,
                            source_manifest_hash,authority_manifest_hash,source_count,ready_wave_id,previous_run_id,previous_dataset_revision,preserved_failure_code)
                        VALUES(:run,:dataset,:code,:revision,:source,:authority,:count,:ready,:previous,:previousRevision,:failure)
                        """).bind("run",admission.runId()).bind("dataset",target.datasetId()).bind("code",target.evaluatorCode())
                    .bind("revision",target.revision()).bind("source",target.sourceHash()).bind("authority",target.authorityHash())
                    .bind("count",target.sourceCount());
                var checkpoint=target.checkpoint();
                insert=nullable(insert,"ready",checkpoint==null ? null:checkpoint.readyWaveId(),UUID.class);
                insert=nullable(insert,"previous",checkpoint==null ? null:checkpoint.previousRunId(),UUID.class);
                insert=nullable(insert,"previousRevision",checkpoint==null ? null:checkpoint.previousRevision(),Long.class);
                insert=nullable(insert,"failure",checkpoint==null ? null:checkpoint.failureCode(),String.class);
                return insert.fetch().rowsUpdated()
                    .thenMany(Flux.fromIterable(resolved.settings()).concatMap(settings -> database.sql("""
                        INSERT INTO push_quality_golden_native_setting_origins(run_id,golden_dataset_id,role,settings_source,project_revision,evaluator_revision)
                        VALUES(:run,:dataset,:role,:source,:projectRevision,:evaluatorRevision)
                        """).bind("run",admission.runId()).bind("dataset",target.datasetId()).bind("role",settings.role().role())
                        .bind("source",settings.settingsSource()).bind("projectRevision",settings.projectRevision())
                        .bind("evaluatorRevision",settings.evaluatorRevision()).fetch().rowsUpdated())).then();
            })).then(projectCheckpoints(admission.runId()));
    }
    @Override public Mono<Pending> pending(Lease lease,UUID dataset) {
        return database.sql("""
                SELECT a.*,t.golden_dataset_id,t.evaluator_code,t.admitted_revision,t.source_manifest_hash,t.authority_manifest_hash,t.source_count,t.wave_id,
                    t.ready_wave_id,t.previous_run_id,t.previous_dataset_revision,t.preserved_failure_code
                FROM push_quality_golden_native_admissions a JOIN push_quality_golden_native_targets t ON t.run_id=a.run_id
                WHERE a.run_id=:run AND a.project_id=:project AND a.program_id=:program AND t.golden_dataset_id=:dataset
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId()).bind("dataset",dataset)
            .map((row,ignored)->new Pending(admission(row),new Target(dataset,row.get("evaluator_code",String.class),
                row.get("admitted_revision",Long.class),row.get("source_manifest_hash",String.class),row.get("authority_manifest_hash",String.class),
                row.get("source_count",Integer.class),checkpoint(row)),row.get("wave_id",UUID.class))).one()
            .switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_TARGET_NOT_FOUND")));
    }
    @Override public Mono<Void> attachWave(Lease lease,UUID dataset,UUID wave) {
        return database.sql("""
                UPDATE push_quality_golden_native_targets SET wave_id=:wave
                WHERE run_id=:run AND golden_dataset_id=:dataset AND wave_id IS NULL
                """).bind("run",lease.runId()).bind("dataset",dataset).bind("wave",wave).fetch().rowsUpdated()
            .filter(count -> count==1).switchIfEmpty(Mono.error(failure("GOLDEN_NATIVE_TARGET_WAVE_CONFLICT"))).then();
    }

    @Override
    public Mono<Void> stage(StageCandidate candidate) {
        Objects.requireNonNull(candidate, "candidate");
        return database.sql("""
                INSERT INTO push_quality_golden_native_source_candidates (
                    id, golden_dataset_id, project_id, evaluator_code,
                    import_id, ordinal, source_key, source_created_at,
                    artifact_locator, artifact_size_bytes, artifact_sha256,
                    content_sha256, normalized_sha256, semantic_fingerprint,
                    template_family_fingerprint, slice_codes,
                    source_intent_hash, lineage_hash, candidate_hash,
                    created_by, created_at, updated_by, updated_at
                ) SELECT
                    :id, :dataset, :project, :evaluator, :importId, :ordinal,
                    :sourceKey, :sourceCreatedAt, :artifactLocator,
                    :artifactSize, :artifactSha256, :contentSha256,
                    :normalizedSha256, :semanticFingerprint,
                    :templateFamilyFingerprint, CAST(:sliceCodes AS JSONB),
                    :sourceIntentHash, :lineageHash, :candidateHash,
                    :createdBy, :createdAt, :createdBy, :createdAt
                 WHERE NOT EXISTS (
                     SELECT 1
                       FROM push_quality_golden_native_source_candidates existing
                      WHERE existing.id = :id
                 )
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("id", candidate.id())
            .bind("dataset", candidate.goldenDatasetId())
            .bind("project", candidate.projectId())
            .bind("evaluator", candidate.evaluatorCode())
            .bind("importId", candidate.importId())
            .bind("ordinal", candidate.ordinal())
            .bind("sourceKey", candidate.sourceKey())
            .bind("sourceCreatedAt", at(candidate.sourceCreatedAt()))
            .bind("artifactLocator", candidate.artifactLocator())
            .bind("artifactSize", candidate.artifactSizeBytes())
            .bind("artifactSha256", candidate.artifactSha256())
            .bind("contentSha256", candidate.contentSha256())
            .bind("normalizedSha256", candidate.normalizedSha256())
            .bind("semanticFingerprint", candidate.semanticFingerprint())
            .bind("templateFamilyFingerprint", candidate.templateFamilyFingerprint())
            .bind("sliceCodes", candidate.sliceCodesJson())
            .bind("sourceIntentHash", candidate.sourceIntentHash())
            .bind("lineageHash", candidate.lineageHash())
            .bind("candidateHash", candidate.candidateHash())
            .bind("createdBy", candidate.createdBy())
            .bind("createdAt", at(candidate.createdAt()))
            .fetch().rowsUpdated()
            .then(database.sql("""
                SELECT count(*) AS matched
                  FROM push_quality_golden_native_source_candidates candidate
                 WHERE candidate.id = :id
                   AND candidate.golden_dataset_id = :dataset
                   AND candidate.project_id = :project
                   AND candidate.evaluator_code = :evaluator
                   AND candidate.import_id = :importId
                   AND candidate.ordinal = :ordinal
                   AND candidate.source_key = :sourceKey
                   AND candidate.source_created_at = :sourceCreatedAt
                   AND candidate.artifact_locator = :artifactLocator
                   AND candidate.artifact_size_bytes = :artifactSize
                   AND candidate.artifact_sha256 = :artifactSha256
                   AND candidate.content_sha256 = :contentSha256
                   AND candidate.normalized_sha256 = :normalizedSha256
                   AND candidate.semantic_fingerprint = :semanticFingerprint
                   AND candidate.template_family_fingerprint = :templateFamilyFingerprint
                   AND candidate.slice_codes = CAST(:sliceCodes AS JSONB)
                   AND candidate.source_intent_hash = :sourceIntentHash
                   AND candidate.lineage_hash = :lineageHash
                   AND candidate.candidate_hash = :candidateHash
                   AND candidate.created_by = :createdBy
                   AND candidate.created_at = :createdAt
                   AND candidate.status IN ('STAGED', 'PROMOTED')
                """)
                .bind("id", candidate.id())
                .bind("dataset", candidate.goldenDatasetId())
                .bind("project", candidate.projectId())
                .bind("evaluator", candidate.evaluatorCode())
                .bind("importId", candidate.importId())
                .bind("ordinal", candidate.ordinal())
                .bind("sourceKey", candidate.sourceKey())
                .bind("sourceCreatedAt", at(candidate.sourceCreatedAt()))
                .bind("artifactLocator", candidate.artifactLocator())
                .bind("artifactSize", candidate.artifactSizeBytes())
                .bind("artifactSha256", candidate.artifactSha256())
                .bind("contentSha256", candidate.contentSha256())
                .bind("normalizedSha256", candidate.normalizedSha256())
                .bind("semanticFingerprint", candidate.semanticFingerprint())
                .bind("templateFamilyFingerprint", candidate.templateFamilyFingerprint())
                .bind("sliceCodes", candidate.sliceCodesJson())
                .bind("sourceIntentHash", candidate.sourceIntentHash())
                .bind("lineageHash", candidate.lineageHash())
                .bind("candidateHash", candidate.candidateHash())
                .bind("createdBy", candidate.createdBy())
                .bind("createdAt", at(candidate.createdAt()))
                .map((row, ignored) -> row.get("matched", Long.class))
                .one()
                .filter(count -> count == 1L)
                .switchIfEmpty(Mono.error(failure(
                    "GOLDEN_NATIVE_SOURCE_CANDIDATE_IDEMPOTENCY_CONFLICT"
                )))
                .then());
    }

    @Override
    public Mono<PreparationResult> prepare(
        Lease lease,
        UUID goldenDatasetId,
        UUID intendedWaveId,
        int requested,
        UUID actorUserId
    ) {
        Objects.requireNonNull(lease, "lease");
        Objects.requireNonNull(goldenDatasetId, "goldenDatasetId");
        Objects.requireNonNull(intendedWaveId, "intendedWaveId");
        Objects.requireNonNull(actorUserId, "actorUserId");
        if (requested < 1 || requested > 10_000) {
            return Mono.error(failure("GOLDEN_NATIVE_SOURCE_PREPARATION_REQUEST_INVALID"));
        }
        String actor = "native-golden-worker:" + lease.workerId();
        return lockSourceQueue(lease, goldenDatasetId)
            .then(countAvailable(lease.projectId(), goldenDatasetId))
            .flatMap(available -> currentSourceCapacity(
                    lease.projectId(), goldenDatasetId
                ).flatMap(capacity -> {
                int missing = Math.toIntExact(Math.min(
                    Math.max(0L, (long) requested - available),
                    capacity.longValue()
                ));
                if (missing == 0) {
                    return Mono.just(new PreparationResult(
                        requested, 0, 0, 0, List.of(), List.of()
                    ));
                }
                int inspectionLimit = Math.min(
                    10_000, Math.max(requested, missing) * 4
                );
                var promotedSoFar = new AtomicInteger();
                return selectCandidates(
                        lease, goldenDatasetId, inspectionLimit
                    )
                    .concatMap(candidate -> candidate.gateFailureCode() == null
                        ? promoteCandidate(
                            lease, candidate, intendedWaveId, actor,
                            actorUserId
                        )
                        : rejectCandidate(
                            lease, candidate, candidate.gateFailureCode(), actor
                        ))
                    .doOnNext(outcome -> {
                        if (outcome.promoted()) {
                            promotedSoFar.incrementAndGet();
                        }
                    })
                    .takeUntil(outcome -> promotedSoFar.get() >= missing)
                    .collectList()
                    .flatMap(outcomes -> {
                        int promotedTotal = (int) outcomes.stream()
                            .filter(PromotionOutcome::promoted).count();
                        Mono<Void> countUpdate = promotedTotal == 0
                            ? Mono.empty()
                            : incrementDatasetSourceCount(
                                lease, goldenDatasetId, actor
                            );
                        List<UUID> promoted = outcomes.stream()
                            .filter(PromotionOutcome::promoted)
                            .map(PromotionOutcome::candidateId)
                            .toList();
                        List<String> rejected = outcomes.stream()
                            .filter(PromotionOutcome::rejected)
                            .map(PromotionOutcome::rejectionCode)
                            .toList();
                        return countUpdate.thenReturn(
                            new PreparationResult(
                                requested, outcomes.size(), promoted.size(),
                                rejected.size(), promoted, rejected
                            )
                        );
                    });
            }));
    }

    private Mono<Void> lockSourceQueue(Lease lease, UUID goldenDatasetId) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'native-golden-source:' || :project::TEXT || ':'
                    || :dataset::TEXT, 0
                ))
                """)
            .bind("project", lease.projectId())
            .bind("dataset", goldenDatasetId)
            .fetch().rowsUpdated().then();
    }

    private Mono<Long> countAvailable(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT count(*) AS available_count
                  FROM push_quality_golden_dataset_source_items source
                 WHERE source.project_id = :project
                   AND source.golden_dataset_id = :dataset
                   AND source.eligibility_status = 'ELIGIBLE'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_dataset_annotation_units unit
                        WHERE unit.source_item_id = source.id
                   )
                """)
            .bind("project", projectId)
            .bind("dataset", datasetId)
            .map((row, ignored) -> row.get("available_count", Long.class))
            .one()
            .defaultIfEmpty(0L);
    }

    private Mono<Integer> currentSourceCapacity(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT GREATEST(maximum_target - source_item_count, 0)::INTEGER
                       AS source_capacity
                  FROM push_quality_golden_datasets
                 WHERE id = :dataset
                   AND project_id = :project
                """)
            .bind("project", projectId)
            .bind("dataset", datasetId)
            .map((row, ignored) -> row.get("source_capacity", Integer.class))
            .one()
            .switchIfEmpty(Mono.error(failure(
                "GOLDEN_NATIVE_SOURCE_PREPARATION_DATASET_MISSING"
            )));
    }

    private Flux<CandidateRow> selectCandidates(
        Lease lease,
        UUID datasetId,
        int limit
    ) {
        return database.sql("""
                SELECT candidate.*,
                       CASE
                         WHEN dataset.id IS NULL
                           OR dataset.status NOT IN (
                            'INSUFFICIENT_EVIDENCE'
                           )
                           THEN 'GOLDEN_NATIVE_SOURCE_DATASET_NOT_PREPARABLE'
                         WHEN dataset.source_cutoff_at IS NULL
                           OR candidate.source_created_at <= dataset.source_cutoff_at
                           THEN 'GOLDEN_NATIVE_SOURCE_CUTOFF_GATE_FAILED'
                         WHEN artifact.artifact_id IS NULL
                           OR artifact.content_sha256 <> candidate.artifact_sha256
                           OR artifact.reference_sha256 <> candidate.content_sha256
                           OR artifact.content_length <> candidate.artifact_size_bytes
                           THEN 'GOLDEN_NATIVE_SOURCE_ARTIFACT_GATE_FAILED'
                          WHEN NOT EXISTS (
                              SELECT 1
                                FROM push_quality_golden_dataset_imports imported
                              WHERE imported.id = candidate.import_id
                                AND imported.golden_dataset_id = candidate.golden_dataset_id
                                AND imported.project_id = candidate.project_id
                                AND imported.evaluator_code = candidate.evaluator_code
                                AND candidate.ordinal <= imported.row_count
                            ) THEN 'GOLDEN_NATIVE_SOURCE_IMPORT_LINEAGE_GATE_FAILED'
                          WHEN EXISTS (
                             SELECT 1
                               FROM push_quality_golden_dataset_source_items existing
                              WHERE existing.id = candidate.id
                                AND (
                                    existing.import_id <> candidate.import_id
                                    OR existing.golden_dataset_id <> candidate.golden_dataset_id
                                    OR existing.project_id <> candidate.project_id
                                    OR existing.evaluator_code <> candidate.evaluator_code
                                    OR existing.ordinal <> candidate.ordinal
                                    OR existing.source_key <> candidate.source_key
                                    OR existing.source_created_at <> candidate.source_created_at
                                    OR existing.artifact_locator <> candidate.artifact_locator
                                    OR existing.content_sha256 <> candidate.content_sha256
                                    OR existing.normalized_sha256 <> candidate.normalized_sha256
                                    OR existing.semantic_fingerprint <> candidate.semantic_fingerprint
                                    OR existing.template_family_fingerprint <> candidate.template_family_fingerprint
                                     OR existing.slice_codes <> candidate.slice_codes
                                 )
                            ) THEN 'GOLDEN_NATIVE_SOURCE_IDENTITY_CONFLICT'
                          WHEN EXISTS (
                              SELECT 1
                                FROM push_quality_golden_dataset_source_items existing
                               WHERE existing.id = candidate.id
                                 AND existing.eligibility_status <> 'ELIGIBLE'
                            ) THEN 'GOLDEN_NATIVE_SOURCE_EXISTING_ITEM_NOT_ELIGIBLE'
                          WHEN EXISTS (
                              SELECT 1
                                FROM push_quality_golden_dataset_annotation_units unit
                               WHERE unit.source_item_id = candidate.id
                            ) THEN 'GOLDEN_NATIVE_SOURCE_ALREADY_USED'
                          WHEN EXISTS (
                              SELECT 1
                                FROM push_quality_golden_dataset_source_items existing
                              WHERE existing.id <> candidate.id
                                AND existing.import_id = candidate.import_id
                                AND existing.ordinal = candidate.ordinal
                           ) THEN 'GOLDEN_NATIVE_SOURCE_ORDINAL_CONFLICT'
                         WHEN EXISTS (
                             SELECT 1
                               FROM push_quality_golden_dataset_source_items existing
                              WHERE existing.project_id = candidate.project_id
                                AND existing.id <> candidate.id
                                AND (
                                    existing.content_sha256 = candidate.content_sha256
                                    OR existing.normalized_sha256 = candidate.normalized_sha256
                                    OR existing.semantic_fingerprint = candidate.semantic_fingerprint
                                    OR existing.template_family_fingerprint = candidate.template_family_fingerprint
                                )
                           ) THEN 'GOLDEN_NATIVE_SOURCE_HASH_GATE_FAILED'
                         WHEN EXISTS (
                             SELECT 1
                               FROM push_quality_golden_historical_source_facts historical
                              WHERE historical.project_id = candidate.project_id
                                AND (
                                    historical.content_sha256 = candidate.content_sha256
                                   OR historical.normalized_sha256 = candidate.normalized_sha256
                                )
                           ) THEN 'GOLDEN_NATIVE_SOURCE_HISTORICAL_OVERLAP'
                         WHEN EXISTS (
                             SELECT 1
                               FROM push_content_revisions revision
                              WHERE revision.project_id = candidate.project_id
                                AND revision.created_at <= dataset.source_cutoff_at
                                AND revision.content_hash = candidate.content_sha256
                           ) THEN 'GOLDEN_NATIVE_SOURCE_HISTORICAL_OVERLAP'
                         WHEN EXISTS (
                             SELECT 1
                               FROM push_quality_dataset_items item
                              WHERE item.project_id = candidate.project_id
                                AND item.created_at <= dataset.source_cutoff_at
                                AND push_quality_golden_normalized_hash_v760(
                                    item.push_title, item.push_body,
                                    item.insight_title, item.insight_description
                                ) = candidate.normalized_sha256
                           ) THEN 'GOLDEN_NATIVE_SOURCE_HISTORICAL_OVERLAP'
                         ELSE NULL
                       END AS gate_failure_code
                  FROM push_quality_golden_native_source_candidates candidate
                  LEFT JOIN push_quality_golden_datasets dataset
                    ON dataset.id = candidate.golden_dataset_id
                   AND dataset.project_id = candidate.project_id
                   AND dataset.evaluator_code = candidate.evaluator_code
                  LEFT JOIN push_quality_dataset_artifacts artifact
                    ON artifact.project_id = candidate.project_id
                   AND artifact.artifact_kind = 'GOLDEN_DATASET_SOURCE'
                   AND artifact.scope_id = candidate.golden_dataset_id
                   AND artifact.artifact_id = candidate.id
                  WHERE candidate.project_id = :project
                    AND candidate.golden_dataset_id = :dataset
                    AND candidate.status = 'STAGED'
                    AND dataset.status = 'INSUFFICIENT_EVIDENCE'
                    AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_pipeline_runs run
                        WHERE run.id = :run
                          AND run.project_id = :project
                          AND run.program_id = :program
                          AND run.worker_id = :worker
                          AND run.fencing_token = :token
                          AND run.fence_generation = :generation
                          AND run.status = 'RUNNING'
                          AND run.lease_until > clock_timestamp()
                   )
                 ORDER BY candidate.source_created_at, candidate.id
                 LIMIT :candidateLimit
                 FOR UPDATE OF candidate SKIP LOCKED
                """)
            .bind("project", lease.projectId())
            .bind("dataset", datasetId)
            .bind("run", lease.runId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .bind("candidateLimit", limit)
            .map((row, ignored) -> candidate(row))
            .all();
    }

    private Mono<PromotionOutcome> promoteCandidate(
        Lease lease,
        CandidateRow candidate,
        UUID intendedWaveId,
        String actor,
        UUID actorUserId
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_source_items (
                    id, import_id, golden_dataset_id, project_id,
                    evaluator_code, ordinal, source_key, source_created_at,
                    artifact_locator, content_sha256, normalized_sha256,
                    semantic_fingerprint, template_family_fingerprint,
                    slice_codes, eligibility_status, aggregate_revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :importId, :dataset, :project, :evaluator,
                    :ordinal, :sourceKey, :sourceCreatedAt, :artifactLocator,
                    :contentSha256, :normalizedSha256, :semanticFingerprint,
                    :templateFamilyFingerprint, CAST(:sliceCodes AS JSONB),
                    'ELIGIBLE', 1, :actor, clock_timestamp(), :actor,
                    clock_timestamp()
                )
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("id", candidate.id())
            .bind("importId", candidate.importId())
            .bind("dataset", candidate.goldenDatasetId())
            .bind("project", candidate.projectId())
            .bind("evaluator", candidate.evaluatorCode())
            .bind("ordinal", candidate.ordinal())
            .bind("sourceKey", candidate.sourceKey())
            .bind("sourceCreatedAt", at(candidate.sourceCreatedAt()))
            .bind("artifactLocator", candidate.artifactLocator())
            .bind("contentSha256", candidate.contentSha256())
            .bind("normalizedSha256", candidate.normalizedSha256())
            .bind("semanticFingerprint", candidate.semanticFingerprint())
            .bind("templateFamilyFingerprint", candidate.templateFamilyFingerprint())
            .bind("sliceCodes", candidate.sliceCodesJson())
            .bind("actor", actor)
            .fetch().rowsUpdated()
            .flatMap(ignored -> verifySourceItem(candidate)
                .then(updateCandidate(
                        lease, candidate, intendedWaveId, actor, actorUserId
                    ))
                .thenReturn(new PromotionOutcome(
                    candidate.id(), true, null
                )));
    }

    private Mono<Void> verifySourceItem(CandidateRow candidate) {
        return database.sql("""
                SELECT count(*) AS matched
                  FROM push_quality_golden_dataset_source_items source
                 WHERE source.id = :id
                   AND source.import_id = :importId
                   AND source.golden_dataset_id = :dataset
                   AND source.project_id = :project
                   AND source.evaluator_code = :evaluator
                    AND source.ordinal = :ordinal
                    AND source.source_key = :sourceKey
                    AND source.source_created_at = :sourceCreatedAt
                    AND source.artifact_locator = :artifactLocator
                   AND source.content_sha256 = :contentSha256
                   AND source.normalized_sha256 = :normalizedSha256
                   AND source.semantic_fingerprint = :semanticFingerprint
                    AND source.template_family_fingerprint = :templateFamilyFingerprint
                    AND source.slice_codes = CAST(:sliceCodes AS JSONB)
                    AND source.eligibility_status = 'ELIGIBLE'
                """)
            .bind("id", candidate.id())
            .bind("importId", candidate.importId())
            .bind("dataset", candidate.goldenDatasetId())
            .bind("project", candidate.projectId())
            .bind("evaluator", candidate.evaluatorCode())
            .bind("ordinal", candidate.ordinal())
            .bind("sourceKey", candidate.sourceKey())
            .bind("sourceCreatedAt", at(candidate.sourceCreatedAt()))
            .bind("artifactLocator", candidate.artifactLocator())
            .bind("contentSha256", candidate.contentSha256())
            .bind("normalizedSha256", candidate.normalizedSha256())
            .bind("semanticFingerprint", candidate.semanticFingerprint())
            .bind("templateFamilyFingerprint", candidate.templateFamilyFingerprint())
            .bind("sliceCodes", candidate.sliceCodesJson())
            .map((row, ignored) -> row.get("matched", Long.class))
            .one()
            .filter(count -> count == 1L)
            .switchIfEmpty(Mono.error(failure(
                "GOLDEN_NATIVE_SOURCE_PREPARATION_CONFLICT"
            )))
            .then();
    }

    private Mono<Void> updateCandidate(
        Lease lease,
        CandidateRow candidate,
        UUID intendedWaveId,
        String actor,
        UUID actorUserId
    ) {
        return database.sql("""
                UPDATE push_quality_golden_native_source_candidates
                   SET status = 'PROMOTED',
                       prepared_source_item_id = :sourceItem,
                       prepared_run_id = :run,
                       prepared_wave_id = :wave,
                       preparation_hash = encode(digest(convert_to(
                           source_intent_hash || ':' || lineage_hash || ':'
                           || candidate_hash || ':' || :wave::TEXT || ':'
                           || :run::TEXT || ':' || :actorUserId::TEXT,
                           'UTF8'
                       ), 'sha256'), 'hex'),
                       prepared_by = :actor,
                       prepared_at = clock_timestamp(),
                       revision = revision + 1,
                       updated_by = :actor,
                       updated_at = clock_timestamp()
                 WHERE id = :candidate
                   AND project_id = :project
                   AND golden_dataset_id = :dataset
                   AND status = 'STAGED'
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_pipeline_runs run_row
                        WHERE run_row.id = :run
                          AND run_row.project_id = :project
                          AND run_row.program_id = :program
                          AND run_row.worker_id = :worker
                          AND run_row.fencing_token = :token
                          AND run_row.fence_generation = :generation
                          AND run_row.status = 'RUNNING'
                          AND run_row.lease_until > clock_timestamp()
                   )
                """)
            .bind("sourceItem", candidate.id())
            .bind("run", lease.runId())
            .bind("wave", intendedWaveId)
            .bind("actorUserId", actorUserId)
            .bind("actor", actor)
            .bind("candidate", candidate.id())
            .bind("project", lease.projectId())
            .bind("dataset", candidate.goldenDatasetId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .fetch().rowsUpdated()
            .filter(count -> count == 1L)
            .switchIfEmpty(Mono.error(failure(
                "GOLDEN_NATIVE_SOURCE_PREPARATION_FENCE_LOST"
            )))
            .then();
    }

    private Mono<PromotionOutcome> rejectCandidate(
        Lease lease,
        CandidateRow candidate,
        String code,
        String actor
    ) {
        return database.sql("""
                UPDATE push_quality_golden_native_source_candidates
                   SET status = 'REJECTED', failure_code = :code,
                       revision = revision + 1, updated_by = :actor,
                       updated_at = clock_timestamp()
                 WHERE id = :candidate
                   AND project_id = :project
                   AND golden_dataset_id = :dataset
                   AND status = 'STAGED'
                """)
            .bind("code", code)
            .bind("actor", actor)
            .bind("candidate", candidate.id())
            .bind("project", lease.projectId())
            .bind("dataset", candidate.goldenDatasetId())
            .fetch().rowsUpdated()
            .filter(count -> count == 1L)
            .switchIfEmpty(Mono.error(failure(
                "GOLDEN_NATIVE_SOURCE_PREPARATION_REJECTION_CONFLICT"
            )))
            .thenReturn(new PromotionOutcome(
                candidate.id(), false, code
            ));
    }

    private Mono<Void> incrementDatasetSourceCount(
        Lease lease,
        UUID datasetId,
        String actor
    ) {
        return database.sql("""
                WITH import_hashes AS (
                    SELECT jsonb_agg(jsonb_build_object(
                               'importId', imported.id,
                               'manifestHash', imported.import_manifest_hash,
                               'artifactSha256', imported.artifact_sha256,
                               'rowCount', imported.row_count
                           ) ORDER BY imported.imported_at, imported.id) AS value
                      FROM push_quality_golden_dataset_imports imported
                     WHERE imported.golden_dataset_id = :dataset
                       AND imported.project_id = :project
                ), source_manifest AS (
                    SELECT jsonb_build_object(
                        'schemaVersion',
                            'push-quality-golden-dataset-source-manifest-v1',
                        'goldenDatasetId', :dataset::TEXT,
                        'evaluatorCode', dataset.evaluator_code,
                        'imports', import_hashes.value
                    ) AS value
                      FROM push_quality_golden_datasets dataset
                      CROSS JOIN import_hashes
                     WHERE dataset.id = :dataset
                       AND dataset.project_id = :project
                ), counts AS (
                    SELECT count(*) FILTER (
                               WHERE source.eligibility_status <> 'EXCLUDED'
                           )::INTEGER AS source_count
                      FROM push_quality_golden_dataset_source_items source
                     WHERE source.golden_dataset_id = :dataset
                       AND source.project_id = :project
                ), overlaps AS (
                    SELECT count(*) FILTER (
                               WHERE candidate.status = 'PENDING'
                           )::INTEGER AS pending_count
                      FROM push_quality_golden_dataset_overlap_candidates candidate
                     WHERE candidate.golden_dataset_id = :dataset
                       AND candidate.project_id = :project
                )
                UPDATE push_quality_golden_datasets dataset
                   SET source_manifest = source_manifest.value,
                       source_manifest_hash = encode(digest(convert_to(
                           source_manifest.value::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       source_item_count = counts.source_count,
                       pending_overlap_count = overlaps.pending_count,
                       overlap_status = CASE
                           WHEN overlaps.pending_count = 0
                           THEN 'PASS' ELSE 'PENDING' END,
                       contamination_status = 'UNKNOWN',
                       latest_attestation_id = NULL,
                       aggregate_revision = dataset.aggregate_revision + 1,
                       updated_by = :actor,
                       updated_at = clock_timestamp()
                  FROM source_manifest, counts, overlaps
                 WHERE dataset.id = :dataset
                   AND dataset.project_id = :project
                   AND dataset.status = 'INSUFFICIENT_EVIDENCE'
                   AND counts.source_count <= dataset.maximum_target
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_golden_pipeline_runs run
                        WHERE run.id = :run
                          AND run.project_id = :project
                          AND run.program_id = :program
                          AND run.worker_id = :worker
                          AND run.fencing_token = :token
                          AND run.fence_generation = :generation
                          AND run.status = 'RUNNING'
                          AND run.lease_until > clock_timestamp()
                   )
                """)
            .bind("actor", actor)
            .bind("dataset", datasetId)
            .bind("project", lease.projectId())
            .bind("run", lease.runId())
            .bind("program", lease.programId())
            .bind("worker", lease.workerId())
            .bind("token", lease.fencingToken())
            .bind("generation", lease.fenceGeneration())
            .fetch().rowsUpdated()
            .filter(count -> count == 1L)
            .switchIfEmpty(Mono.error(failure(
                "GOLDEN_NATIVE_SOURCE_PREPARATION_DATASET_CONFLICT"
            )))
            .then();
    }

    private record PromotionOutcome(
        UUID candidateId,
        boolean promoted,
        String rejectionCode
    ) {
        boolean rejected() {
            return rejectionCode != null;
        }
    }

    private record CandidateRow(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID importId,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        String artifactLocator,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        String sliceCodesJson,
        String gateFailureCode
    ) {
    }

    private static CandidateRow candidate(Row row) {
        Json sliceCodes = row.get("slice_codes", Json.class);
        return new CandidateRow(
            row.get("id", UUID.class),
            row.get("golden_dataset_id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("evaluator_code", String.class),
            row.get("import_id", UUID.class),
            row.get("ordinal", Integer.class),
            row.get("source_key", String.class),
            row.get("source_created_at", OffsetDateTime.class).toInstant(),
            row.get("artifact_locator", String.class),
            row.get("content_sha256", String.class),
            row.get("normalized_sha256", String.class),
            row.get("semantic_fingerprint", String.class),
            row.get("template_family_fingerprint", String.class),
            sliceCodes == null ? null : sliceCodes.asString(),
            row.get("gate_failure_code", String.class)
        );
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
    private static Admission admission(io.r2dbc.spi.Row row) {
        return new Admission(row.get("run_id",UUID.class),row.get("project_id",UUID.class),row.get("program_id",UUID.class),
            row.get("initiated_by_user_id",UUID.class),new Policy(row.get("context_tokens",Integer.class),row.get("maximum_output_tokens",Integer.class),
                row.get("timeout_seconds",Integer.class),row.get("packet_size",Integer.class),row.get("maximum_attempts",Integer.class)),
            row.get("configuration_hash",String.class));
    }
    private static Checkpoint checkpoint(io.r2dbc.spi.Row row) {
        UUID ready=row.get("ready_wave_id",UUID.class),previous=row.get("previous_run_id",UUID.class);
        return ready==null && previous==null ? null:new Checkpoint(ready,previous,row.get("previous_dataset_revision",Long.class),
            row.get("preserved_failure_code",String.class));
    }
    private static DatabaseClient.GenericExecuteSpec nullable(DatabaseClient.GenericExecuteSpec sql,String key,Object value,Class<?> type) {
        return value==null ? sql.bindNull(key,type):sql.bind(key,value);
    }
    private Mono<Void> projectCheckpoints(UUID run) {
        return database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets d SET stage=p.stage,stage_rank=p.stage_rank,status='FAILED',
                    completed_count=p.completed_count,required_count=p.required_count,failure_code=t.preserved_failure_code,
                    revision=d.revision+1,updated_at=clock_timestamp()
                FROM push_quality_golden_native_targets t JOIN push_quality_golden_pipeline_run_datasets p
                    ON p.run_id=t.previous_run_id AND p.golden_dataset_id=t.golden_dataset_id
                WHERE d.run_id=:run AND t.run_id=d.run_id AND t.golden_dataset_id=d.golden_dataset_id AND t.preserved_failure_code IS NOT NULL
                """).bind("run",run).fetch().rowsUpdated()
            .then(database.sql("""
                UPDATE push_quality_golden_pipeline_run_datasets d SET stage='MATERIALIZE',stage_rank=8,required_count=1,
                    revision=d.revision+1,updated_at=clock_timestamp()
                FROM push_quality_golden_native_targets t WHERE t.run_id=d.run_id AND t.golden_dataset_id=d.golden_dataset_id
                    AND d.run_id=:run AND t.ready_wave_id IS NOT NULL AND t.preserved_failure_code IS NULL
                """).bind("run",run).fetch().rowsUpdated())
            .then(database.sql("""
                WITH latest AS (SELECT stage,stage_rank FROM push_quality_golden_pipeline_run_datasets
                    WHERE run_id=:run ORDER BY stage_rank DESC,golden_dataset_id LIMIT 1)
                UPDATE push_quality_golden_pipeline_runs r SET status='FAILED',failure_code='GOLDEN_NATIVE_DATASETS_FAILED',
                    stage=latest.stage,stage_rank=latest.stage_rank,stage_completed=0,
                    stage_required=(SELECT count(*)::INTEGER FROM push_quality_golden_native_targets WHERE run_id=r.id),
                    source_item_count=(SELECT sum(source_count)::INTEGER FROM push_quality_golden_native_targets WHERE run_id=r.id),
                    completed_at=clock_timestamp(),updated_at=clock_timestamp(),revision=revision+1
                FROM latest WHERE r.id=:run AND NOT EXISTS(SELECT 1 FROM push_quality_golden_pipeline_run_datasets d
                    WHERE d.run_id=r.id AND d.status<>'FAILED')
                """).bind("run",run).fetch().rowsUpdated())
            .then(database.sql("""
                INSERT INTO push_quality_golden_pipeline_run_events(run_id,project_id,event_sequence,stage,status,
                    stage_completed,stage_required,source_item_count,packet_count,current_evaluator_code,failure_code,
                    worker_id,fence_generation,occurred_at)
                SELECT id,project_id,revision,stage,status,stage_completed,stage_required,source_item_count,packet_count,
                    current_evaluator_code,failure_code,worker_id,fence_generation,updated_at
                FROM push_quality_golden_pipeline_runs r WHERE id=:run AND NOT EXISTS(
                    SELECT 1 FROM push_quality_golden_pipeline_run_events e WHERE e.run_id=r.id AND e.event_sequence=r.revision)
                """).bind("run",run).fetch().rowsUpdated()).then();
    }
    @Override public Mono<Void> recordReadinessExhaustion(Lease lease,UUID dataset,UUID wave,String code) {
        return database.sql("""
                INSERT INTO push_quality_golden_native_readiness_exhaustions(run_id,golden_dataset_id,wave_id,failure_code)
                SELECT r.id,:dataset,:wave,:code FROM push_quality_golden_pipeline_runs r
                WHERE r.id=:run AND r.project_id=:project AND r.program_id=:program AND r.worker_id=:worker
                    AND r.fencing_token=:token AND r.fence_generation=:generation AND r.status='RUNNING' AND r.lease_until>clock_timestamp()
                ON CONFLICT (run_id,golden_dataset_id) DO NOTHING
                """).bind("run",lease.runId()).bind("project",lease.projectId()).bind("program",lease.programId())
            .bind("worker",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration())
            .bind("dataset",dataset).bind("wave",wave).bind("code",code).fetch().rowsUpdated()
            .then(database.sql("""
                SELECT wave_id,failure_code FROM push_quality_golden_native_readiness_exhaustions
                WHERE run_id=:run AND golden_dataset_id=:dataset
                """).bind("run",lease.runId()).bind("dataset",dataset).map((row,ignored)->
                    wave.equals(row.get("wave_id",UUID.class)) && code.equals(row.get("failure_code",String.class))).one())
            .filter(Boolean::booleanValue).switchIfEmpty(Mono.error(failure("GOLDEN_READINESS_EXHAUSTION_CONFLICT"))).then();
    }

    private static PushQualityFailure failure(String code) { return new PushQualityFailure(CONFLICT,code); }
}
