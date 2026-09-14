package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.agentops.domain.scoring.service.*;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetQualityCalculator;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunProcessor;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeWorkerPort;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenNativeWorkerRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenPipelineRunRepository;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Full-schema recovery of the historical zero-dispatch defect. Values stay in RAM/test PostgreSQL.
 * Only the historical defect and hardware observation are simulated; ownership, proof, immutable
 * revision, provisioning, ingestion, projection and replay use the production services/SQL.
 */
final class NativeGoldenControlExecutionRecoveryFixture {
    private static final Duration WAIT = Duration.ofMinutes(3);

    static void verify(NativeGoldenControlFixture.Components components, DatabaseClient db, DatabaseClient owner,
                       R2dbcTransactionManager tx, ObjectMapper mapper, PushGoldenNativeWorkerPort.Work work, AtomicInteger calls,
                       PushGoldenNativeAdmissionService admission, String lostPhase) {
        var project = work.lease().projectId();
        var initial = NativeGoldenControlFixture.generateAndSeal(components, db, work, calls, 36, 12);
        components.unobservedAdmission().set(true);
        try {
            assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.PROGRESSED);
        } finally {
            components.unobservedAdmission().set(false);
        }
        var attached = components.controls().find(work).block(WAIT);
        var parent = components.runs().findRun(project, attached.testRunId()).block(WAIT);
        var original = components.runs().loadRunPlan(project, parent.id()).block(WAIT);
        String originalHash = planHash(db, parent.id());
        reproduceHistoricalFailure(db, owner, tx, mapper, parent);
        assertThat(new PushDatasetTestRunProcessor(components.runs(), new PushDatasetQualityCalculator(), Clock.systemUTC(), components.launches())
            .processNext().block(WAIT)).isTrue();
        assertThat(components.runs().findRun(project, parent.id()).block(WAIT).failureCode()).isEqualTo("DETERMINISTIC_EVALUATION_FAILED");
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.FAILED);
        var failed = components.controls().find(work).block(WAIT);
        var retained = components.controls().members(failed.id()).collectList().block(WAIT);
        var queue = new PostgresPushGoldenNativeWorkerRepository(db, tx);
        queue.renewAndProject(work, Duration.ofMinutes(3)).then(queue.defer(work, null, Duration.ZERO)).then(queue.finishNativeRun(work)).block(WAIT);
        assertThat(new PostgresPushGoldenPipelineRunRepository(db, tx).find(project, work.lease().runId()).block(WAIT).status()).isEqualTo("FAILED");
        assertThat(count(db, "SELECT count(*) AS n FROM push_quality_native_control_execution_recovery_candidates WHERE previous_control_id=:id", failed.id()))
            .as("Pre-execution proof metadata: %s", proofMetadata(owner, failed.id())).isOne();
        assertThatThrownBy(() -> db.sql("""
            INSERT INTO push_quality_native_control_execution_recoveries
            SELECT previous_control_id,project_id,previous_pipeline_run_id,previous_test_run_id,previous_audit_run_id,
             dataset_revision_id,revision_content_hash,run_plan_hash,source_rows_hash,batch_id,batch_payload_hash,row_count,
             repeat('0',64),clock_timestamp()
            FROM push_quality_native_control_execution_recovery_candidates WHERE previous_control_id=:id
            """).bind("id", failed.id()).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_CONTROL_EXECUTION_RECOVERY_NOT_PROVEN");

        var scope = components.controls().scope(work).block(WAIT);
        var settings = new PostgresPushEvaluatorLlmSettingsRepository(db, tx);
        var before = settings.findProject(project).block(WAIT);
        settings.appendProject(project, before == null ? 0 : before.revision(), new PushEvaluatorLlmSettingsPort.Values(
            com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA, "changed-after-control-failure", BigDecimal.ONE), scope.actor().toString()).block(WAIT);
        String key = "execution-recovery-" + UUID.randomUUID();
        var starts = Mono.zip(admission.start(project, work.lease().programId(), key), admission.start(project, work.lease().programId(), key)).block(WAIT);
        var successor = starts.getT1();
        assertThat(starts.getT2().id()).isEqualTo(successor.id());
        var next = new PushGoldenNativeWorkerPort.Work(new PushGoldenInferencePort.Lease(project, work.lease().programId(), successor.id(),
            successor.workerId(), successor.fencingToken(), successor.fenceGeneration()), work.goldenDatasetId(), null);
        var recovery = components.controls().recovery(next, failed.candidateId()).block(WAIT);
        assertThat(recovery.proven()).isTrue();
        assertThat(recovery.executionRecoveryId()).isEqualTo(failed.id());
        assertThat(count(db, "SELECT count(*) AS n FROM push_quality_native_control_execution_recoveries WHERE previous_control_id=:id", failed.id())).isOne();
        assertThatThrownBy(() -> owner.sql("UPDATE push_quality_native_control_execution_recoveries SET proof_hash=repeat('0',64) WHERE previous_control_id=:id")
            .bind("id", failed.id()).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_CONTROL_EXECUTION_PROOF_IMMUTABLE");
        assertThatThrownBy(() -> owner.sql("DELETE FROM push_quality_native_control_execution_recoveries WHERE previous_control_id=:id")
            .bind("id", failed.id()).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_CONTROL_EXECUTION_PROOF_IMMUTABLE");
        // The retention-owned staging batch is no longer necessary after the verified receipt commits.
        assertThat(owner.sql("DELETE FROM push_evaluation_batch_staging WHERE run_id=:id").bind("id", parent.operationalRunId())
            .fetch().rowsUpdated().block(WAIT)).isOne();
        assertThat(db.sql("SELECT native_control_execution_recovery_valid_v849(:id) AS valid").bind("id", failed.id())
            .map((row, metadata) -> row.get("valid", Boolean.class)).one().block(WAIT)).isTrue();
        assertThatThrownBy(() -> components.controls().inTransaction(work, () -> components.controls().project(work)).block(WAIT))
            .hasMessageContaining("FENC");
        Mono.zip(components.service().advance(next), components.service().advance(next)).block(WAIT);
        var resumed = components.controls().find(next).block(WAIT);
        assertThat(resumed.datasetId()).isEqualTo(initial.datasetId());
        assertThat(resumed.revisionId()).isEqualTo(initial.revisionId());
        assertThat(resumed.state()).isEqualTo("ISOLATING");
        assertThat(resumed.accepted()).isEqualTo(120);
        assertThat(resumed.packetCount()).isZero();
        assertThat(retained.equals(components.controls().members(resumed.id()).collectList().block(WAIT))).isTrue();
        assertThat(calls).hasValue(36);

        // Lose the committed phase acknowledgement, reconstruct every application service.
        components.lostAcknowledgementPhase().set(lostPhase);
        assertThatThrownBy(() -> components.service().advance(next).block(WAIT)).hasMessageContaining("CONTROL_TEST_LOST_PREPARED_ACK");
        UUID childId = PushStableIds.forFact(resumed.id(), "execution-recovery", "v1");
        var child = components.runs().findRun(project, childId).block(WAIT);
        assertThat(child).isNotNull();
        assertThat(child.parentRunId()).isEqualTo(parent.id());
        assertThat(child.datasetRevisionId()).isEqualTo(parent.datasetRevisionId());
        assertThat(child.attempt()).isEqualTo(parent.attempt() + 1);
        var plan = components.runs().loadRunPlan(project, childId).block(WAIT);
        var oldInference = mapper.valueToTree(original.get("admissionDependencies")).path("inference");
        var newInference = mapper.valueToTree(plan.get("admissionDependencies")).path("inference");
        assertThat(newInference.path("manifestVersion").asText()).isEqualTo(PushSemanticResolvedInferenceManifest.OBSERVED_VERSION);
        assertThat(((ObjectNode) oldInference.deepCopy()).remove(List.of("manifestVersion", "manifestDigest", "runtimeObservation"))
            .equals(((ObjectNode) newInference.deepCopy()).remove(List.of("manifestVersion", "manifestDigest", "runtimeObservation")))).isTrue();
        verifyPlanMutations(components, mapper, child, plan, scope.actor().toString());
        var changed = settings.findProject(project).block(WAIT);
        settings.appendProject(project, changed.revision(), new PushEvaluatorLlmSettingsPort.Values(
            com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA, "changed-after-recovery-checkpoint", BigDecimal.ZERO), scope.actor().toString()).block(WAIT);
        var restarted = components.restart().get();
        Mono.zip(restarted.service().advance(next), restarted.service().advance(next)).block(WAIT);
        var running = restarted.controls().find(next).block(WAIT);
        assertThat(running.testRunId()).isEqualTo(childId);
        assertThat(running.state()).isEqualTo("RUNNING");
        assertThat(count(db, "SELECT count(*) AS n FROM push_quality_dataset_test_runs WHERE parent_run_id=:id", parent.id())).isOne();
        assertThat(planHash(db, parent.id())).isEqualTo(originalHash);
        org.mockito.Mockito.verify(restarted.capabilities(), never()).inspect("changed-after-control-failure");
        org.mockito.Mockito.verify(restarted.capabilities(), never()).inspect("changed-after-recovery-checkpoint");
        assertThat(count(db, "SELECT count(*) AS n FROM push_evaluation_jobs WHERE run_id=:id",
            restarted.runs().findRun(project, childId).block(WAIT).operationalRunId())).isOne();
        assertThat(calls).hasValue(36);
        NativeGoldenControlRowConsumerFixture.consume(restarted, db, tx, mapper, next, calls);
        assertThat(count(db, "SELECT count(*) AS n FROM push_row_evaluations WHERE source_run_id=:id", parent.operationalRunId())).isZero();
        assertThat(planHash(db, parent.id())).isEqualTo(originalHash);
        assertThat(failed.equals(components.controls().find(work).block(WAIT))).isTrue();
        assertThat(count(db, "SELECT count(*) AS n FROM push_quality_native_control_execution_recovery_candidates WHERE previous_control_id=:id", resumed.id())).isZero();
    }

    private static void verifyPlanMutations(NativeGoldenControlFixture.Components components, ObjectMapper mapper, TestRun child, Map<String, Object> plan, String actor) {
        for (String mutation : List.of("model", "temperature", "context", "provider", "output", "seed", "transport", "material",
            "references", "capability", "observation", "proof", "publication")) {
            ObjectNode changed = mapper.valueToTree(plan);
            ObjectNode inference = (ObjectNode) changed.path("admissionDependencies").path("inference");
            switch (mutation) {
                case "model" -> inference.put("modelName", "forged-recovery-model");
                case "temperature" -> ((ObjectNode) inference.path("options")).put("temperature", 9);
                case "context" -> ((ObjectNode) inference.path("options")).put("numContextTokens", 1);
                case "provider" -> inference.put("provider", "OPENAI");
                case "output" -> inference.put("maxOutputTokens", 1);
                case "seed" -> ((ObjectNode) inference.path("options")).put("seed", 42);
                case "transport" ->
                    ((ObjectNode) changed.path("admissionDependencies").path("transport")).put("connectTimeoutMillis", 1);
                case "material" ->
                    ((ObjectNode) changed.path("admissionDependencies")).put("materialFingerprint", "0".repeat(64));
                case "references" ->
                    ((ObjectNode) changed.path("admissionDependencies")).putArray("references").add("forged");
                case "capability" ->
                    ((ObjectNode) changed.path("admissionDependencies").path("capability")).put("runtimeFingerprint", "0".repeat(64));
                case "observation" -> inference.remove("runtimeObservation");
                case "proof" -> ((ObjectNode) changed.path("nativeControlRecovery")).put("proofHash", "0".repeat(64));
                case "publication" -> changed.put("profilePublicationId", UUID.randomUUID().toString());
                default -> throw new AssertionError(mutation);
            }
            Map<String, Object> mutated = mapper.convertValue(changed, new com.fasterxml.jackson.core.type.TypeReference<>() {
            });
            assertThatThrownBy(() -> components.runs().createRun(new PushDatasetTestRunPort.CreateRunCommand(child.id(), child.projectId(), child.datasetId(),
                child.datasetRevisionId(), child.suiteId(), child.parentRunId(), child.profilePublicationId(), child.profileId(), child.profileVersion(),
                child.executionPlanDigest(), mutated, "f".repeat(64), "e".repeat(64), child.attempt(), actor, Instant.now())).block(WAIT))
                .as("Database rejects %s drift", mutation).hasMessageContaining("GOLDEN_CONTROL_RECOVERY_FROZEN_");
        }
    }

    private static void reproduceHistoricalFailure(DatabaseClient db, DatabaseClient owner, R2dbcTransactionManager tx, ObjectMapper mapper, TestRun parent) {
        var queue = new PostgresPushEvaluationWorkRepository(db, tx, mapper);
        var artifacts = new PostgresPushQualityDatasetArtifactStore(db);
        var parser = new ApacheCommonsPushCsvParser();
        var hasher = new PushRecipientIdentityHasher(new PushQualityStorageProperties("isolated-recovery-integrity-secret"));
        var ingestion = new PushCsvIngestionService(artifacts, parser, new PostgresPushCsvIngestionRepository(db, tx, mapper), hasher);
        var validating = NativeGoldenControlRowConsumerFixture.claim(queue, db, parent.operationalRunId());
        var ingested = ingestion.process(validating).block(WAIT);
        assertThat(ingested.totalRows()).isEqualTo(120);
        assertThat(queue.advance(validating, ingested, RunStatus.EVALUATING, Instant.now()).block(WAIT)).isTrue();
        var evaluations = new PostgresPushEvaluationRepository(db, tx, mapper);
        var context = spy(evaluations.loadEvaluationContext(parent.projectId(), parent.operationalRunId()).block(WAIT));
        assertThat(context.batchSemantic().versions().available()).isFalse();
        doReturn(null).when(context).batchSemantic(); // Historical consumer had no admission guard.
        var contexts = spy(evaluations);
        doReturn(Mono.just(context)).when(contexts).loadEvaluationContext(parent.projectId(), parent.operationalRunId());
        var semantic = mock(PushRowSemanticRuntimeService.class);
        var thresholds = new MetricThresholdEvaluator();
        var aggregator = new PushEvaluationAggregator(new PushSoftScoringAdapter(new ScoringEngine(new MetricNormalizationService(),
            new MetricAggregationService(), new HardGateEvaluator(thresholds), thresholds,
            new VerdictResolver(BigDecimal.valueOf(80), BigDecimal.valueOf(65), BigDecimal.ZERO))));
        var consumer = new PushDeterministicEvaluationService(artifacts, parser, contexts, evaluations, evaluations,
            new PostgresPushEvaluationControlRepository(db, tx), hasher, new PushDeterministicRuleEngine(List.of(new PushUnresolvedPlaceholderRule(),
            new PushUnicodeIntegrityRule(), new PushConfirmedPiiRule(), new PushSecretExposureRule(), new PushPiiCandidateRule())),
            aggregator, semantic, new PostgresPushReferenceSnapshotRepository(db, mapper), new PushReferenceEvaluationEngine());
        String fixed = owner.sql("SELECT pg_get_functiondef('public.promote_push_evaluation_batch(uuid)'::regprocedure) AS definition")
            .map((row, metadata) -> row.get("definition", String.class)).one().block(WAIT);
        String predicate = "target.user_id_hmac IS NOT DISTINCT FROM (projected.item ->> 'userIdHmac')";
        assertThat(fixed).contains(predicate);
        var evaluating = NativeGoldenControlRowConsumerFixture.claim(queue, db, parent.operationalRunId());
        try {
            owner.sql(fixed.replace(predicate, "target.user_id_hmac = projected.item ->> 'userIdHmac'")).fetch().rowsUpdated().block(WAIT);
            assertThatThrownBy(() -> consumer.process(evaluating).block(WAIT)).hasMessageContaining("DETERMINISTIC_EVALUATION_FAILED");
        } finally {
            owner.sql(fixed).fetch().rowsUpdated().block(WAIT);
        }
        verifyNoInteractions(semantic);
        assertThat(count(db, "SELECT count(*) AS n FROM push_row_evaluations WHERE source_run_id=:id", parent.operationalRunId())).isZero();
        assertThat(count(owner, "SELECT count(*) AS n FROM push_evaluation_batch_staging WHERE run_id=:id AND row_count=120", parent.operationalRunId())).isOne();
        assertThat(queue.fail(evaluating, "DETERMINISTIC_EVALUATION_FAILED", Instant.now()).block(WAIT)).isTrue();
    }

    private static long count(DatabaseClient db, String sql, UUID id) {
        return db.sql(sql).bind("id", id).map((row, metadata) -> row.get("n", Long.class)).one().block(WAIT);
    }

    private static String planHash(DatabaseClient db, UUID id) {
        return db.sql("SELECT encode(digest(run_plan::text,'sha256'),'hex') AS hash FROM push_quality_dataset_test_runs WHERE id=:id")
            .bind("id", id).map((row, metadata) -> row.get("hash", String.class)).one().block(WAIT);
    }

    private static String proofMetadata(DatabaseClient db, UUID control) {
        return db.sql("""
            SELECT jsonb_build_object('control',c.state,'controlFailure',c.failure_code,'attempt',c.attempt_number,'limit',a.maximum_attempts,
             'pipeline',p.status,'pipelineCompleted',p.completed_at IS NOT NULL,'datasetStage',pd.status,'datasetFailure',pd.failure_code,'golden',g.status,
             'test',t.status,'items',t.item_count,'completed',t.completed_item_count,'testCompleted',t.completed_at IS NOT NULL,
             'purpose',t.run_plan->>'launchPurpose','mechanism',t.run_plan->'admissionDependencies'->>'mechanism',
             'manifest',t.run_plan->'admissionDependencies'->'inference'->>'manifestVersion',
             'unobserved',coalesce(t.run_plan->'admissionDependencies'->'inference'->'runtimeObservation','null'::jsonb)='null'::jsonb,
             'audit',o.status,'auditFailure',o.failure_code,'processed',o.processed_rows,'promptUnpinned',o.input_snapshot_json->'semanticVersions'->>'promptVersion' IS NULL,
             'job',j.status,'checkpoint',j.checkpoint_row_number,'leaseExpired',coalesce(j.lease_expires_at,clock_timestamp())<=clock_timestamp(),
             'revisionItems',v.item_count,'contamination',v.contamination_status,'stagingCount',s.row_count,'stagingPrevious',s.previous_checkpoint,'stagingNext',s.next_checkpoint,
             'stagingRows',jsonb_array_length(s.payload_json->'rows'),'stagingLive',s.expires_at>clock_timestamp(),
             'rows',(SELECT count(*) FROM push_evaluation_rows r WHERE r.run_id=o.id),
             'untouchedRows',(SELECT count(*) FROM push_evaluation_rows r WHERE r.run_id=o.id AND r.user_id_hmac IS NULL AND r.origin_row_id IS NOT NULL AND r.initial_row_evaluation_id IS NULL AND r.latest_row_evaluation_id IS NULL),
             'matchingRows',(SELECT count(*) FROM jsonb_array_elements(s.payload_json->'rows') x JOIN push_evaluation_rows r ON r.id=(x->>'rowId')::uuid AND r.run_id=o.id AND r.origin_row_id=(x->>'originRowId')::uuid AND r.content_hash=x->>'contentHash' AND r.user_id_hmac IS NULL AND x->>'userIdHmac' IS NULL),
             'accepted',(SELECT count(*) FROM push_quality_golden_native_control_members m WHERE m.control_id=c.id AND m.item_id IS NOT NULL),
             'pending',(SELECT count(*) FROM push_quality_golden_native_control_packets b WHERE b.control_id=c.id AND NOT b.applied),
             'evaluations',(SELECT count(*) FROM push_row_evaluations e WHERE e.source_run_id=o.id),
             'semanticBatches',(SELECT count(*) FROM push_semantic_batches b WHERE b.run_id=o.id),
             'semanticAttempts',(SELECT count(*) FROM push_semantic_stage_attempts b WHERE b.run_id=o.id),
             'budgetReservations',(SELECT count(*) FROM push_semantic_budget_reservations b WHERE b.run_id=o.id),
             'promotions',(SELECT count(*) FROM push_evaluation_batch_promotions b WHERE b.run_id=o.id))::text AS metadata
            FROM push_quality_golden_native_controls c JOIN push_quality_golden_native_admissions a ON a.run_id=c.run_id
            JOIN push_quality_golden_pipeline_runs p ON p.id=c.run_id
            JOIN push_quality_golden_pipeline_run_datasets pd ON pd.run_id=c.run_id AND pd.golden_dataset_id=c.golden_dataset_id
            JOIN push_quality_golden_datasets g ON g.id=c.golden_dataset_id
            JOIN push_quality_dataset_test_runs t ON t.id=c.test_run_id JOIN push_evaluation_runs o ON o.id=t.operational_run_id
            JOIN push_evaluation_jobs j ON j.run_id=o.id JOIN push_evaluator_quality_dataset_revision_evidence v ON v.id=c.revision_id
            LEFT JOIN push_evaluation_batch_staging s ON s.run_id=o.id WHERE c.id=:id
            """).bind("id", control).map((row, metadata) -> row.get("metadata", String.class)).one().block(WAIT);
    }
}
