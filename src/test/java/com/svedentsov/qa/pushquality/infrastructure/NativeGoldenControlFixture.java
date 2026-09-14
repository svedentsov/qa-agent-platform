package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestDependencies;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushSemanticRuntimeCapabilityPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetQualityCalculator;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetRepository;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Native control through real launch/provisioning; only hardware and terminal predictions are technical boundaries.
 */
final class NativeGoldenControlFixture {
    record Components(PushGoldenNativeControlService service, PostgresPushGoldenNativeControlRepository controls,
                      PostgresPushDatasetRepository datasets, PostgresPushDatasetTestRunRepository runs,
                      PushDatasetTestRunService launches,
                      PushGoldenControlIsolationService audits, PushGoldenDatasetCorpusService corpus,
                      java.util.concurrent.atomic.AtomicReference<String> lostAcknowledgementPhase,
                      PushSemanticRuntimeCapabilityPort capabilities,
                      java.util.concurrent.atomic.AtomicBoolean unobservedAdmission,
                      java.util.function.Supplier<Components> restart) {
    }

    static Components create(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper, PushProjectScopeAuthorizer projects,
                             PermissionDecisionService permissions, PushGoldenReviewPacketPlanner reviewPlanner, PushGoldenInferenceProtocol protocol,
                             PushGoldenInferenceTransport transport) {
        var controls = new PostgresPushGoldenNativeControlRepository(db, tx);
        var journal = new PostgresPushGoldenInferenceRepository(db, tx);
        var settings = new PostgresPushGoldenInferenceSettingsRepository(db, tx);
        var authority = new PostgresPushGoldenAiAuthorityRepository(db, mapper, tx);
        var datasets = new PostgresPushDatasetRepository(db, mapper, tx);
        var lostAcknowledgementPhase = new java.util.concurrent.atomic.AtomicReference<String>();
        var runs = new PostgresPushDatasetTestRunRepository(db, mapper, tx) {
            @Override
            public <T> reactor.core.publisher.Mono<T> withProvisioningFence(java.util.UUID project, java.util.UUID run,
                                                                            java.util.function.Function<Provisioning, reactor.core.publisher.Mono<T>> action) {
                return super.withProvisioningFence(project, run, action).flatMap(value -> {
                    String interrupted = lostAcknowledgementPhase.get();
                    return value instanceof Provisioning state && state.phase().equals(interrupted)
                        && lostAcknowledgementPhase.compareAndSet(interrupted, null)
                        ? reactor.core.publisher.Mono.error(new IllegalStateException("CONTROL_TEST_LOST_PREPARED_ACK"))
                        : reactor.core.publisher.Mono.just(value);
                });
            }
        };
        var artifacts = new PostgresPushQualityDatasetArtifactStore(db);
        var golden = new PostgresPushGoldenDatasetRepository(db, mapper, tx);
        var release = new PostgresPushGoldenDatasetReleaseRepository(db, mapper, tx);
        var proofs = new PostgresPushGoldenControlIsolationRepository(db, tx);
        var corpus = new PushGoldenDatasetCorpusService(projects, permissions, golden, artifacts, new ApacheCommonsPushCsvParser(), mapper,
            new PostgresPushGoldenIsolationEvidenceRepository(db, mapper, tx));
        var audits = new PushGoldenControlIsolationService(projects, permissions, release, golden, runs, corpus, proofs, mapper, Clock.systemUTC());
        var runtime = NativeGoldenControlRuntimeFixture.create(db, tx, mapper, projects, permissions, datasets, runs, artifacts);
        var launches = runtime.launches();
        var planner = new PushGoldenNativeControlPlanner(reviewPlanner, authority, settings, protocol, mapper);
        var service = new PushGoldenNativeControlService(controls, planner, journal, new PushGoldenInferenceService(journal, transport, protocol), protocol,
            datasets, runs, launches, corpus, proofs, audits, release, new PostgresPushGoldenNativePublicationRepository(db, tx), Clock.systemUTC());
        return new Components(service, controls, datasets, runs, launches, audits, corpus, lostAcknowledgementPhase, runtime.capabilities(), runtime.unobservedAdmission(),
            () -> create(db, tx, mapper, projects, permissions, reviewPlanner, protocol, transport));
    }

    static void verifyGeneration(Components components, DatabaseClient db, ObjectMapper mapper, PushGoldenNativeWorkerPort.Work work, AtomicInteger calls,
                                 boolean mismatch, int expectedCalls, int expectedPackets) {
        var control = generateAndSeal(components, db, work, calls, expectedCalls, expectedPackets);
        verifyDecision(components, db, mapper, work, control, calls, mismatch, expectedCalls, null);
    }

    static void verifyPublicationCrash(Components components, DatabaseClient db, ObjectMapper mapper,
                                       PushGoldenNativeWorkerPort.Work work, AtomicInteger calls, String databaseUrl) {
        var control = generateAndSeal(components, db, work, calls, 36, 12);
        verifyDecision(components, db, mapper, work, control, calls, false, 36, databaseUrl);
    }

    static PushGoldenNativeControlPort.Control generateAndSeal(Components components, DatabaseClient db,
                                                               PushGoldenNativeWorkerPort.Work work, AtomicInteger calls, int expectedCalls, int expectedPackets) {
        var wait = Duration.ofMinutes(3);
        var queue = new PostgresPushGoldenNativeWorkerRepository(db, new R2dbcTransactionManager(db.getConnectionFactory()));
        // Two callers share the durable packet, not two independently generated answers.
        reactor.core.publisher.Mono.zip(components.service().advance(work), components.service().advance(work)).block(wait);
        for (int packet = 0; packet < 15; packet++) {
            var current = components.controls().find(work).block(wait);
            if (current.state().equals("ISOLATING")) break;
            queue.renewAndProject(work, Duration.ofSeconds(90)).block(wait);
            components.service().advance(work).block(wait);
        }
        var control = components.controls().find(work).block(wait);
        assertThat(control.state()).isEqualTo("ISOLATING");
        assertThat(control.accepted()).isEqualTo(120);
        assertThat(control.packetCount()).isEqualTo(expectedPackets);
        assertThat(control.testRunId()).isNull();
        assertThat(calls.get()).isEqualTo(expectedCalls);
        assertThat(components.controls().pending(control.id()).block(wait)).isNull();
        assertThat(components.datasets().listItems(work.lease().projectId(), control.datasetId()).count().block(wait)).isEqualTo(120);
        var revision = components.runs().findRevision(work.lease().projectId(), control.datasetId(), control.revisionId()).block(wait);
        assertThat(revision.itemCount()).isEqualTo(120);
        assertThat(revision.contaminationStatus()).isEqualTo(com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.UNKNOWN);
        var proof = components.audits().attest(work.lease().projectId(), work.goldenDatasetId(), control.candidateId(), control.datasetId(), control.revisionId(),
            "native-control-fixture-seal:" + control.id()).block(wait);
        assertThat(proof.status()).isEqualTo("CLEAN");
        assertThat(components.audits().attest(work.lease().projectId(), work.goldenDatasetId(), control.candidateId(), control.datasetId(), control.revisionId(),
            "native-control-fixture-seal:" + control.id()).block(wait).idempotentReplay()).isTrue();
        assertThat(calls.get()).isEqualTo(expectedCalls);
        assertThat(new PostgresPushGoldenPipelineRunRepository(db, new R2dbcTransactionManager(db.getConnectionFactory()))
            .find(work.lease().projectId(), work.lease().runId()).block(wait).status()).isEqualTo("RUNNING");
        assertThatThrownBy(() -> db.sql("UPDATE push_quality_golden_native_control_members SET attempts=attempts+1 WHERE control_id=:id AND ordinal=1")
            .bind("id", control.id()).fetch().rowsUpdated().block(wait)).hasMessageContaining("GOLDEN_NATIVE_CONTROL_MEMBER_IMMUTABLE");
        assertThatThrownBy(() -> components.controls().inTransaction(work, () -> components.controls().terminal(control.id(), null)).block(wait))
            .hasMessageContaining("GOLDEN_NATIVE_CONTROL_DECISION_REQUIRED");
        return control;
    }

    /**
     * The evaluator runtime is a deterministic test double; readiness, control and the single publisher are real services.
     */
    private static void verifyDecision(Components components, DatabaseClient db, ObjectMapper mapper, PushGoldenNativeWorkerPort.Work work,
                                       PushGoldenNativeControlPort.Control control, AtomicInteger calls, boolean mismatch, int expectedCalls, String databaseUrl) {
        var wait = Duration.ofMinutes(2);
        var scope = components.controls().scope(work).block(wait);
        var canonical = new PushEvaluatorQualityCanonicalizer(mapper);
        var tx = new R2dbcTransactionManager(db.getConnectionFactory());
        var queue = new PostgresPushGoldenNativeWorkerRepository(db, tx);
        queue.renewAndProject(work, Duration.ofSeconds(90)).block(wait);
        var release = new PostgresPushGoldenDatasetReleaseRepository(db, mapper, tx);
        var settings = new PostgresPushEvaluatorLlmSettingsRepository(db, tx);
        var before = settings.findProject(scope.projectId()).block(wait);
        settings.appendProject(scope.projectId(), before == null ? 0 : before.revision(),
            new PushEvaluatorLlmSettingsPort.Values(com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA, "control-model-pinned", new java.math.BigDecimal("0.35")),
            scope.actor().toString()).block(wait);
        String interruptedPhase = mismatch ? "DRAFT_READY" : "START_READY";
        components.lostAcknowledgementPhase().set(interruptedPhase);
        assertThatThrownBy(() -> components.service().advance(work).block(wait)).hasMessage("CONTROL_TEST_LOST_PREPARED_ACK");
        var run = components.runs().findRunByKey(scope.projectId(), scope.actor().toString(),
            PushEvaluatorQualityPolicyService.sha256Text("native-control-launch:" + control.id())).block(wait);
        assertThat(run).isNotNull();
        var runId = run.id();
        var prepared = components.runs().findProvisioning(scope.projectId(), runId).block(wait);
        assertThat(prepared.phase()).isEqualTo(interruptedPhase);
        assertThat(components.controls().find(work).block(wait).testRunId()).isNull();
        var plan = components.runs().loadRunPlan(scope.projectId(), runId).block(wait);
        var frozen = mapper.convertValue(plan.get("admissionDependencies"), PushEvaluatorTestDependencies.class);
        assertThat(frozen.evaluatorVersionId()).isEqualTo(scope.evaluatorVersionId());
        assertThat(frozen.inference().modelName()).isEqualTo("control-model-pinned");
        String startHash = prepared.start() == null ? null : canonical.sha256(prepared.start());
        var previous = settings.findProject(scope.projectId()).block(wait);
        settings.appendProject(scope.projectId(), previous == null ? 0 : previous.revision(),
            new PushEvaluatorLlmSettingsPort.Values(com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA, "not-the-frozen-model", java.math.BigDecimal.ONE),
            scope.actor().toString()).block(wait);
        var restarted = components.restart().get();
        assertThat(restarted.service().advance(work).block(wait)).isEqualTo(PushGoldenNativeControlService.Disposition.PROGRESSED);
        assertThat(restarted.service().advance(work).block(wait)).isEqualTo(PushGoldenNativeControlService.Disposition.WAITING);
        if (mismatch) org.mockito.Mockito.verify(restarted.capabilities()).inspect("control-model-pinned");
        else org.mockito.Mockito.verifyNoInteractions(restarted.capabilities());
        org.mockito.Mockito.verify(restarted.capabilities(), org.mockito.Mockito.never()).inspect("not-the-frozen-model");
        var attached = restarted.runs().findProvisioning(scope.projectId(), runId).block(wait);
        assertThat(attached.phase()).isEqualTo("ATTACHED");
        if (startHash != null) assertThat(canonical.sha256(attached.start())).isEqualTo(startHash);
        var runtime = mapper.convertValue(attached.start().inputSnapshot().get("profileRuntime"),
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot.class);
        assertThat(runtime.evaluatorInferenceManifests()).hasSize(1);
        assertThat(runtime.evaluatorInferenceManifests().values().iterator().next().manifestDigest()).isEqualTo(frozen.inference().manifestDigest());
        run = restarted.runs().findRun(scope.projectId(), runId).block(wait);
        assertThat(run.operationalRunId()).isEqualTo(prepared.operationalRunId());
        for (String table : java.util.List.of("push_evaluation_jobs", "push_semantic_execution_approvals"))
            assertThat(db.sql("SELECT count(*) AS n FROM " + table + " WHERE run_id=:id").bind("id", run.operationalRunId())
                .map((row, ignored) -> row.get("n", Long.class)).one().block(wait)).isOne();
        assertThat(restarted.controls().find(work).block(wait).testRunId()).isEqualTo(runId);
        assertThat(release.findContext(scope.projectId(), scope.goldenDatasetId()).block(wait).publishedAt()).isNull();
        var members = components.controls().members(control.id()).collectMap(PushGoldenNativeControlPort.Member::itemId, PushGoldenNativeControlPort.Member::ordinal).block(wait);
        var sealed = components.runs().loadRevisionItems(control.revisionId()).collectList().block(wait);
        var calculator = new PushDatasetQualityCalculator();
        var predictions = new java.util.ArrayList<com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction>();
        var examples = new java.util.ArrayList<PushDatasetPort.QualityExample>();
        var results = new java.util.ArrayList<PushDatasetTestRunPort.CompletedItem>();
        var completed = java.time.Instant.now();
        for (var item : sealed) {
            int ordinal = members.get(item.itemId());
            // Fixed output by requested ordinal; expected oracle is never used to manufacture a prediction.
            var decision = mismatch && ordinal == 1 ? com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision.BLOCK
                : ordinal % 2 == 1 ? com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision.PASS
                  : com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision.REVIEW;
            var prediction = new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction(item.itemId(), decision, null, java.util.List.of());
            var expectation = item.oracle().evaluatorExpectations().get(scope.evaluatorCode());
            var example = new PushDatasetPort.QualityExample(item.itemId(), expectation.decision(), expectation.minimumScore(), expectation.maximumScore(), expectation.findingCodes());
            var metrics = calculator.calculate(com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose.HELD_OUT, java.util.List.of(example), java.util.List.of(prediction)).metrics();
            examples.add(example);
            predictions.add(prediction);
            results.add(new PushDatasetTestRunPort.CompletedItem(item.itemId(), item.ordinal(),
                com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ItemStatus.COMPLETED,
                java.util.Map.of(scope.evaluatorCode(), prediction), java.util.Map.of(scope.evaluatorCode(), metrics), null, completed));
        }
        var metrics = calculator.calculate(com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose.HELD_OUT, examples, predictions).metrics();
        assertThat(metrics.exactDecisionMatches()).isEqualTo(mismatch ? 119 : 120);
        components.runs().completeRun(new PushDatasetTestRunPort.CompleteRunCommand(scope.projectId(), runId, run.revision(),
            com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus.COMPLETED,
            new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunMetrics(120, 0, java.util.Map.of(scope.evaluatorCode(), metrics)), results, completed)).block(wait);
        assertThat(db.sql("""
            SELECT (SELECT count(*) FROM push_quality_golden_dataset_readiness_assessments a
                       WHERE a.golden_dataset_id=g.id AND a.assessment_hash=g.readiness_hash AND a.status='READY') AS ready,
                   c.state AS control_state,r.status AS run_state,
                   r.run_plan->'request'->>'profilePublicationId'=p.profile_publication_id::text AS requested_publication
              FROM push_quality_golden_native_controls c
              JOIN push_quality_golden_datasets g ON g.id=c.golden_dataset_id
              JOIN push_quality_golden_programs p ON p.id=g.program_id
              JOIN push_quality_dataset_test_runs r ON r.id=c.test_run_id
             WHERE c.id=:id
            """).bind("id", control.id()).fetch().one().block(wait))
            .containsEntry("ready", 1L).containsEntry("control_state", "RUNNING")
            .containsEntry("run_state", "COMPLETED").containsEntry("requested_publication", true);
        assertThat(components.service().advance(work).block(wait)).isEqualTo(PushGoldenNativeControlService.Disposition.WAITING);
        assertThat(components.service().advance(work).block(wait)).isEqualTo(PushGoldenNativeControlService.Disposition.WAITING);
        var successorRepository = new com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushGoldenWorkingSuccessorControlRepository(db, mapper, tx);
        var successorWorker = new com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlProcessor(
            successorRepository, components.runs(), components.launches(), components.corpus(), mapper, Clock.systemUTC(), new PushGoldenWorkerIdentity());
        assertThat(successorWorker.processNext().block(wait)).isTrue();
        if (!mismatch) {
            var candidate = release.findContext(scope.projectId(), scope.goldenDatasetId()).block(wait);
            for (var revision : java.util.List.of(
                new java.util.UUID[]{candidate.datasetId(), candidate.revisionId()},
                new java.util.UUID[]{control.datasetId(), control.revisionId()})) {
                String hash = PushEvaluatorQualityPolicyService.sha256Text("native-release-contamination:" + revision[1]);
                var contaminated = components.runs().attestContamination(
                    new PushDatasetTestRunPort.ContaminationAttestationCommand(java.util.UUID.randomUUID(),
                        scope.projectId(), revision[0], revision[1],
                        com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.CONTAMINATED,
                        "NATIVE_PUBLICATION_ISOLATION_TEST", "Verify publication rejects effective contamination.",
                        scope.actor().toString(), hash, hash, java.time.Instant.now()));
                var attempt = org.springframework.transaction.reactive.TransactionalOperator.create(tx)
                    .transactional(contaminated.flatMap(changed -> {
                        assertThat(changed.contaminationStatus()).isEqualTo(
                            com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.CONTAMINATED);
                        return successorWorker.processNext();
                    }));
                assertThatThrownBy(() -> attempt.block(wait))
                    .hasStackTraceContaining("GOLDEN_WORKING_RELEASE_SCOPE_INVALID");
                assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_release_receipts WHERE golden_dataset_id=:id")
                    .bind("id", scope.goldenDatasetId()).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isZero();
                assertThat(db.sql("SELECT state FROM push_quality_golden_working_successors WHERE native_control_id=:id")
                    .bind("id", control.id()).map((row, meta) -> row.get("state", String.class)).one().block(wait)).isEqualTo("CONTROL_PASSED");
                assertThat(release.findContext(scope.projectId(), scope.goldenDatasetId()).block(wait).publishedAt()).isNull();
                assertThat(calls.get()).isEqualTo(expectedCalls);
            }
            if (databaseUrl == null) assertThat(successorWorker.processNext().block(wait)).isTrue();
            else GoldenPublicationFork.verifyCrash(db, databaseUrl, scope.goldenDatasetId());
        }
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_successors WHERE native_control_id=:id AND control_run_id=:run")
            .bind("id", control.id()).bind("run", runId).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isOne();
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_release_receipts WHERE golden_dataset_id=:id")
            .bind("id", scope.goldenDatasetId()).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isEqualTo(mismatch ? 0L : 1L);
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_dataset_test_runs WHERE dataset_id=:id")
            .bind("id", control.datasetId()).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isOne();
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_successors WHERE native_control_id=:id AND readiness_gate_id IS NULL AND native_readiness_assessment_id IS NOT NULL")
            .bind("id", control.id()).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isOne();
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_release_decisions WHERE golden_dataset_id=:id")
            .bind("id", scope.goldenDatasetId()).map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isZero();
        /*
         * The fork deliberately waits for the original native lease to expire while
         * the publication owner is recovered.  A real scheduler must reacquire the
         * pipeline lease before it can project the terminal control decision; using
         * the pre-crash Work here would (correctly) produce OWNER_FENCED.  Reclaim
         * the durable work and build a fresh component graph to model the restarted
         * JVM.  The non-fork fixture remains on the original lease.
         */
        var completionComponents = components;
        var completionWork = work;
        if (databaseUrl != null) {
            var recoveryQueue = new PostgresPushGoldenNativeWorkerRepository(db, tx);
            completionWork = recoveryQueue.claimNext("native-publication-control-recovery", Duration.ofSeconds(90)).block(wait);
            assertThat(completionWork).isNotNull();
            assertThat(completionWork.goldenDatasetId()).isEqualTo(scope.goldenDatasetId());
            completionComponents = components.restart().get();
        }
        var verdict = completionComponents.service().advance(completionWork).block(wait);
        assertThat(verdict).isEqualTo(mismatch ? PushGoldenNativeControlService.Disposition.FAILED : PushGoldenNativeControlService.Disposition.COMPLETED);
        assertThat(completionComponents.service().advance(completionWork).block(wait)).isEqualTo(verdict);
        var context = release.findContext(scope.projectId(), scope.goldenDatasetId()).block(wait);
        assertThat(context.status()).isEqualTo(mismatch ? "READY_TO_PUBLISH" : "PUBLISHED");
        var readable = new PostgresPushGoldenDatasetRepository(db, mapper, tx);
        var summary = readable.find(scope.projectId(), scope.goldenDatasetId()).block(wait);
        assertThat(summary).isNotNull();
        assertThat(summary.status()).isEqualTo(context.status());
        assertThat(summary.sourceItemCount()).isEqualTo(120);
        var publicationReader = new com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushGoldenPublicationReadRepository(db);
        var publicationView = publicationReader.find(scope.projectId(), scope.goldenDatasetId()).block(wait);
        assertThat(publicationView).isNotNull();
        assertThat(publicationView.publication()).isNotNull();
        assertThat(publicationView.publication().state()).isEqualTo(mismatch ? "CONTROL_FAILED" : "RELEASED");
        assertThat(publicationView.control().preparedItems()).isEqualTo(120);
        assertThat(publicationView.control().completedItems()).isEqualTo(120);
        var savedControlRun = db.sql("SELECT test_run_id FROM push_quality_golden_native_controls WHERE id=:id")
            .bind("id", control.id()).map((row, meta) -> row.get("test_run_id", java.util.UUID.class)).one().block(wait);
        assertThat(savedControlRun).isNotNull();
        assertThat(publicationView.publication().controlRunId()).isEqualTo(savedControlRun);
        if (mismatch) assertThat(publicationView.publishedRevisionId()).isNull();
        else
            assertThat(publicationView.publishedRevisionId()).isEqualTo(publicationView.publication().releasedRevisionId());
        assertThat(publicationReader.find(java.util.UUID.randomUUID(), scope.goldenDatasetId()).block(wait)).isNull();
        assertThat(readable.find(java.util.UUID.randomUUID(), scope.goldenDatasetId()).block(wait)).isNull();
        assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_manifests WHERE project_id=:project AND program_id=:program")
            .bind("project", scope.projectId()).bind("program", scope.programId())
            .map((row, meta) -> row.get("n", Long.class)).one().block(wait)).isZero();
        if (!mismatch) {
            var comparisons = new PostgresPushEvaluatorQualityComparisonRepository(db, tx, mapper);
            var evaluatorVersion = publicationView.publication().evaluatorVersionId();
            assertThat(comparisons.isGoldenEvidenceCompatible(scope.projectId(), publicationView.publishedRevisionId(),
                publicationView.evaluatorCode(), evaluatorVersion).block(wait)).isTrue();
            assertThat(comparisons.isGoldenEvidenceCompatible(java.util.UUID.randomUUID(), publicationView.publishedRevisionId(),
                publicationView.evaluatorCode(), evaluatorVersion).block(wait)).isFalse();
            assertThat(comparisons.isGoldenEvidenceCompatible(scope.projectId(), publicationView.publishedRevisionId(),
                publicationView.evaluatorCode(), java.util.UUID.randomUUID()).block(wait)).isFalse();
            for (var revision : java.util.List.of(
                new java.util.UUID[]{publicationView.publication().candidateDatasetId(), publicationView.publication().candidateRevisionId()},
                new java.util.UUID[]{control.datasetId(), control.revisionId()})) {
                String hash = PushEvaluatorQualityPolicyService.sha256Text("native-post-publication-contamination:" + revision[1]);
                var evidence = org.springframework.transaction.reactive.TransactionalOperator.create(tx).execute(status -> {
                    status.setRollbackOnly();
                    return components.runs().attestContamination(
                            new PushDatasetTestRunPort.ContaminationAttestationCommand(java.util.UUID.randomUUID(),
                                scope.projectId(), revision[0], revision[1],
                                com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.CONTAMINATED,
                                "NATIVE_POST_PUBLICATION_TEST", "Verify current evidence after publication.",
                                scope.actor().toString(), hash, hash, java.time.Instant.now()))
                        .then(db.sql("SELECT contamination_status FROM push_evaluator_quality_dataset_revision_evidence WHERE project_id=:project AND id=:id")
                            .bind("project", scope.projectId()).bind("id", revision[1])
                            .map((row, meta) -> row.get("contamination_status", String.class)).one())
                        .doOnNext(value -> assertThat(value).isEqualTo("CONTAMINATED"))
                        .flatMap(value -> comparisons.isGoldenEvidenceCompatible(scope.projectId(), publicationView.publishedRevisionId(),
                                publicationView.evaluatorCode(), evaluatorVersion)
                            .doOnNext(compatible -> assertThat(compatible).isFalse()).thenReturn(value));
                }).collectList().block(wait);
                assertThat(evidence).containsExactly("CONTAMINATED");
                assertThat(db.sql("SELECT contamination_status FROM push_evaluator_quality_dataset_revision_evidence WHERE project_id=:project AND id=:id")
                    .bind("project", scope.projectId()).bind("id", revision[1])
                    .map((row, meta) -> row.get("contamination_status", String.class)).one().block(wait)).isEqualTo("CLEAN");
                assertThat(publicationReader.find(scope.projectId(), scope.goldenDatasetId()).block(wait).publishedRevisionId())
                    .as("historical publication identity is not rewritten by evidence verification")
                    .isEqualTo(publicationView.publishedRevisionId());
                assertThat(calls.get()).isEqualTo(expectedCalls);
                assertThat(comparisons.isGoldenEvidenceCompatible(scope.projectId(), publicationView.publishedRevisionId(),
                    publicationView.evaluatorCode(), evaluatorVersion).block(wait)).isTrue();
            }
        }
        queue.renewAndProject(completionWork, Duration.ofSeconds(90)).then(queue.defer(completionWork, null, Duration.ZERO)).then(queue.finishNativeRun(completionWork)).block(wait);
        var terminal = new PostgresPushGoldenPipelineRunRepository(db, tx).find(scope.projectId(), completionWork.lease().runId()).block(wait);
        assertThat(terminal.status()).isEqualTo(mismatch ? "FAILED" : "COMPLETED");
        assertThat(terminal.completedAt()).isNotNull();
        var progress = readable.progress(scope.projectId(), scope.programId()).block(wait);
        assertThat(progress.runStatus()).isEqualTo(terminal.status());
        assertThat(progress.stage()).isEqualTo(terminal.stage());
        assertThat(progress.stageCompleted()).isEqualTo(terminal.stageCompleted());
        assertThat(progress.stageRequired()).isEqualTo(terminal.stageRequired());
        assertThat(progress.publishedRevisionCount()).isEqualTo(mismatch ? 0 : 1);
        assertThat(progress.completedControlCount()).isEqualTo(mismatch ? 0 : 1);
        assertThat(progress.failedControlCount()).isEqualTo(mismatch ? 1 : 0);
        assertThatThrownBy(() -> components.service().advance(work).block(wait)).hasMessage("GOLDEN_INFERENCE_OWNER_FENCED");
        assertThat(calls.get()).isEqualTo(expectedCalls);
    }
}
