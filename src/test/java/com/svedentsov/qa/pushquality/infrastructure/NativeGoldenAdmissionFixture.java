package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * One scoped database admission through real native bootstrap, provider, annotation and readiness. No dataset files.
 */
final class NativeGoldenAdmissionFixture {
    private static final Duration WAIT = Duration.ofMinutes(3);

    static void run(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper, PushProjectScopeAuthorizer projects,
                    PermissionDecisionService permissions, UUID project, UUID program, UUID dataset, int sourceCount, boolean materialize, boolean controlGeneration, boolean controlMismatch,
                    boolean resumeReady, DatabaseClient owner, String controlRecovery, boolean rowConsumer) throws Exception {
        var admissions = new PostgresPushGoldenNativeAdmissionRepository(db);
        var runs = new PostgresPushGoldenPipelineRunRepository(db, tx);
        var settings = new PostgresPushGoldenInferenceSettingsRepository(db, tx);
        var stageStates = new PostgresPushGoldenPipelineStageStateRepository(db, tx);
        var admission = new PushGoldenNativeAdmissionService(projects, permissions, admissions, runs, settings, stageStates, mapper, tx,
            "native-admission-node", new PushGoldenNativeAdmissionPort.Policy(32768, 8192, 15, 10, 5));
        String evaluatorCode = db.sql("SELECT evaluator_code FROM push_quality_golden_datasets WHERE id=:dataset")
            .bind("dataset", dataset).map((row, ignored) -> row.get("evaluator_code", String.class)).one().block(WAIT);
        var evaluatorSettings = new PostgresPushEvaluatorLlmSettingsRepository(db, tx);
        long evaluatorRevision = evaluatorSettings.findEvaluator(project, evaluatorCode).map(PushEvaluatorLlmSettingsPort.SavedSettings::revision)
            .defaultIfEmpty(0L).block(WAIT);
        evaluatorSettings.appendEvaluator(project, evaluatorCode, evaluatorRevision,
            new PushEvaluatorLlmSettingsPort.Values(PushLlmProvider.OLLAMA, "fixture-evaluator:99b", new BigDecimal("0.91")), true,
            "native-admission-fixture").block(WAIT);
        String key = "native-admission-" + UUID.randomUUID();
        var starts = Mono.zip(admission.start(project, program, key), admission.start(project, program, key)).block(WAIT);
        var run = starts.getT1();
        assertThat(starts.getT2().id()).isEqualTo(run.id());
        assertThat(starts.getT1().idempotentReplay() ^ starts.getT2().idempotentReplay()).isTrue();
        assertThat(count(db, "push_quality_golden_native_targets", run.id())).isEqualTo(1);
        assertThat(count(db, "push_quality_golden_inference_settings", run.id())).isEqualTo(5);
        assertThat(count(db, "push_quality_golden_native_setting_origins", run.id())).isEqualTo(5);
        assertThat(db.sql("""
            SELECT count(*) AS n
              FROM push_quality_golden_inference_settings s
              JOIN push_quality_golden_native_setting_origins o
                ON o.run_id=s.run_id AND o.golden_dataset_id=s.golden_dataset_id AND o.role=s.role
              JOIN push_quality_golden_dataset_participants p
                ON p.golden_dataset_id=s.golden_dataset_id AND p.project_id=s.project_id
               AND p.participant_role=s.role AND p.ai_principal_grant_id=s.principal_grant_id AND p.revoked_at IS NULL
              JOIN push_quality_golden_ai_principal_grants g
                ON g.id=p.ai_principal_grant_id AND g.project_id=p.project_id AND g.revoked_at IS NULL
             WHERE s.run_id=:run AND s.provider=g.provider AND s.model=g.model AND s.temperature=0
               AND o.settings_source='ROLE_DECLARATION' AND o.project_revision=0 AND o.evaluator_revision=0
            """).bind("run", run.id()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(5);
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_inference_settings WHERE run_id=:run AND model=:model")
            .bind("run", run.id()).bind("model", "fixture-evaluator:99b").map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
        assertThat(count(db, "push_quality_golden_pipeline_import_bindings", run.id())).isEqualTo(1);
        assertThat(count(db, "push_quality_golden_pipeline_source_bindings", run.id())).isEqualTo(sourceCount);
        assertThat(count(db, "push_quality_golden_pipeline_stage_attempts", run.id())).isEqualTo(2);
        assertThat(db.sql("""
            SELECT count(*) AS n FROM push_quality_golden_pipeline_stage_attempts
             WHERE run_id=:run AND state='SUCCEEDED' AND stage IN ('SOURCE','IMPORT')
            """).bind("run", run.id()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(2);
        assertThatThrownBy(() -> admission.start(project, program, "conflicting-native-" + UUID.randomUUID()).block(WAIT))
            .isInstanceOf(PushQualityFailure.class);
        var annotations = new PostgresPushGoldenDatasetAnnotationRepository(db, mapper, tx);
        var previousWave = annotations.findCurrentWave(project, dataset).block(WAIT);
        if (resumeReady) assertThat(previousWave.status()).isEqualTo("READY");
        else assertThat(previousWave).isNull();
        var calls = new AtomicInteger();
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.setExecutor(executor);
        http.createContext("/api/chat", exchange -> {
            calls.incrementAndGet();
            try {
                var body = mapper.readTree(exchange.getRequestBody().readAllBytes());
                var prompt = mapper.readTree(body.path("messages").path(1).path("content").asText());
                if (prompt.path("role").asText().equals("QA_LEAD")) {
                    if (body.path("format").findValues("maxLength").stream().anyMatch(value -> value.asInt() > 2000)) {
                        byte[] rejected = mapper.writeValueAsBytes(Map.of("error", "UNPROVEN".equals(controlRecovery)
                            ? "Uncertain technical provider failure" : "failed to load model vocabulary required for format"));
                        exchange.getResponseHeaders().set("Content-Type", "application/json");
                        exchange.sendResponseHeaders(500, rejected.length);
                        exchange.getResponseBody().write(rejected);
                        return;
                    }
                    assertThat(prompt.path("independence").path("mainSourceIncluded").asBoolean(true)).isFalse();
                    assertThat(prompt.path("independence").path("reviewerVotesIncluded").asBoolean(true)).isFalse();
                    assertThat(prompt.path("evaluator").path("profileDecisionPolicy").isObject()).isTrue();
                    assertThat(prompt.has("cases")).isFalse();
                    var rows = mapper.createArrayNode();
                    for (var requested : prompt.path("requestedCases")) {
                        int index = Integer.parseInt(requested.path("caseId").asText().substring("control_".length())) - 1;
                        var input = controlInput(index, new UUID(0, index + 1));
                        rows.addObject().put("caseId", requested.path("caseId").asText()).put("title", input.title()).put("body", input.body())
                            .put("insightTitle", input.insightTitle()).put("insightDescription", input.insightDescription())
                            .put("label", requested.path("expectedVerdict").asText()).put("rationale", "Independent technical control generation.");
                    }
                    byte[] response = mapper.writeValueAsBytes(Map.of("model", body.path("model").asText(), "done", true, "done_reason", "stop",
                        "prompt_eval_count", 40, "eval_count", 25, "message", Map.of("role", "assistant", "content", mapper.createObjectNode().set("rows", rows).toString())));
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    return;
                }
                var decisions = mapper.createArrayNode();
                int ordinal = 0;
                for (var item : prompt.path("cases")) {
                    boolean positive = (ordinal++ % 2 == 0) != (!materialize && prompt.path("role").asText().equals("REVIEWER_B"));
                    decisions.addObject().put("caseId", item.path("caseId").asText()).put("label", positive ? "PASS" : "FAIL")
                        .put("rationale", "Technical role decision.");
                }
                byte[] response = mapper.writeValueAsBytes(Map.of("model", body.path("model").asText(), "done", true, "done_reason", "stop",
                    "prompt_eval_count", 40, "eval_count", 25, "message", Map.of("role", "assistant", "content",
                        mapper.createObjectNode().set("decisions", decisions).toString())));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally {
                exchange.close();
            }
        });
        http.start();
        try {
            var waves = new PostgresPushGoldenReviewWaveRepository(db, tx);
            var queue = new PostgresPushGoldenNativeWorkerRepository(db, tx);
            var inference = new PostgresPushGoldenInferenceRepository(db, tx);
            var protocol = new PushGoldenInferenceProtocol();
            var packetProtocol = new PushGoldenReviewPacketProtocol(mapper);
            var packets = new PostgresPushGoldenReviewPacketRepository(db, tx, inference, annotations, protocol, packetProtocol);
            var artifacts = new PostgresPushQualityDatasetArtifactStore(db);
            var lifecycle = new PushGoldenDatasetAnnotationService(projects, permissions, annotations, artifacts, mapper);
            var planner = new PushGoldenReviewPacketPlanner(new PostgresPushGoldenReviewPlanningRepository(db),
                new PostgresPushGoldenAiAuthorityRepository(db, mapper, tx), settings, waves, artifacts,
                new PostgresPushProjectDictionaryRepository(db, mapper, new PushProjectDictionaryCodec(), tx), packetProtocol, protocol, mapper);
            var transport = new HttpPushGoldenInferenceTransport(WebClient.builder(), "http://127.0.0.1:" + http.getAddress().getPort(), "LOCAL_AI");
            var packetExecutor = new PushGoldenReviewPacketExecutor(packets, new PushGoldenInferenceService(inference, transport, protocol));
            var coordinator = new PushGoldenReviewWaveCoordinator(waves, planner, packets, packetExecutor, inference, protocol);
            var readiness = new PushGoldenNativeReadinessService(waves, settings, annotations, lifecycle, tx);
            var bootstrap = new PushGoldenNativeWaveBootstrap(admissions, admissions, queue, annotations, lifecycle, settings, waves, tx);
            var materializations = materializations(db, tx, mapper, projects, permissions, queue);
            var controls = NativeGoldenControlFixture.create(db, tx, mapper, projects, permissions, planner, protocol, transport);
            var workflow = new PushGoldenNativeStageWorkflow(stageStates, new PostgresPushGoldenPipelineStageEvidenceRepository(db),
                coordinator, readiness, bootstrap, materializations, controls.service(), new PostgresPushGoldenDatasetReleaseRepository(db, mapper, tx));
            var worker = new PushGoldenNativeWorkerProcessor(queue, stageStates, workflow, "native-admission-node",
                Duration.ofSeconds(90), Duration.ofSeconds(10));
            assertThat(calls.get()).isZero();
            if (resumeReady)
                verifyFailedMaterializationRecovery(owner, db, worker, runs, project, run.id(), dataset, calls);
            if (resumeReady && previousWave.waveNumber() > 1)
                verifyIncorrectReleaseOrderRejected(owner, db, worker, runs, project, run.id(), dataset, calls);
            assertThat(worker.processNext().block(WAIT)).isTrue();
            var current = runs.find(project, run.id()).block(WAIT);
            if (materialize) {
                assertThat(current.stage()).isEqualTo("MATERIALIZE");
                assertThat(current.status()).isEqualTo("RUNNING");
                assertThat(current.sourceItemCount()).isEqualTo(sourceCount);
                assertThat(current.stageCompleted()).isEqualTo(1);
                assertThat(current.stageRequired()).isEqualTo(1);
                assertThat(calls.get()).isEqualTo(resumeReady ? 0 : 24);
                var release = new PostgresPushGoldenDatasetReleaseRepository(db, mapper, tx);
                var candidate = release.findContext(project, dataset).block(WAIT);
                assertThat(candidate.candidateId()).isNotNull();
                assertThat(candidate.status()).isEqualTo("READY_TO_PUBLISH");
                assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_ai_control_evidence WHERE golden_dataset_id=:id")
                    .bind("id", dataset).map((row, meta) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
                assertThat(candidate.publishedAt()).isNull();
                assertThat(db.sql("SELECT count(*) AS n FROM push_quality_dataset_revision_items WHERE revision_id=:revision")
                    .bind("revision", candidate.revisionId()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(sourceCount);
                assertThat(db.sql("SELECT max(ordinal)-min(ordinal)+1=count(*) AND min(ordinal)=1 AS contiguous FROM push_quality_dataset_revision_items WHERE revision_id=:revision")
                    .bind("revision", candidate.revisionId()).map((row, ignored) -> row.get("contiguous", Boolean.class)).one().block(WAIT)).isTrue();
                var wave = annotations.findCurrentWave(project, dataset).block(WAIT);
                var work = new PushGoldenNativeWorkerPort.Work(new PushGoldenInferencePort.Lease(project, program, current.id(),
                    current.workerId(), current.fencingToken(), current.fenceGeneration()), dataset, resumeReady ? null : wave.id());
                reactor.core.publisher.Flux.range(0, 4).flatMap(index -> resumeReady
                    ? materializations.resumePrepared(work) : materializations.materialize(work, wave.id()), 4).then().block(WAIT);
                assertThat(release.findContext(project, dataset).block(WAIT).candidateId()).isEqualTo(candidate.candidateId());
                assertThat(queue.claimNext("native-admission-node", Duration.ofSeconds(90)).block(WAIT)).isNotNull();
                assertThat(calls.get()).isEqualTo(resumeReady ? 0 : 24);
                assertThat(admission.start(project, program, key).block(WAIT).idempotentReplay()).isTrue();
                if (resumeReady) {
                    assertThat(wave.id()).isEqualTo(previousWave.id());
                    assertThat(count(db, "push_quality_golden_wave_executions", run.id())).isZero();
                    assertThat(count(db, "push_quality_golden_inference_operations", run.id())).isZero();
                    var checkpoint = admissions.pending(work.lease(), dataset).block(WAIT).target().checkpoint();
                    assertThat(checkpoint.readyWaveId()).isEqualTo(previousWave.id());
                    assertThat(checkpoint.failureCode()).isNull();
                    assertThatThrownBy(() -> db.sql("UPDATE push_quality_golden_native_targets SET ready_wave_id=NULL WHERE run_id=:run")
                        .bind("run", run.id()).fetch().rowsUpdated().block(WAIT)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
                }
                if (rowConsumer) NativeGoldenControlRowConsumerFixture.verify(controls, db, tx, mapper, work, calls);
                else if (controlRecovery != null && controlRecovery.startsWith("EXECUTION"))
                    NativeGoldenControlExecutionRecoveryFixture.verify(controls, db, owner, tx, mapper, work, calls, admission,
                        "EXECUTION_DRAFT".equals(controlRecovery) ? "DRAFT_READY" : "START_READY");
                else if (controlRecovery != null && controlRecovery.startsWith("PUBLICATION_FORK:"))
                    NativeGoldenControlFixture.verifyPublicationCrash(controls, db, mapper, work, calls,
                        controlRecovery.substring("PUBLICATION_FORK:".length()));
                else if (controlRecovery != null)
                    NativeGoldenControlRecoveryFixture.verify(controls, db, tx, mapper, work, calls, admission, worker,
                        "PROVEN".equals(controlRecovery));
                else if (controlGeneration)
                    NativeGoldenControlFixture.verifyGeneration(controls, db, mapper, work, calls, controlMismatch, 36, 12);
                if (controlGeneration && controlMismatch) {
                    int completedCalls = calls.get();
                    long runsBefore = pipelineRunCount(db, project, program);
                    assertNoRunnableTargets(admission, project, program, "preserve-negative-control-" + UUID.randomUUID());
                    assertThat(pipelineRunCount(db, project, program)).isEqualTo(runsBefore);
                    assertThat(worker.processNext().block(WAIT)).isFalse();
                    assertThat(calls.get()).isEqualTo(completedCalls);
                }
                return;
            }
            assertThat(current.stage()).isEqualTo("READINESS");
            assertThat(current.sourceItemCount()).isEqualTo(sourceCount);
            assertThat(current.packetCount()).isEqualTo(36);
            assertThat(calls.get()).isEqualTo(36);
            if (sourceCount > 120) {
                var next = annotations.findCurrentWave(project, dataset).block(WAIT);
                assertThat(next.waveNumber()).isEqualTo(2);
                assertThat(next.status()).isEqualTo("LABELING");
                assertThat(current.stageCompleted()).isEqualTo(1);
                assertThat(current.stageRequired()).isEqualTo(2);
                UUID first = db.sql("SELECT id FROM push_quality_golden_dataset_waves WHERE golden_dataset_id=:dataset AND wave_number=1")
                    .bind("dataset", dataset).map((row, ignored) -> row.get("id", UUID.class)).one().block(WAIT);
                var oldWork = new PushGoldenNativeWorkerPort.Work(new PushGoldenInferencePort.Lease(project, program, current.id(),
                    current.workerId(), current.fencingToken(), current.fenceGeneration()), dataset, first);
                reactor.core.publisher.Flux.range(0, 4).flatMap(index -> bootstrap.advance(oldWork, first), 4).then().block(WAIT);
                assertThat(annotations.findCurrentWave(project, dataset).block(WAIT).id()).isEqualTo(next.id());
                assertThat(calls.get()).isEqualTo(36);
                // A premature exhaustion cannot be forged even with runtime INSERT privileges.
                assertThatThrownBy(() -> admissions.recordReadinessExhaustion(oldWork.lease(), dataset, next.id(),
                    "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED").block(WAIT))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
                for (int wave = 2; wave <= 9; wave++) {
                    assertThat(worker.processNext().block(WAIT)).isTrue();
                    current = runs.find(project, run.id()).block(WAIT);
                    assertThat(current.stageCompleted()).isEqualTo(wave);
                    assertThat(current.stageRequired()).isEqualTo(wave == 9 ? 9 : wave + 1);
                }
                assertThat(db.sql("SELECT count(DISTINCT source_item_id) AS n FROM push_quality_golden_dataset_annotation_units WHERE golden_dataset_id=:dataset")
                    .bind("dataset", dataset).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(600);
            }
            assertThat(annotations.findCurrentWave(project, dataset).block(WAIT).status()).isEqualTo("INSUFFICIENT_EVIDENCE");
            assertThat(current.status()).isEqualTo("FAILED");
            assertThat(current.completedAt()).isNotNull();
            assertThat(current.datasets().getFirst().status()).isEqualTo("FAILED");
            assertThat(current.datasets().getFirst().failureCode()).isEqualTo(sourceCount > 120
                ? "GOLDEN_MAXIMUM_INDEPENDENT_EVIDENCE_EXHAUSTED" : "GOLDEN_INDEPENDENT_SOURCE_EXHAUSTED");
            assertThat(count(db, "push_quality_golden_native_readiness_exhaustions", run.id())).isEqualTo(1);
            assertThat(calls.get()).isEqualTo(sourceCount * 3 / 10);
            assertThat(worker.processNext().block(WAIT)).isFalse();
            var replay = admission.start(project, program, key).block(WAIT);
            assertThat(replay.id()).isEqualTo(run.id());
            assertThat(replay.configurationFingerprint()).isEqualTo(run.configurationFingerprint());
            assertThat(replay.fenceGeneration()).isEqualTo(current.fenceGeneration());
            assertThat(replay.idempotentReplay()).isTrue();
            assertThat(calls.get()).isEqualTo(sourceCount * 3 / 10);
            assertThat(count(db, "push_quality_golden_native_targets", run.id())).isEqualTo(1);
            // A fresh key must preserve the terminal fact without creating a duplicate run or repeating work.
            long runsBefore = pipelineRunCount(db, project, program);
            assertNoRunnableTargets(admission, project, program, "preserve-terminal-" + UUID.randomUUID());
            assertThat(pipelineRunCount(db, project, program)).isEqualTo(runsBefore);
            assertThat(worker.processNext().block(WAIT)).isFalse();
            assertThat(calls.get()).isEqualTo(sourceCount * 3 / 10);
        } finally {
            http.stop(0);
            executor.shutdownNow();
            // This bounded technical scenario intentionally stops before later phases; do not leak runnable work into another test.
            db.sql("""
                UPDATE push_quality_golden_pipeline_runs SET status='CANCELLED',completed_at=clock_timestamp(),
                    updated_at=clock_timestamp(),revision=revision+1 WHERE id=:id AND status='RUNNING'
                """).bind("id", run.id()).fetch().rowsUpdated().block(WAIT);
        }
    }

    private static long count(DatabaseClient database, String table, UUID run) {
        return database.sql("SELECT count(*) AS n FROM " + table + " WHERE " + (table.equals("push_quality_golden_inference_operations") ? "original_run_id" : "run_id") + "=:run").bind("run", run)
            .map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT);
    }

    private static long pipelineRunCount(DatabaseClient database, UUID project, UUID program) {
        return database.sql("SELECT count(*) AS n FROM push_quality_golden_pipeline_runs WHERE project_id=:project AND program_id=:program")
            .bind("project", project).bind("program", program).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT);
    }

    private static void assertNoRunnableTargets(PushGoldenNativeAdmissionService admission, UUID project, UUID program, String key) {
        assertThatThrownBy(() -> admission.start(project, program, key).block(WAIT)).isInstanceOfSatisfying(PushQualityFailure.class, error -> {
            assertThat(error.kind()).isEqualTo(PushQualityFailure.FailureKind.CONFLICT);
            assertThat(error.code()).isEqualTo("GOLDEN_NATIVE_NO_RUNNABLE_TARGETS");
        });
    }

    private static void verifyFailedMaterializationRecovery(DatabaseClient owner, DatabaseClient db, PushGoldenNativeWorkerProcessor worker,
                                                            PushGoldenPipelineRunPort runs, UUID project, UUID run, UUID dataset, AtomicInteger calls) {
        owner.sql("""
            CREATE FUNCTION fixture_native_ready_materialization_failure() RETURNS TRIGGER LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'GOLDEN_NATIVE_TEST_MATERIALIZATION_FAULT' USING ERRCODE='23514'; END $$
            """).fetch().rowsUpdated().block(WAIT);
        owner.sql("""
            CREATE TRIGGER z_fixture_native_ready_materialization_failure BEFORE INSERT ON push_quality_golden_dataset_release_candidates
            FOR EACH ROW EXECUTE FUNCTION fixture_native_ready_materialization_failure()
            """).fetch().rowsUpdated().block(WAIT);
        try {
            assertThat(worker.processNext().block(WAIT)).isFalse();
            var failed = runs.find(project, run).block(WAIT);
            assertThat(failed.failureCode()).isEqualTo("GOLDEN_NATIVE_TEST_MATERIALIZATION_FAULT");
            assertThat(failed.datasets().getFirst().failureCode()).isEqualTo("GOLDEN_NATIVE_TEST_MATERIALIZATION_FAULT");
            assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_release_candidates WHERE golden_dataset_id=:dataset")
                .bind("dataset", dataset).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
            assertThat(calls.get()).isZero();
        } finally {
            owner.sql("DROP TRIGGER z_fixture_native_ready_materialization_failure ON push_quality_golden_dataset_release_candidates")
                .fetch().rowsUpdated().block(WAIT);
            owner.sql("DROP FUNCTION fixture_native_ready_materialization_failure()").fetch().rowsUpdated().block(WAIT);
        }
        // Advance only the disposable database's scheduler clock; do not sleep or alter immutable corpus/readiness facts.
        db.sql("UPDATE push_quality_golden_native_dataset_dispatch SET next_attempt_at=clock_timestamp() WHERE run_id=:run")
            .bind("run", run).fetch().rowsUpdated().block(WAIT);
        db.sql("UPDATE push_quality_golden_native_run_dispatch SET next_attempt_at=clock_timestamp() WHERE run_id=:run")
            .bind("run", run).fetch().rowsUpdated().block(WAIT);
    }

    private static void verifyIncorrectReleaseOrderRejected(DatabaseClient owner, DatabaseClient db, PushGoldenNativeWorkerProcessor worker,
                                                            PushGoldenPipelineRunPort runs, UUID project, UUID run, UUID dataset, AtomicInteger calls) {
        owner.sql("""
            CREATE FUNCTION fixture_native_incorrect_release_order() RETURNS TRIGGER LANGUAGE plpgsql AS $$
            BEGIN NEW.ordinal := NEW.ordinal+1000; RETURN NEW; END $$
            """).fetch().rowsUpdated().block(WAIT);
        owner.sql("""
            CREATE TRIGGER z_fixture_native_incorrect_release_order BEFORE INSERT ON push_quality_dataset_revision_items
            FOR EACH ROW EXECUTE FUNCTION fixture_native_incorrect_release_order()
            """).fetch().rowsUpdated().block(WAIT);
        try {
            assertThat(worker.processNext().block(WAIT)).isFalse();
            assertThat(runs.find(project, run).block(WAIT).failureCode()).isEqualTo("GOLDEN_RELEASE_EXECUTABLE_LINEAGE_MISMATCH");
            assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_release_candidates WHERE golden_dataset_id=:dataset")
                .bind("dataset", dataset).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
            assertThat(calls.get()).isZero();
        } finally {
            owner.sql("DROP TRIGGER z_fixture_native_incorrect_release_order ON push_quality_dataset_revision_items").fetch().rowsUpdated().block(WAIT);
            owner.sql("DROP FUNCTION fixture_native_incorrect_release_order()").fetch().rowsUpdated().block(WAIT);
        }
        db.sql("UPDATE push_quality_golden_native_dataset_dispatch SET next_attempt_at=clock_timestamp() WHERE run_id=:run")
            .bind("run", run).fetch().rowsUpdated().block(WAIT);
        db.sql("UPDATE push_quality_golden_native_run_dispatch SET next_attempt_at=clock_timestamp() WHERE run_id=:run")
            .bind("run", run).fetch().rowsUpdated().block(WAIT);
    }

    static PushGoldenNativeMaterializationService materializations(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper,
                                                                   PushProjectScopeAuthorizer projects, PermissionDecisionService permissions, PushGoldenNativeWorkerPort workers) {
        var releases = new PostgresPushGoldenDatasetReleaseRepository(db, mapper, tx);
        var service = new PushGoldenDatasetReleaseService(projects, permissions, new PostgresPushQualityDatasetArtifactStore(db),
            new PostgresPushGoldenDatasetRepository(db, mapper, tx), releases, mapper);
        return new PushGoldenNativeMaterializationService(new PostgresPushGoldenNativeAdmissionRepository(db),
            new PostgresPushGoldenReviewWaveRepository(db, tx), new PostgresPushGoldenDatasetAnnotationRepository(db, mapper, tx),
            new PostgresPushGoldenInferenceSettingsRepository(db, tx), releases, service, workers, tx);
    }

    static void scheduling(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper, UUID project, UUID program, UUID actor) {
        var projects = org.mockito.Mockito.mock(PushProjectScopeAuthorizer.class);
        var permissions = org.mockito.Mockito.mock(PermissionDecisionService.class);
        org.mockito.Mockito.when(projects.requireProjectAccess(project)).thenReturn(Mono.just(
            new com.svedentsov.qa.pushquality.application.port.identity.PushActor(actor.toString(), java.util.Optional.ofNullable("native-scheduling"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.SERVER_FIXED)));
        org.mockito.Mockito.when(permissions.require(org.mockito.ArgumentMatchers.anyString())).thenReturn(Mono.empty());
        var runs = new PostgresPushGoldenPipelineRunRepository(db, tx);
        var admission = new PushGoldenNativeAdmissionService(projects, permissions, new PostgresPushGoldenNativeAdmissionRepository(db), runs,
            new PostgresPushGoldenInferenceSettingsRepository(db, tx),
            new PostgresPushGoldenPipelineStageStateRepository(db, tx), mapper, tx,
            "native-scheduling-node", new PushGoldenNativeAdmissionPort.Policy(32768, 8192, 15, 10, 5));
        var run = admission.start(project, program, "native-scheduling-" + program).block(WAIT);
        try {
            assertThat(run.datasets()).hasSize(2);
            assertThat(count(db, "push_quality_golden_native_dataset_dispatch", run.id())).isEqualTo(2);
            assertThat(count(db, "push_quality_golden_inference_settings", run.id())).isEqualTo(10);
            var worker = new PostgresPushGoldenNativeWorkerRepository(db, tx);
            var first = worker.claimNext("native-scheduling-node", Duration.ofSeconds(90)).block(WAIT);
            assertThat(first).isNotNull();
            worker.defer(first, "GOLDEN_TECHNICAL_DATASET_DELAY", Duration.ofMinutes(5)).block(WAIT);
            var second = worker.claimNext("native-scheduling-node", Duration.ofSeconds(90)).block(WAIT);
            assertThat(second).isNotNull();
            assertThat(second.goldenDatasetId()).isNotEqualTo(first.goldenDatasetId());
            assertThat(second.lease().runId()).isEqualTo(first.lease().runId());
            assertThat(worker.claimNext("competing-native-node", Duration.ofSeconds(90)).block(WAIT)).isNull();
            worker.renewAndProject(second, Duration.ofSeconds(90)).block(WAIT);
            var current = runs.find(project, run.id()).block(WAIT);
            assertThat(current.status()).isEqualTo("RUNNING");
            assertThat(current.sourceItemCount()).isEqualTo(240);
            assertThat(current.datasets().stream().filter(value -> value.goldenDatasetId().equals(first.goldenDatasetId())).findFirst().orElseThrow().failureCode())
                .isEqualTo("GOLDEN_TECHNICAL_DATASET_DELAY");
            assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_inference_operations WHERE original_run_id=:run")
                .bind("run", run.id()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
        } finally {
            db.sql("""
                UPDATE push_quality_golden_pipeline_runs SET status='CANCELLED',completed_at=clock_timestamp(),
                    updated_at=clock_timestamp(),revision=revision+1 WHERE id=:id AND status='RUNNING'
                """).bind("id", run.id()).fetch().rowsUpdated().block(WAIT);
        }
    }

    static PushInput controlInput(int index, UUID itemId) {
        String[] subjects = {"Архивариус", "Керамист", "Ботаник", "Переплётчик", "Орнитолог",
            "Картограф", "Реставратор", "Стеклодув", "Палеонтолог", "Каллиграф", "Метеоролог", "Гравёр"};
        String[] actions = {"готовит выставку", "открывает мастерскую", "проводит экскурсию",
            "обсуждает находку", "собирает коллекцию", "показывает инструменты", "публикует заметку",
            "представляет эскизы", "организует практикум", "приглашает слушателей"};
        String[] places = {"на чердаке музея", "в оранжерее", "на речной пристани", "у старой обсерватории",
            "в павильоне парка", "на крытой террасе", "в читальном зале", "у каменного моста",
            "в мастерской театра", "на дворе усадьбы"};
        String subject = subjects[index / actions.length];
        String action = actions[index % actions.length];
        String place = places[(index * 7 + index / actions.length) % places.length];
        return new PushInput(subject + " " + action, "Встреча состоится " + place + ".",
            "ru", "PUSH", "CONTROL_FIXTURE", itemId.toString(),
            "Афиша: " + action, subject + " ждёт участников " + place + ".", itemId.toString());
    }

}
