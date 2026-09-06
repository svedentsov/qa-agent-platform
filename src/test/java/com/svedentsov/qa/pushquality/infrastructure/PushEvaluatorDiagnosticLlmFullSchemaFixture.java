package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Create;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Status;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import io.r2dbc.spi.ConnectionFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.nio.file.Path;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Actual migrated adapters and PostgreSQL payloads; only the agent/provider seam is offline.
 */
final class PushEvaluatorDiagnosticLlmFullSchemaFixture {
    enum Scenario {
        SUCCESS, CONCURRENT_REPLAY, LOST_COMPLETION, RETRYABLE_OUTPUT_FAILURE, CANCEL_AFTER_RESULT, EXHAUSTED_OUTPUT_FAILURE,
        AMBIGUOUS_TIMEOUT, AMBIGUOUS_UNAVAILABLE, APPLY_ONLY_GUARDED_RESPONSE,
        CANCEL_RECOVER_DURABLE_RESULT, CANCEL_RECOVER_EXCHANGE, CANCEL_UNKNOWN_THEN_LATE_USAGE, CANCEL_RECOVER_QUEUED_ATTEMPT,
        PROJECT_BUDGET_EXHAUSTED
    }

    static void verify(Statement sql, ConnectionFactory factory, Path artifactRoot, Scenario scenario) throws Exception {
        verify(sql, factory, artifactRoot, scenario, null);
    }

    static void verify(Statement sql, ConnectionFactory factory, Path artifactRoot, Scenario scenario,
                       String storageKey) throws Exception {
        var syntheticTransport = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "offline-fixture-v1", 1_000_000_001L, 10_000, 262_144, null);
        boolean queuedInterruption = scenario == Scenario.CANCEL_RECOVER_QUEUED_ATTEMPT;
        boolean ambiguousTransport = scenario == Scenario.AMBIGUOUS_TIMEOUT || scenario == Scenario.AMBIGUOUS_UNAVAILABLE;
        boolean outputFailureScenario = scenario == Scenario.RETRYABLE_OUTPUT_FAILURE || scenario == Scenario.EXHAUSTED_OUTPUT_FAILURE;
        boolean cancellationRecovery = scenario == Scenario.CANCEL_RECOVER_DURABLE_RESULT || scenario == Scenario.CANCEL_RECOVER_EXCHANGE
            || scenario == Scenario.CANCEL_UNKNOWN_THEN_LATE_USAGE || queuedInterruption;
        boolean unknownUsage = scenario == Scenario.CANCEL_UNKNOWN_THEN_LATE_USAGE || queuedInterruption;
        boolean interruptCompletion = scenario == Scenario.LOST_COMPLETION || scenario == Scenario.CANCEL_RECOVER_DURABLE_RESULT
            || scenario == Scenario.CANCEL_UNKNOWN_THEN_LATE_USAGE;
        UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), revision = UUID.randomUUID(), item = UUID.randomUUID(), secondItem = UUID.randomUUID();
        sql.execute("""
            INSERT INTO test_case_projects(id,name,created_by) VALUES('%s','Offline LLM diagnostic %s','migration-test');
            INSERT INTO push_quality_datasets(id,project_id,name,purpose,created_by,created_at,updated_by,updated_at)
            VALUES('%s','%s','Private input fixture','CALIBRATION','migration-test',now(),'migration-test',now());
            INSERT INTO push_quality_dataset_items(id,project_id,dataset_id,item_name,push_title,push_body,locale,platform,campaign_type,
                overall_verdict,label_status,created_by,created_at,updated_by,updated_at)
            VALUES('%s','%s','%s','Input','Title','Body','ru','PUSH','PROMO','PASS','LABELED','migration-test',now(),'migration-test',now());
            INSERT INTO push_quality_dataset_revisions(id,project_id,dataset_id,revision_number,dataset_revision,purpose,item_count,content_sha256,created_by,created_at)
            VALUES('%s','%s','%s',1,1,'CALIBRATION',2,repeat('a',64),'migration-test',now());
            INSERT INTO push_quality_dataset_revision_items(revision_id,item_id,project_id,dataset_id,ordinal,item_revision,item_name,input_snapshot,oracle_snapshot,label_status)
            VALUES('%s','%s','%s','%s',1,1,'Input','{"id":"synthetic-recipient","title":"Title","body":"Body"}',
                '{"privateFixtureSentinel":"ORACLE_MUST_NEVER_REACH_EXECUTION"}','LABELED');
            """.formatted(project, project, dataset, project, item, project, dataset, revision, project, dataset, revision, item, project, dataset));
        sql.execute("""
            INSERT INTO push_quality_dataset_items(id,project_id,dataset_id,item_name,push_title,push_body,locale,platform,campaign_type,
                overall_verdict,label_status,created_by,created_at,updated_by,updated_at)
            VALUES('%s','%s','%s','Second input','Other title','Other body','ru','PUSH','PROMO','PASS','LABELED','migration-test',now(),'migration-test',now());
            INSERT INTO push_quality_dataset_revision_items(revision_id,item_id,project_id,dataset_id,ordinal,item_revision,item_name,input_snapshot,oracle_snapshot,label_status)
            VALUES('%s','%s','%s','%s',2,1,'Second input','{"id":"synthetic-second-recipient","title":"Other title","body":"Other body"}','{}','LABELED');
            """.formatted(secondItem, project, dataset, revision, secondItem, project, dataset));
        var mapper = JsonMapper.builder().findAndAddModules().build();
        int projectCallLimit = scenario == Scenario.PROJECT_BUDGET_EXHAUSTED ? 0 : 100;
        sql.execute("INSERT INTO push_project_semantic_budget_policies(project_id,revision,monthly_call_limit,monthly_token_limit,"
            + "diagnostic_call_limit,diagnostic_token_limit,created_by) VALUES('" + project + "',1," + projectCallLimit + ",10000000," + projectCallLimit + ",10000000,'migration-test')");
        var database = DatabaseClient.create(factory);
        var transactions = new R2dbcTransactionManager(factory);
        var globals = spy(new PostgresPushGlobalEvaluatorRepository(database, mapper, transactions));
        var version = globals.listDefinitions().filter(definition -> definition.currentVersionId() != null)
            .concatMap(definition -> globals.findVersion(definition.evaluatorCode(), definition.currentVersionId()))
            .filter(value -> value.runtimeConfiguration().mechanism() == ExecutionMechanism.LLM
                && value.runtimeConfiguration().output().numeric()
                && value.content().requiredReferenceTypes().isEmpty()
                && value.runtimeConfiguration().inputs().stream().noneMatch(input -> input.source() == InputSource.PROJECT_REFERENCE)
                && !value.definition().evaluatorCode().matches(".*(SPECIFICITY|PART_COHERENCE|PRODUCT_SCENARIO|LANGUAGE).*"))
            .next().block(Duration.ofSeconds(30));
        assertThat(version).as("installed numeric LLM evaluator with source-only input").isNotNull();
        var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
        var compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
        var lineage = new PushEvaluatorPromptLineageCompiler(new PushGlobalEvaluatorPromptMaterialResolver(globals, compiler));
        var material = new PushEvaluatorSavedVersionMaterialFactory(compiler, lineage).freeze(project, version, Map.of(), Map.of()).block();
        var dictionaries = mock(PushProjectDictionaryPort.class);
        var references = new PushEvaluatorProjectReferenceResolver(dictionaries);
        var probe = mock(PushSemanticOllamaCapabilityProbe.class);
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            PushSemanticOllamaCapabilityProbe.PROFILE_VERSION, true, List.of(), "d".repeat(64))));
        var transport = mock(PushSemanticTransportConfigurationPort.class);
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
        var dependencies = dependencies(references, probe, transport, contracts);
        var frozen = dependencies.capture(material, version).block();
        var jobs = spy(new PostgresPushEvaluatorTestRunRepository(database, mapper, transactions));
        var queued = jobs.create(new Create(UUID.randomUUID(), project, dataset, revision, material, frozen,
            scenario == Scenario.CANCEL_AFTER_RESULT || cancellationRecovery ? List.of(item, secondItem) : List.of(item),
            "1".repeat(64), "migration-test", Instant.now())).block();
        UUID run = queued.job().id(), rateCard = UUID.randomUUID();
        if (scenario == Scenario.CONCURRENT_REPLAY) {
            // The initial transaction committed; its caller may have lost the response.
            // Fresh command IDs model retries while the idempotency identity is preserved.
            var replays = reactor.core.publisher.Flux.range(0, 16).flatMap(index -> jobs.create(
                    new Create(UUID.randomUUID(), project, dataset, revision, material, frozen,
                        List.of(item), "1".repeat(64), "migration-test", Instant.now())), 16)
                .collectList().block(Duration.ofSeconds(30));
            assertThat(replays).hasSize(16).allSatisfy(replay -> {
                assertThat(replay.job().id()).isEqualTo(run);
                assertThat(replay.items()).isEqualTo(queued.items());
            });
            assertThat(database.sql("SELECT count(*) AS n FROM push_evaluator_test_runs WHERE project_id=:project")
                .bind("project", project).map((row, meta) -> row.get("n", Long.class)).one().block()).isEqualTo(1L);
        }
        String provider = "OFFLINE_FIXTURE_" + run;
        database.sql("""
                INSERT INTO push_evaluator_quality_rate_card_versions(id,provider,model,currency,input_token_rate,output_token_rate,
                    effective_from,content_hash,created_by,created_at)
                VALUES(:id,:provider,:model,'USD',0.000001,0.000002,now()-interval '1 day',repeat('a',64),'migration-test',now())
                """).bind("id", rateCard).bind("provider", provider).bind("model", frozen.inference().modelName())
            .fetch().rowsUpdated().block();
        byte[] testKey = new byte[32];
        new java.security.SecureRandom().nextBytes(testKey);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        java.util.Arrays.fill(testKey, (byte) 0);
        var artifacts = spy(new PostgresPushQualityDatasetArtifactStore(database));
        var privateArtifacts = new PostgresPushDatasetSemanticArtifactStore(database);
        var metadata = new PostgresPushSemanticRepository(database, mapper);
        var lifecycle = new PostgresPushSemanticArtifactLifecycleRepository(database, metadata, transactions);
        var codec = new PushSemanticPrivatePayloadCodec(mapper);
        var batches = new PushSemanticBatchService(metadata, privateArtifacts, lifecycle, codec, new PushSemanticBatchSanitizer());
        var inputs = new AuthorizedPushSemanticBatchReadAdapter(metadata, privateArtifacts, codec);
        var results = new AuthorizedPushSemanticStageResultReadAdapter(metadata, privateArtifacts, codec);
        var progress = new PostgresPushEvaluatorProgressProjection(database, mapper);
        var attemptLineage = new PostgresPushEvaluatorAttemptLineageAdapter(database, mapper, transactions);
        var writes = new PrivatePushSemanticStageResultAdapter(metadata, privateArtifacts, lifecycle, codec, progress, attemptLineage);
        var approval = new PostgresPushSemanticExecutionApprovalAdapter(database);
        var exchanges = new PostgresPushSemanticLlmExchangeAdapter(database, mapper);
        var attributions = new PostgresPushEvaluatorUsageAttributionAdapter(database);
        var attemptStore = spy(new PostgresPushSemanticStageAttemptAdapter(database));
        var loseStart = new AtomicBoolean(queuedInterruption);
        doAnswer(invocation -> loseStart.compareAndSet(true, false) ? Mono.error(new IllegalStateException("OFFLINE_START_INTERRUPTION"))
            : invocation.callRealMethod()).when(attemptStore).markRunning(any());
        var ledger = spy(new PostgresSemanticBudgetLedgerAdapter(database));
        var loseAccounting = new AtomicBoolean(scenario == Scenario.CANCEL_RECOVER_EXCHANGE);
        doAnswer(invocation -> loseAccounting.compareAndSet(true, false)
            ? Mono.error(new IllegalStateException("OFFLINE_ACCOUNTING_INTERRUPTION"))
            : invocation.callRealMethod()).when(ledger).recordUsage(any());
        var loseCompletion = new AtomicBoolean(interruptCompletion);
        doAnswer(invocation -> loseCompletion.compareAndSet(true, false)
            ? Mono.error(new IllegalStateException("OFFLINE_COMPLETION_INTERRUPTION"))
            : invocation.callRealMethod()).when(attemptStore).finish(any());
        var calls = new AtomicInteger();
        var calledAccess = new AtomicReference<PushSemanticBatchAccess>();
        var calledAttempt = new AtomicReference<UUID>();
        var seamFailure = new AtomicReference<Throwable>();
        var validator = new PushSemanticOutputValidator();
        var grounding = new PushEvidenceGroundingValidator();
        PushSemanticAgentInvoker offline = new PushSemanticAgentInvoker() {
            @Override
            public Mono<Result> invoke(Command command) {
                return Mono.defer(() -> {
                    int invocationNumber = calls.incrementAndGet();
                    calledAccess.set(command.batchAccess());
                    calledAttempt.set(command.semanticExecutionId());
                    boolean knownOutputFailure = scenario == Scenario.EXHAUSTED_OUTPUT_FAILURE
                        || scenario == Scenario.RETRYABLE_OUTPUT_FAILURE && invocationNumber == 1;
                    boolean retryableFailure = knownOutputFailure || ambiguousTransport
                        || scenario == Scenario.CANCEL_RECOVER_EXCHANGE || unknownUsage;
                    String failureCode = knownOutputFailure ? PushSemanticFailureCodes.providerOutput(
                        PushSemanticTaskOutputDecoder.DecodeViolation.DTO_MAPPING_REJECTED)
                        : scenario == Scenario.AMBIGUOUS_UNAVAILABLE ? "SEMANTIC_PROVIDER_UNAVAILABLE" : "SEMANTIC_PROVIDER_TIMEOUT";
                    var access = command.batchAccess();
                    return approval.requireActive(command.approvalId(), access).then(inputs.read(access)).flatMap(batch -> {
                        assertThat(batch.taskInput()).isInstanceOf(ConfigurableEvaluatorTaskInput.class);
                        var input = (ConfigurableEvaluatorTaskInput) batch.taskInput();
                        assertThat(mapper.valueToTree(input).toString()).doesNotContain("ORACLE_MUST_NEVER_REACH_EXECUTION", "synthetic-recipient");
                        assertThat(input.evaluatorVersion()).isEqualTo("evaluator-version:" + version.versionId() + ":" + version.version());
                        assertThat(input.items()).hasSize(1);
                        var current = input.items().getFirst();
                        var output = new ConfigurableEvaluatorScoreOutput(access.versions().outputSchemaVersion(), input.evaluatorGroup(), input.evaluatorVersion(),
                            List.of(new ConfigurableEvaluatorScoreResult(current.itemRef(), current.contentHash(), current.ruleCode(),
                                java.math.BigDecimal.ONE, "В тестовом примере требования проверки выполнены. Причин для снижения оценки в проверяемом тексте не обнаружено.", List.of())));
                        var grounded = grounding.validate(validator.validate(access, input, output)).output();
                        var write = batches.validateStageResult(access, command.semanticExecutionId(), command.semanticExecutionId(), grounded);
                        return attemptStore.find(command.semanticExecutionId()).flatMap(attempt -> {
                                assertThat(attempt.status()).isEqualTo(PushSemanticStageAttempt.AttemptStatus.RUNNING);
                                assertThat(attempt.evaluatorVersionId()).isEqualTo(version.versionId());
                                return database.sql("SELECT allocation_method FROM push_evaluator_quality_attempt_members WHERE attempt_id=:attempt")
                                    .bind("attempt", attempt.attemptId()).map((row, meta) -> row.get("allocation_method", String.class)).one();
                            }).doOnNext(method -> assertThat(method).isEqualTo("SINGLE"))
                            .switchIfEmpty(Mono.error(new AssertionError("No pre-call membership")))
                            .then(database.sql("""
                                    SELECT count(*) AS count FROM push_evaluator_quality_attempt_subjects manifest,
                                        LATERAL jsonb_array_elements(manifest.subjects_json) subject
                                    WHERE manifest.project_id=:project AND manifest.run_id=:run AND manifest.attempt_id=:attempt
                                        AND manifest.semantic_batch_id=:batch AND subject->>'evaluatorVersionId'=:version
                                        AND subject->>'itemRef'=:ref AND subject->>'contentHash'=:hash
                                    """).bind("project", project).bind("run", run).bind("attempt", command.semanticExecutionId())
                                .bind("batch", access.semanticBatchId()).bind("version", version.versionId().toString())
                                .bind("ref", current.itemRef()).bind("hash", current.contentHash())
                                .map((row, meta) -> row.get("count", Long.class)).one()
                                .doOnNext(count -> assertThat(count).as("exact subjects precede the provider exchange").isEqualTo(1L)))
                            .then(unknownUsage ? Mono.empty() : exchanges.record(new PushSemanticLlmExchangePort.Exchange(command.semanticExecutionId(), project, run, access.semanticBatchId(),
                                access.taskType().name(), provider, frozen.inference().modelName(), access.versions().promptVersion(),
                                // Known output rejection has a received, persisted response; ambiguous transport has no response.
                                "Offline synthetic provider request", knownOutputFailure ? "{\"invalidSchemaFixture\":true}"
                                                                      : retryableFailure ? null : mapper.valueToTree(grounded).toString(),
                                retryableFailure && !knownOutputFailure ? failureCode : null, true, 111, 22,
                                1000000L, 2000000L, 4000000L, 1000000L, frozen.inference(), syntheticTransport, null, null)))
                            .then(retryableFailure ? Mono.just(PushSemanticAgentInvoker.Result.failed(new PushSemanticAgentInvoker.FailureDetails(
                                failureCode, true, PushSemanticAgentInvoker.TokenUsage.confirmed(1, 1)))) :
                                writes.putIfAbsent(write).flatMap(stored -> scenario == Scenario.CANCEL_AFTER_RESULT
                                                                            ? jobs.cancel(project, run, Instant.now()).thenReturn(stored) : Mono.just(stored))
                                    .map(stored -> PushSemanticAgentInvoker.Result.succeeded(new PushSemanticAgentInvoker.SuccessDetails(
                                        command.semanticExecutionId(), access.semanticBatchId(), access.taskType(), stored.stageResultId(), stored.outputFingerprint(), 1,
                                        false, "1".repeat(64), "1".repeat(64), "2".repeat(64), false,
                                        // Deliberately different: accounting must read durable exchange telemetry.
                                        PushSemanticAgentInvoker.TokenUsage.confirmed(1, 1), CacheStatus.BYPASSED, "3".repeat(64), null, null))));
                    });
                }).doOnError(seamFailure::set);
            }

            @Override
            public Mono<Result> recoverStoredResponse(Command command) {
                return Mono.empty();
            }
        };
        var work = new PostgresPushEvaluatorTestWorkRepository(database, jobs, transactions);
        var operational = new PostgresPushEvaluatorTestOperationalRepository(database, jobs, mapper, transactions);
        var completion = new PostgresPushEvaluatorTestCompletionRepository(database, jobs, work, mapper, transactions);
        var cancellation = new PostgresPushEvaluatorTestCancellationRepository(database, jobs, work, completion, attemptStore, attributions,
            ledger, transactions);
        var applyOnly = scenario == Scenario.APPLY_ONLY_GUARDED_RESPONSE
            ? new PostgresPushSemanticApplyOnlyRecoveryPostgresTest.AgentFixture(database, mapper, globals, batches, inputs, approval, writes,
            ledger, exchanges, contracts, provider, frozen.inference().modelName(), syntheticTransport, calls, calledAccess, calledAttempt) : null;
        java.util.function.Supplier<PushEvaluatorTestRunProcessor> restartedProcessor = () -> {
            var runtime = new PushSemanticStageRuntimeCoordinator(attemptStore, ledger,
                new PushSemanticRetryPolicy(), new PushSemanticCircuitBreaker(), com.svedentsov.qa.pushquality.application.PushQualityPortTestDoubles.metrics());
            var executor = new PushConfigurableEvaluatorExecutionService(new PushSemanticStagePlanner(batches, new PushSemanticPromptEnvelopeFactory(contracts), contracts),
                new PushSemanticStageAttemptExecutor(applyOnly == null ? offline : applyOnly.newInvoker(), runtime, new PushSemanticStageReceiptMapper(), results, attributions, attemptLineage), results, validator, grounding,
                new PushConfigurableEvaluatorDeterministicEngine(), new PushConfigurableEvaluatorSharedCallPlanner(lineage, false), progress);
            return new PushEvaluatorTestRunProcessor(work, jobs, operational, completion, cancellation, new PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(), mapper),
                artifacts, new PushRecipientIdentityHasher(properties), globals, dependencies, references, new PushConfigurableEvaluatorSelector(), executor, contracts,
                mock(PushWorkerLeaseMetricsPort.class));
        };
        ValidatedSemanticStageResultWrite interruptedWrite = null;
        PushSemanticLlmExchangePort.Exchange interruptedExchange = null;
        if (applyOnly != null) {
            var firstWorker = restartedProcessor.get().processNext().subscribe(outcome -> applyOnly.pendingWrite.tryEmitError(
                    new AssertionError("Worker terminated before interrupted typed write", outcome.failure())),
                error -> {
                    applyOnly.failure.set(error);
                    applyOnly.pendingWrite.tryEmitError(error);
                });
            try {
                interruptedWrite = applyOnly.pendingWrite.asMono().block(Duration.ofSeconds(20));
                assertThat(interruptedWrite).isNotNull();
                interruptedExchange = exchanges.find(project, run, calledAccess.get().semanticBatchId(), calledAttempt.get()).block();
                assertThat(interruptedExchange).isNotNull();
                assertThat(interruptedExchange.guardedResponseReceipt()).isNotNull();
                assertThat(interruptedExchange.responseText()).doesNotContain("OFFLINE_PRIVATE_REASONING_NOT_IN_EXCHANGE");
                assertThat(interruptedExchange.guardedResponseReceipt().providerReasoningDiscarded()).isTrue();
                assertThat(metadata.findStageResultByAttempt(project, calledAccess.get().semanticBatchId(), calledAttempt.get(), calledAttempt.get()).block()).isNull();
                assertThat(attemptStore.find(calledAttempt.get()).block().status()).isEqualTo(PushSemanticStageAttempt.AttemptStatus.RUNNING);
            } finally {
                firstWorker.dispose();
            }
            // Wait for actual async cancellation cleanup, not a timeout-based assumption about a prior in-flight owner.
            assertThat(database.sql("SELECT NOT EXISTS(SELECT 1 FROM push_evaluator_test_work WHERE project_id=:project AND run_id=:run"
                    + " AND lease_expires_at>clock_timestamp()) AS released").bind("project", project).bind("run", run)
                .map((row, meta) -> row.get("released", Boolean.class)).one().filter(Boolean::booleanValue)
                .repeatWhenEmpty(repeat -> repeat.delayElements(Duration.ofMillis(20)).take(500)).block(Duration.ofSeconds(15))).isTrue();
            applyOnly.pauseWrites.set(false);
        }
        if (scenario == Scenario.PROJECT_BUDGET_EXHAUSTED) {
            var blocked = restartedProcessor.get().processNext().block(Duration.ofSeconds(30));
            if (blocked.failure() != null)
                throw new AssertionError("Budget rejection must be a durable item outcome", blocked.failure());
            assertThat(blocked.value().job().status()).isEqualTo(Status.FAILED);
            assertThat(calls).hasValue(0);
            assertThat(calledAttempt.get()).isNull();
            var budgetReport = new PostgresPushProjectSemanticBudgetRepository(database, mapper, transactions).read(project).block();
            assertThat(budgetReport.total().reservedCalls()).isZero();
            assertThat(budgetReport.total().chargedTokens()).isZero();
            assertThat(budgetReport.spend()).isEmpty();
            assertThat(database.sql("""
                SELECT count(*) AS count FROM push_semantic_stage_attempts
                 WHERE project_id=:project AND run_id=:run AND status='FAILED' AND failure_reason_code='BUDGET_EXHAUSTED'
                """).bind("project", project).bind("run", run).map((row, metadataRow) -> row.get("count", Long.class)).one().block()).isOne();
            assertThat(database.sql("SELECT count(*) AS count FROM push_semantic_llm_exchanges WHERE project_id=:project AND run_id=:run")
                .bind("project", project).bind("run", run).map((row, metadataRow) -> row.get("count", Long.class)).one().block()).isZero();
            assertThat(restartedProcessor.get().processNext().block()).isNull();
            return;
        }
        if (interruptCompletion || cancellationRecovery) {
            var interrupted = restartedProcessor.get().processNext().block(Duration.ofSeconds(30));
            assertThat(interrupted.failure()).isNotNull();
            if (queuedInterruption)
                calledAttempt.set(database.sql("SELECT id FROM push_semantic_stage_attempts WHERE project_id=:project AND run_id=:run")
                    .bind("project", project).bind("run", run).map((row, meta) -> row.get("id", UUID.class)).one().block());
            assertThat(attemptStore.find(calledAttempt.get()).block().status()).isEqualTo(queuedInterruption
                ? PushSemanticStageAttempt.AttemptStatus.QUEUED : PushSemanticStageAttempt.AttemptStatus.RUNNING);
            assertThat(calls).hasValue(queuedInterruption ? 0 : 1);
        }
        if (cancellationRecovery) {
            var interruptedAttempt = attemptStore.find(calledAttempt.get()).block();
            var before = jobs.find(project, run).block();
            var metricsBefore = database.sql("SELECT display_metrics_json::text AS json FROM push_row_evaluations WHERE id=:id")
                .bind("id", interruptedAttempt.rowEvaluationId()).map((row, meta) -> row.get("json", String.class)).one().block();
            assertThat(jobs.cancel(project, run, Instant.now()).block().job().status()).isEqualTo(Status.CANCEL_REQUESTED);
            // The real frozen-input reader is now unavailable. Recovery must never use it.
            database.sql("UPDATE push_quality_datasets SET status='ARCHIVED',revision=revision+1,updated_at=clock_timestamp() WHERE project_id=:project AND id=:dataset")
                .bind("project", project).bind("dataset", dataset).fetch().rowsUpdated().block();
            assertThatThrownBy(() -> jobs.loadInputs(project, run).collectList().block()).hasMessageContaining("TEST_SELECTED_INPUT_UNAVAILABLE");
            when(probe.probe()).thenReturn(Mono.error(new AssertionError("Cancelled recovery cannot probe the model")));
            clearInvocations(jobs, globals, probe, transport, artifacts);
            var unavailableRuntime = mock(PushEvaluatorTestOperationalPort.class);
            when(unavailableRuntime.find(project, run)).thenReturn(Mono.error(new AssertionError("No retention/runtime dependency for cancellation")));
            var unavailableExecutor = mock(PushConfigurableEvaluatorExecutionService.class);
            java.util.function.Supplier<PushEvaluatorTestRunProcessor> sourceFree = () -> new PushEvaluatorTestRunProcessor(work, jobs, unavailableRuntime, completion, cancellation,
                new PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(), mapper), artifacts, new PushRecipientIdentityHasher(properties),
                globals, dependencies, references, new PushConfigurableEvaluatorSelector(), unavailableExecutor, contracts, mock(PushWorkerLeaseMetricsPort.class));
            // A stale token and a foreign project cannot settle or cancel this job.
            var stale = work.claimNext("cancellation-fence-fixture", Duration.ofSeconds(30)).block();
            assertThat(stale).isNotNull();
            work.release(stale).block();
            assertThatThrownBy(() -> cancellation.reconcile(stale).block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
            var foreign = new PushEvaluatorTestWorkPort.Lease(UUID.randomUUID(), stale.runId(), stale.owner(), stale.token(), stale.claimedAt(), stale.expiresAt());
            assertThatThrownBy(() -> cancellation.reconcile(foreign).block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);
            assertThat(attemptStore.find(interruptedAttempt.attemptId()).block()).isEqualTo(interruptedAttempt);
            if (scenario == Scenario.CANCEL_RECOVER_EXCHANGE) {
                loseAccounting.set(true);
                var failedSettlement = sourceFree.get().processNext().block(Duration.ofSeconds(30));
                assertThat(failedSettlement.failure()).isNotNull();
                assertThat(jobs.find(project, run).block().job().status()).isEqualTo(Status.CANCEL_REQUESTED);
                assertThat(attemptStore.find(interruptedAttempt.attemptId()).block()).isEqualTo(interruptedAttempt);
            }
            var cancelled = sourceFree.get().processNext().block(Duration.ofSeconds(30));
            if (cancelled.failure() != null)
                throw new AssertionError("Source-independent cancellation failed", cancelled.failure());
            assertThat(cancelled.value().job().status()).isEqualTo(Status.CANCELLED);
            assertThat(cancelled.value().items()).extracting(PushEvaluatorTestRunPort.SelectedItem::status)
                .containsExactly(PushEvaluatorTestRunPort.ItemStatus.CANCELLED, PushEvaluatorTestRunPort.ItemStatus.CANCELLED);
            assertThat(cancelled.value().items().getFirst().startedAt()).isEqualTo(before.items().getFirst().startedAt());
            assertThat(cancelled.value().items().get(1).startedAt()).isNull();
            var settled = attemptStore.find(interruptedAttempt.attemptId()).block();
            boolean durableResult = scenario == Scenario.CANCEL_RECOVER_DURABLE_RESULT;
            assertThat(settled.status()).isEqualTo(durableResult ? PushSemanticStageAttempt.AttemptStatus.COMPLETED : PushSemanticStageAttempt.AttemptStatus.FAILED);
            assertThat(settled.inputTokens()).isEqualTo(unknownUsage ? 0 : 111);
            assertThat(settled.outputTokens()).isEqualTo(unknownUsage ? 0 : 22);
            if (!durableResult)
                assertThat(settled.failureReason()).isEqualTo(PushSemanticStageAttempt.FailureReason.CANCELLED);
            var preserved = metadata.findStageResultByAttempt(project, settled.semanticBatchId(), settled.semanticExecutionId(), settled.attemptId()).block();
            if (durableResult) assertThat(preserved.outputFingerprint()).isEqualTo(settled.outputFingerprint());
            else assertThat(preserved).isNull();
            var metricsAfter = database.sql("SELECT display_metrics_json::text AS json FROM push_row_evaluations WHERE id=:id")
                .bind("id", settled.rowEvaluationId()).map((row, meta) -> row.get("json", String.class)).one().block();
            var tree = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(metricsAfter);
            assertThat(tree.remove("diagnosticCancellationCode").asText()).isEqualTo("TEST_CANCELLED_AFTER_ITEM_START");
            assertThat(tree).isEqualTo(mapper.readTree(metricsBefore));
            var spent = ledger.snapshot(project, run, settled.rowEvaluationId()).block();
            assertThat(spent.runReservedCalls()).isEqualTo(1);
            assertThat(spent.runTelemetryAttempts()).isEqualTo(unknownUsage ? 0 : 1);
            assertThat(spent.runActualInputTokens()).isEqualTo(unknownUsage ? 0 : 111);
            assertThat(jobs.cancel(project, run, Instant.now()).block()).isEqualTo(cancelled.value());
            assertThatThrownBy(() -> attemptStore.putQueuedIfAbsent(alternateAttempt(settled, version.versionId())).block())
                .hasMessageContaining("Cancelled diagnostic cannot create another attempt");
            assertThat(sourceFree.get().processNext().block()).isNull();
            if (unknownUsage) {
                assertThat(database.sql("SELECT telemetry_recorded_at IS NULL AND actual_input_tokens IS NULL AND actual_output_tokens IS NULL AS unknown FROM push_semantic_budget_reservations WHERE attempt_id=:id")
                    .bind("id", settled.attemptId()).map((row, meta) -> row.get("unknown", Boolean.class)).one().block()).isTrue();
            }
            if (scenario == Scenario.CANCEL_UNKNOWN_THEN_LATE_USAGE) {
                // Simulates a late provider response followed by a crash before either accounting writer.
                exchanges.record(new PushSemanticLlmExchangePort.Exchange(settled.attemptId(), project, run, settled.semanticBatchId(),
                    settled.taskType().name(), provider, frozen.inference().modelName(), settled.promptVersion(), "Late offline fixture request", null,
                    "SEMANTIC_PROVIDER_TIMEOUT", true, 111, 22, 1000000L, 2000000L, 4000000L, 1000000L, frozen.inference(), null, null, null)).block();
                assertThat(database.sql("SELECT count(*) AS n FROM push_evaluator_test_pending_accounting_v784 WHERE project_id=:project AND run_id=:run")
                    .bind("project", project).bind("run", run).map((row, meta) -> row.get("n", Long.class)).one().block()).isEqualTo(1L);
                var late = sourceFree.get().processNext().block(Duration.ofSeconds(30));
                if (late.failure() != null) throw new AssertionError("Late accounting recovery failed", late.failure());
                assertThat(late.value()).isEqualTo(cancelled.value());
                assertThat(attemptStore.find(settled.attemptId()).block()).isEqualTo(settled);
                assertThat(ledger.snapshot(project, run, settled.rowEvaluationId()).block().runActualInputTokens()).isEqualTo(111);
                assertThat(sourceFree.get().processNext().block()).isNull();
            }
            String attributed = database.sql("SELECT concat_ws('|',attribution_status,rate_card_version_id) AS value FROM push_evaluator_quality_attempt_attributions WHERE attempt_id=:id")
                .bind("id", settled.attemptId()).map((row, meta) -> row.get("value", String.class)).one().block();
            if (queuedInterruption) assertThat(attributed).isNull();
            else assertThat(attributed).isEqualTo("EXACT|" + rateCard);
            assertThat(database.sql("SELECT status FROM push_evaluation_runs WHERE id=:run").bind("run", run)
                .map((row, meta) -> row.get("status", String.class)).one().block()).isEqualTo("CANCELLED");
            assertThat(database.sql("SELECT has_table_privilege('qa_runtime','push_evaluator_test_pending_accounting_v784','SELECT') AND NOT has_table_privilege('qa_runtime','push_evaluator_test_pending_accounting_v784','UPDATE') AS allowed")
                .map((row, meta) -> row.get("allowed", Boolean.class)).one().block()).isTrue();
            if (!queuedInterruption)
                assertThatThrownBy(() -> approval.requireActive(PushEvaluatorTestRuntimeSnapshot.approvalId(run), calledAccess.get()).block())
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(calls).hasValue(queuedInterruption ? 0 : 1);
            verifyProjectBudget(database, mapper, transactions, project, 1, queuedInterruption);
            org.mockito.Mockito.verify(jobs, never()).loadInputs(project, run);
            verifyNoInteractions(globals, probe, transport, artifacts, unavailableRuntime, unavailableExecutor, dictionaries);
            return;
        }
        var completions = scenario == Scenario.CONCURRENT_REPLAY
            ? reactor.core.publisher.Flux.range(0, 16)
            .flatMap(index -> restartedProcessor.get().processNext(), 16).collectList().block(Duration.ofSeconds(60))
            : restartedProcessor.get().processNext().flux().collectList().block(Duration.ofSeconds(30));
        assertThat(completions).as("one worker owns the diagnostic; other concurrent claimants find no work").hasSize(1);
        var finished = completions.getFirst();
        if (seamFailure.get() != null) throw new AssertionError("Offline invocation failed", seamFailure.get());
        if (finished.failure() != null)
            throw new AssertionError("Diagnostic LLM worker failed on full schema", finished.failure());
        if (applyOnly != null) {
            if (applyOnly.failure.get() != null)
                throw new AssertionError("Real agent apply-only recovery failed", applyOnly.failure.get());
            assertThat(applyOnly.recoveryCalls).hasValue(1);
            var recoveredStage = metadata.findStageResultByAttempt(project, calledAccess.get().semanticBatchId(), calledAttempt.get(), calledAttempt.get()).block();
            assertThat(recoveredStage).isNotNull();
            assertThat(recoveredStage.stageResultId()).isEqualTo(interruptedWrite.stageResultId());
            assertThat(recoveredStage.outputFingerprint()).isEqualTo(interruptedWrite.outputFingerprint());
            assertThat(exchanges.find(project, run, calledAccess.get().semanticBatchId(), calledAttempt.get()).block()).isEqualTo(interruptedExchange);
            assertThat(results.read(calledAccess.get(), recoveredStage.stageResultId(), calledAttempt.get(),
                calledAttempt.get(), recoveredStage.outputFingerprint()).block()).isEqualTo(interruptedWrite.output());
            assertThat(database.sql("SELECT count(*) AS n FROM push_semantic_stage_results WHERE project_id=:project AND run_id=:run")
                .bind("project", project).bind("run", run).map((row, meta) -> row.get("n", Long.class)).one().block()).isEqualTo(1L);
        }
        assertThat(finished.value().job().id()).isEqualTo(run);
        boolean exhausted = scenario == Scenario.EXHAUSTED_OUTPUT_FAILURE;
        boolean failedOutcome = exhausted || ambiguousTransport;
        assertThat(finished.value().job().status()).isEqualTo(scenario == Scenario.CANCEL_AFTER_RESULT ? Status.CANCELLED : failedOutcome ? Status.FAILED : Status.COMPLETED);
        if (scenario == Scenario.CANCEL_AFTER_RESULT) {
            assertThat(finished.value().items()).extracting(PushEvaluatorTestRunPort.SelectedItem::status)
                .containsExactly(PushEvaluatorTestRunPort.ItemStatus.COMPLETED, PushEvaluatorTestRunPort.ItemStatus.CANCELLED);
            assertThat(jobs.cancel(project, run, Instant.now()).block()).isEqualTo(finished.value());
        }
        int expectedCalls = outputFailureScenario ? 2 : 1;
        assertThat(calls).as("known output rejection may retry within budget; ambiguous transport and durable replay never redispatch").hasValue(expectedCalls);
        var attempt = attemptStore.find(calledAttempt.get()).block();
        assertThat(attempt.status()).isEqualTo(ambiguousTransport ? PushSemanticStageAttempt.AttemptStatus.FAILED
            : exhausted ? PushSemanticStageAttempt.AttemptStatus.RETRYABLE_FAILURE : PushSemanticStageAttempt.AttemptStatus.COMPLETED);
        if (ambiguousTransport)
            assertThat(attempt.failureReason()).isEqualTo(PushSemanticStageAttempt.FailureReason.UNKNOWN_RUNTIME_FAILURE);
        if (outputFailureScenario) {
            assertThat(database.sql("SELECT count(*) AS n FROM push_semantic_stage_attempts WHERE project_id=:project AND run_id=:run"
                    + " AND status='RETRYABLE_FAILURE' AND failure_reason_code='SCHEMA_OUTPUT_INVALID'")
                .bind("project", project).bind("run", run).map((row, meta) -> row.get("n", Long.class)).one().block())
                .isEqualTo(exhausted ? 2L : 1L);
        }
        assertThat(attempt.inputTokens()).isEqualTo(111);
        assertThat(attempt.outputTokens()).isEqualTo(22);
        assertThat(database.sql("SELECT concat_ws('|',attribution_status,rate_card_version_id) AS value FROM push_evaluator_quality_attempt_attributions WHERE attempt_id=:attempt")
            .bind("attempt", attempt.attemptId()).map((row, meta) -> row.get("value", String.class)).one().block()).isEqualTo("EXACT|" + rateCard);
        assertThat(database.sql("SELECT concat_ws('|',actual_input_tokens,actual_output_tokens) AS value FROM push_semantic_budget_reservations WHERE attempt_id=:attempt")
            .bind("attempt", attempt.attemptId()).map((row, meta) -> row.get("value", String.class)).one().block()).isEqualTo("111|22");
        var budget = new PostgresSemanticBudgetLedgerAdapter(database).snapshot(project, run, attempt.rowEvaluationId()).block();
        assertThat(budget.runReservedCalls()).isEqualTo(expectedCalls);
        assertThat(budget.runTelemetryAttempts()).isEqualTo(expectedCalls);
        assertThat(budget.runActualInputTokens()).isEqualTo(111L * expectedCalls);
        assertThat(budget.runActualOutputTokens()).isEqualTo(22L * expectedCalls);
        assertThat(database.sql("SELECT count(*) AS count FROM push_evaluator_quality_attempt_subjects WHERE project_id=:project AND run_id=:run")
            .bind("project", project).bind("run", run).map((row, meta) -> row.get("count", Long.class)).one().block()).isEqualTo((long) expectedCalls);
        assertThat(database.sql("""
            SELECT count(*) AS count FROM push_evaluator_quality_attempt_results membership
            JOIN push_semantic_stage_results result ON result.id=membership.stage_result_id
                AND result.stage_attempt_id=membership.attempt_id AND result.project_id=membership.project_id AND result.run_id=membership.run_id
                AND result.output_fingerprint=membership.output_fingerprint
            WHERE membership.project_id=:project AND membership.run_id=:run AND jsonb_array_length(membership.members_json)=1
            """).bind("project", project).bind("run", run).map((row, meta) -> row.get("count", Long.class)).one().block()).isEqualTo(failedOutcome ? 0L : 1L);
        var publicHistory = new PostgresPushEvaluatorExecutionHistoryRepository(database, mapper);
        var publicLineage = publicHistory.findAttemptLineage(project, run, version.versionId()).collectList().block();
        // HTTP tests exercise authorization; this seam verifies the new service over
        // current-head SQL/runtime without pretending the diagnostic has a profile.
        var authorized = mock(PushEvaluatorTestRunService.class);
        when(authorized.read(project, version.definition().evaluatorCode(), version.versionId(), run))
            .thenAnswer(ignored -> jobs.find(project, run));
        var publicReader = new PushEvaluatorTestResultService(authorized, publicHistory, new R2dbcTransactionManager(factory));
        var traceProjects = mock(PushProjectScopeAuthorizer.class);
        when(traceProjects.requireProjectAccess(project)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("fixture-reader", java.util.Optional.ofNullable("fixture-reader"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        var tracePermissions = mock(com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort.class);
        when(tracePermissions.require(anyString())).thenReturn(Mono.empty());
        var unusedProfileReader = mock(PushEvaluatorExecutionHistoryService.class);
        var traceReader = new PushEvaluatorAttemptExchangeService(traceProjects, tracePermissions, unusedProfileReader, publicReader,
            new PostgresPushEvaluatorAttemptExchangeBindingRepository(database), exchanges, new R2dbcTransactionManager(factory));
        var diagnosticAttempts = publicReader.readAttempts(project, version.definition().evaluatorCode(), version.versionId(), run).block();
        assertThat(diagnosticAttempts.attempts()).containsExactlyElementsOf(publicLineage);
        assertThat(diagnosticAttempts.snapshot().job().id()).isEqualTo(run);
        assertThat(publicLineage.stream().flatMap(value -> value.subjects().stream()).toList())
            .hasSize(expectedCalls).allSatisfy(subject -> {
                assertThat(subject.evaluatorVersionId()).isEqualTo(version.versionId());
                assertThat(subject.evaluatorCode()).isEqualTo(version.definition().evaluatorCode());
                assertThat(subject.rowEvaluationId()).isEqualTo(attempt.rowEvaluationId());
            });
        assertThat(publicLineage.stream().filter(value -> "RESULTS_RECORDED".equals(value.rowResultLineageStatus())).count())
            .isEqualTo(failedOutcome ? 0L : 1L);
        assertThat(mapper.valueToTree(publicLineage).toString())
            .doesNotContain("requestText", "responseText", "contentHash", "ORACLE_MUST_NEVER_REACH_EXECUTION");
        for (var savedAttempt : publicLineage) {
            if (savedAttempt.subjects().isEmpty()) {
                assertThat(savedAttempt.rowResultLineageStatus()).isEqualTo("UNAVAILABLE");
                continue; // Budget rejection can reserve a physical attempt without dispatch subjects.
            }
            var subject = savedAttempt.subjects().getFirst();
            var saved = publicReader.readAttemptResult(project, version.definition().evaluatorCode(), version.versionId(), run,
                savedAttempt.attemptId(), subject.itemRef()).block();
            assertThat(saved.subject()).isEqualTo(subject);
            assertThat(saved.resultStatus()).isEqualTo(savedAttempt.stageResultId() == null ? "NOT_PRODUCED" : "AVAILABLE");
            if (savedAttempt.stageResultId() != null) {
                assertThat(saved.values().outputSchemaVersion()).isEqualTo("configurable-evaluator-score-v2");
                assertThat(saved.values().rawScore()).isNotNull();
            }
            assertThat(mapper.valueToTree(saved).toString())
                .doesNotContain("requestText", "responseText", "contentHash", "ORACLE_MUST_NEVER_REACH_EXECUTION");
            // Current-head PostgreSQL + real read services/transactions over the offline invoker's saved exchange.
            // Provider names and intended inference providers are distinct persisted facts, not synthesized aliases.
            var trace = traceReader.diagnostic(project, version.definition().evaluatorCode(), version.versionId(), run,
                savedAttempt.attemptId(), subject.itemRef()).block(Duration.ofSeconds(10));
            assertThat(trace.physicalExchangeId()).isEqualTo(savedAttempt.attemptId());
            assertThat(trace.selection().rowEvaluationId()).isEqualTo(subject.rowEvaluationId());
            if (applyOnly == null) assertThat(trace.request().text()).isEqualTo("Offline synthetic provider request");
            else assertThat(trace.request().text()).isEqualTo(interruptedExchange.requestText());
            assertThat(trace.response().state()).isEqualTo(savedAttempt.stageResultId() == null && !outputFailureScenario
                ? PushEvaluatorAttemptExchangeView.State.UNAVAILABLE : PushEvaluatorAttemptExchangeView.State.SAVED);
            if (outputFailureScenario && savedAttempt.stageResultId() == null) {
                assertThat(trace.response().text()).isEqualTo("{\"invalidSchemaFixture\":true}");
            }
            assertThat(trace.metadata().providerName()).isEqualTo(provider);
            assertThat(trace.metadata().inferenceManifest()).isEqualTo(frozen.inference());
            assertThat(trace.metadata().transportSnapshot()).isEqualTo(syntheticTransport);
            assertThat(trace.usage().inputTokens()).isEqualTo(111);
            assertThat(trace.usage().outputTokens()).isEqualTo(22);
            assertThat(trace.subjectCount()).isEqualTo(1);
            assertThat(mapper.valueToTree(trace).toString()).doesNotContain("ORACLE_MUST_NEVER_REACH_EXECUTION", "artifactLocator", "oracleSnapshot");
            // Execute the real query with existing column-level privileges, not merely as the migration owner.
            var runtimeBinding = org.springframework.transaction.reactive.TransactionalOperator.create(transactions)
                .execute(transaction -> database.sql("SET LOCAL ROLE qa_runtime").fetch().rowsUpdated()
                    .then(new PostgresPushEvaluatorAttemptExchangeBindingRepository(database).find(trace.selection())))
                .single().block(Duration.ofSeconds(10));
            assertThat(runtimeBinding.physicalExchangeId()).isEqualTo(trace.physicalExchangeId());
            assertThat(runtimeBinding.visibility()).isEqualTo(PushEvaluatorAttemptExchangeBindingPort.Visibility.AVAILABLE);
            var runtimeExchange = org.springframework.transaction.reactive.TransactionalOperator.create(transactions)
                .execute(transaction -> database.sql("SET LOCAL ROLE qa_runtime").fetch().rowsUpdated()
                    .then(exchanges.find(project, run, runtimeBinding.semanticBatchId(), savedAttempt.attemptId())))
                .single().block(Duration.ofSeconds(10));
            assertThat(runtimeExchange.transportSnapshot()).isEqualTo(syntheticTransport);
        }
        verifyNoInteractions(unusedProfileReader);
        assertThat(database.sql("""
            SELECT bool_and(has_table_privilege('qa_runtime',relation,'SELECT')
                AND has_any_column_privilege('qa_runtime',relation,'UPDATE')) AS allowed
            FROM unnest(ARRAY['public.push_evaluation_runs','public.push_semantic_batches','public.push_evaluation_rows']) relation
            """).map((row, meta) -> row.get("allowed", Boolean.class)).one().block())
            .as("existing runtime privileges permit the trace reader's SHARE locks without a new grant").isTrue();
        verifyProjectBudget(database, mapper, transactions, project, expectedCalls, false);
        // Hostile caller search_path and a same-named temporary relation must
        // neither hide public data nor replace it inside diagnostic guards.
        sql.execute("BEGIN");
        try {
            sql.execute("CREATE TEMP TABLE push_evaluator_test_runs(id UUID) ON COMMIT DROP; SET LOCAL search_path=pg_catalog,pg_temp");
            assertThat(sql.executeUpdate("UPDATE public.push_evaluation_runs SET updated_at=updated_at WHERE id='" + run + "'")).isEqualTo(1);
        } finally {
            sql.execute("ROLLBACK");
        }
        assertThat(database.sql("SELECT count(*) AS count FROM push_evaluator_quality_attempt_members WHERE project_id=:project AND run_id=:run AND allocation_method='SINGLE' AND allocation_fraction=1")
            .bind("project", project).bind("run", run).map((row, meta) -> row.get("count", Long.class)).one().block()).isEqualTo((long) expectedCalls + (exhausted ? 1 : 0));
        if (exhausted) {
            assertThat(database.sql("""
                SELECT count(*) AS count FROM push_semantic_stage_attempts attempt
                WHERE attempt.project_id=:project AND attempt.run_id=:run AND attempt.status='FAILED'
                    AND attempt.failure_reason_code='BUDGET_EXHAUSTED'
                    AND NOT EXISTS(SELECT 1 FROM push_semantic_llm_exchanges exchange WHERE exchange.attempt_id=attempt.id)
                """).bind("project", project).bind("run", run).map((row, meta) -> row.get("count", Long.class)).one().block()).isEqualTo(1L);
        }
        assertThat(database.sql("SELECT attempt_count FROM push_row_evaluations WHERE id=:row")
            .bind("row", attempt.rowEvaluationId()).map((row, meta) -> row.get("attempt_count", Integer.class)).one().block()).isEqualTo(1);
        var canonical = database.sql("SELECT display_metrics_json::text AS json FROM push_row_evaluations WHERE id=:id")
            .bind("id", attempt.rowEvaluationId()).map((row, meta) -> row.get("json", String.class)).one().block();
        var result = mapper.readTree(canonical).path("evaluatorResults").get(0);
        assertThat(result.path("evaluatorVersionId").asText()).isEqualTo(version.versionId().toString());
        if (failedOutcome) assertThat(result.path("status").asText()).isIn("FAILED", "UNAVAILABLE");
        else assertThat(result.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(result.path("decisionAuthority").asText()).isEqualTo(failedOutcome ? "NOT_AVAILABLE" : "ADVISORY");
        assertThat(canonical).doesNotContain("ORACLE_MUST_NEVER_REACH_EXECUTION", "synthetic-recipient");
        assertThat(database.sql("SELECT count(*) AS count FROM push_semantic_evaluator_bindings_v783 WHERE run_id=:run AND binding_source='EVALUATOR_VERSION_TEST'")
            .bind("run", run).map((row, meta) -> row.get("count", Long.class)).one().block()).isEqualTo(1L);
        assertThatThrownBy(() -> approval.requireActive(PushEvaluatorTestRuntimeSnapshot.approvalId(run), calledAccess.get()).block())
            .isInstanceOf(IllegalArgumentException.class);
        var replayReference = results.find(calledAccess.get(), attempt.semanticExecutionId(), attempt.attemptId()).block();
        if (failedOutcome) assertThat(replayReference).isNull();
        else assertThat(replayReference).isNotNull();
        assertThat(exchanges.find(UUID.randomUUID(), run, attempt.semanticBatchId(), attempt.attemptId()).block()).isNull();
        UUID anotherVersion = globals.listDefinitions().filter(definition -> definition.currentVersionId() != null
            && !definition.currentVersionId().equals(version.versionId())).map(PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition::currentVersionId).next().block();
        assertThat(anotherVersion).isNotNull();
        assertThatThrownBy(() -> attemptStore.putQueuedIfAbsent(alternateAttempt(attempt, null)).block())
            .hasMessageContaining("Diagnostic attempt requires one exact evaluator identity");
        assertThatThrownBy(() -> attemptStore.putQueuedIfAbsent(alternateAttempt(attempt, anotherVersion)).block())
            .hasMessageContaining("lacks one exact run-publication binding");
        assertThat(database.sql("SELECT has_table_privilege('qa_runtime','push_semantic_evaluator_bindings_v783','SELECT') AND NOT has_table_privilege('qa_runtime','push_semantic_evaluator_bindings_v783','UPDATE') AS allowed")
            .map((row, meta) -> row.get("allowed", Boolean.class)).one().block()).isTrue();
        verifyNoInteractions(dictionaries);
        assertThat(restartedProcessor.get().processNext().block()).isNull();
        if (ambiguousTransport || applyOnly != null) {
            assertThat(restartedProcessor.get().processNext().block()).isNull();
            assertThat(calls).hasValue(1);
            assertThat(attemptStore.find(attempt.attemptId()).block()).isEqualTo(attempt);
            assertThat(ledger.snapshot(project, run, attempt.rowEvaluationId()).block()).isEqualTo(budget);
            assertThat(database.sql("SELECT count(*) AS n FROM push_semantic_stage_attempts WHERE project_id=:project AND run_id=:run")
                .bind("project", project).bind("run", run).map((row, meta) -> row.get("n", Long.class)).one().block()).isEqualTo(1L);
            assertThat(database.sql("SELECT count(*) AS n FROM push_semantic_llm_exchanges WHERE project_id=:project AND run_id=:run")
                .bind("project", project).bind("run", run).map((row, meta) -> row.get("n", Long.class)).one().block()).isEqualTo(1L);
        }
    }

    private static void verifyProjectBudget(DatabaseClient database, com.fasterxml.jackson.databind.ObjectMapper mapper,
                                            R2dbcTransactionManager transactions, UUID project, int reservations, boolean unknown) throws Exception {
        var budgets = new PostgresPushProjectSemanticBudgetRepository(database, mapper, transactions);
        var snapshot = budgets.read(project).block(Duration.ofSeconds(10));
        UUID diagnosticRun = database.sql("SELECT id FROM push_evaluation_runs WHERE project_id=:project")
            .bind("project", project).map((row, metadata) -> row.get("id", UUID.class)).one().block();
        assertThat(database.sql("SELECT public.push_quality_execution_scope_v1(:project,:run) AS scope")
            .bind("project", project).bind("run", diagnosticRun).map((row, metadata) -> row.get("scope", String.class)).one().block()).isEqualTo("DIAGNOSTIC");
        assertThat(new PostgresPushMetricQueryRepository(database, transactions, mapper)
            .loadTrendSources(project, null, Instant.EPOCH, Instant.now().plusSeconds(60), null).block()).isEmpty();
        // The V466 modular baseline has only AgentOps FK metadata. Its full
        // scorecard read is exercised by the all-migrations AgentOps fixture.
        // This guard is independent of the current NULL aggregate score. An
        // incorrect producer cannot route even a diagnostic outcome to alerts.
        assertThatThrownBy(() -> database.sql("""
            INSERT INTO push_agentops_publication_outbox(id,project_id,run_id,publication_type,status,next_attempt_at,created_at,updated_at,metadata_expires_at)
            VALUES(gen_random_uuid(),:project,:run,'COMPLETED_BATCH_SCORECARD','PENDING',now(),now(),now(),now()+interval '1 day')
            """).bind("project", project).bind("run", diagnosticRun).fetch().rowsUpdated().block())
            .hasMessageContaining("Test execution cannot publish a production quality scorecard");
        assertThat(snapshot.total()).isEqualTo(snapshot.diagnostic());
        assertThat(snapshot.total().reservedCalls()).isEqualTo(reservations);
        assertThat(snapshot.total().pendingTelemetryCalls()).isEqualTo(unknown ? 1 : 0);
        assertThat(snapshot.policy().revision()).isEqualTo(1);
        assertThat(snapshot.spend()).hasSize(2).extracting(PushProjectSemanticBudgetPort.Spend::scope)
            .containsExactlyInAnyOrder(PushProjectSemanticBudgetPort.SpendScope.TOTAL, PushProjectSemanticBudgetPort.SpendScope.DIAGNOSTIC);
        for (var spend : snapshot.spend()) {
            assertThat(spend.physicalAttempts()).isEqualTo(reservations);
            assertThat(spend.unpricedAttempts()).isEqualTo(unknown ? 1 : 0);
            if (unknown) {
                assertThat(spend.confirmedCost()).isNull();
                assertThat(snapshot.total().heldTokens()).isPositive();
            } else {
                assertThat(spend.currency()).isEqualTo("USD");
                assertThat(spend.confirmedCost()).isEqualByComparingTo(new java.math.BigDecimal("0.000000000155").multiply(java.math.BigDecimal.valueOf(reservations)));
                assertThat(snapshot.total().chargedTokens()).isEqualTo(133L * reservations);
            }
        }
        var updated = budgets.appendPolicy(project, 1, new PushProjectSemanticBudgetPort.Limits(100, 10000000, 10, 100000), "budget-admin-fixture").block();
        assertThat(updated.policy().revision()).isEqualTo(2);
        assertThat(updated.total()).isEqualTo(snapshot.total());
        assertThatThrownBy(() -> budgets.appendPolicy(project, 1, updated.policy().limits(), "stale-admin-fixture").block())
            .hasMessage("PROJECT_BUDGET_REVISION_CONFLICT");
        assertThat(mapper.writeValueAsString(updated)).doesNotContain("ORACLE_MUST_NEVER_REACH_EXECUTION", "privateFixtureSentinel", "budget-admin-fixture");
    }

    private static PushSemanticStageAttempt alternateAttempt(PushSemanticStageAttempt original, UUID version) {
        UUID id = UUID.randomUUID();
        return new PushSemanticStageAttempt(id, original.semanticBatchId(), id, original.rowEvaluationId(), original.taskType(), null, version, 1,
            PushSemanticStageAttempt.AttemptStatus.QUEUED, original.modelFingerprint(), original.promptVersion(), original.rubricVersion(),
            original.outputSchemaVersion(), original.inputFingerprint(), null, null, 0, 0, 0, Instant.now(), null);
    }

    private static PushEvaluatorTestDependencyResolver dependencies(
        PushEvaluatorProjectReferenceResolver references,
        PushSemanticOllamaCapabilityProbe probe,
        PushSemanticTransportConfigurationPort transport,
        PushSemanticTaskContractRegistry contracts
    ) {
        var settings = mock(PushEvaluatorLlmSettingsResolver.class);
        when(settings.resolve(any(), any(), any())).thenAnswer(invocation -> {
            UUID project = invocation.getArgument(0);
            String evaluatorCode = invocation.getArgument(1);
            var configuration = invocation.getArgument(
                2,
                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration.class
            );
            return Mono.just(new PushEvaluatorLlmSettingsResolver.ResolvedSettings(
                PushEvaluatorLlmSettingsResolver.VERSION, project, evaluatorCode,
                PushEvaluatorLlmSettingsResolver.Source.SYSTEM_DEFAULT, 0, 0,
                new PushEvaluatorLlmSettingsPort.Values(
                    com.svedentsov.qa.pushquality.domain.PushLlmProvider.OLLAMA,
                    PushSemanticTaskRuntimePolicy.PINNED_MODEL,
                    configuration.temperature()
                ),
                "a".repeat(64)
            ));
        });
        PushSemanticRuntimeCapabilityPort runtime = modelName -> Mono.just(
            new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
                "fixture-runtime-v1", modelName, "fixture-manifest-v1",
                "fixture-family", "fixture-size", "fixture-quantization",
                32768, java.util.Set.of("completion")
            )
        );
        return new PushEvaluatorTestDependencyResolver(
            references, probe, transport, contracts, settings, runtime
        );
    }
}
