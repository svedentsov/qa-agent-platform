package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestOperationalPort.Bootstrap;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestOperationalPort.Input;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Create;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.Status;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import io.r2dbc.spi.ConnectionFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Runs real diagnostic adapters against the fully upgraded modular schema. No model/HTTP call.
 */
final class PushEvaluatorOperationalFullSchemaFixture {
    static void verify(Statement sql, ConnectionFactory factory, java.nio.file.Path artifactRoot) throws Exception {
        UUID project = UUID.randomUUID(), dataset = UUID.randomUUID(), revision = UUID.randomUUID(), item = UUID.randomUUID();
        sql.execute("""
            INSERT INTO test_case_projects(id,name,created_by) VALUES('%s','Diagnostic schema fixture','migration-test');
            INSERT INTO push_quality_datasets(id,project_id,name,purpose,created_by,created_at,updated_by,updated_at)
            VALUES('%s','%s','Diagnostic inputs','CALIBRATION','migration-test',now(),'migration-test',now());
            INSERT INTO push_quality_dataset_items(id,project_id,dataset_id,item_name,push_title,push_body,locale,platform,campaign_type,
                overall_verdict,label_status,created_by,created_at,updated_by,updated_at)
            VALUES('%s','%s','%s','Input','Title','Body','ru','PUSH','PROMO','PASS','LABELED','migration-test',now(),'migration-test',now());
            INSERT INTO push_quality_dataset_revisions(id,project_id,dataset_id,revision_number,dataset_revision,purpose,item_count,content_sha256,created_by,created_at)
            VALUES('%s','%s','%s',1,1,'CALIBRATION',1,repeat('a',64),'migration-test',now());
            INSERT INTO push_quality_dataset_revision_items(revision_id,item_id,project_id,dataset_id,ordinal,item_revision,item_name,input_snapshot,oracle_snapshot,label_status)
            VALUES('%s','%s','%s','%s',1,1,'Input','{"id":"synthetic-recipient","title":"Title","body":"Body"}','{}','LABELED');
            """.formatted(project, dataset, project, item, project, dataset, revision, project, dataset, revision, item, project, dataset));
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var database = DatabaseClient.create(factory);
        var transactions = new R2dbcTransactionManager(factory);
        var globals = new PostgresPushGlobalEvaluatorRepository(database, mapper, transactions);
        var version = globals.listDefinitions().filter(definition -> definition.currentVersionId() != null)
            .concatMap(definition -> globals.findVersion(definition.evaluatorCode(), definition.currentVersionId()))
            .filter(value -> value.runtimeConfiguration().mechanism() == ExecutionMechanism.LLM
                && value.content().requiredReferenceTypes().isEmpty()
                && value.runtimeConfiguration().inputs().stream().noneMatch(input -> input.source() == InputSource.PROJECT_REFERENCE))
            .next().block(Duration.ofSeconds(30));
        assertThat(version).as("an installed exact LLM version without project references").isNotNull();
        var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
        var compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
        var lineage = new PushEvaluatorPromptLineageCompiler(new PushGlobalEvaluatorPromptMaterialResolver(globals, compiler));
        var materialFactory = new PushEvaluatorSavedVersionMaterialFactory(compiler, lineage);
        var material = materialFactory.freeze(project, version, Map.of(), Map.of()).block();
        var refs = mock(PushEvaluatorProjectReferenceResolver.class);
        when(refs.resolveMaterialManifest(any(), any())).thenReturn(Mono.just(List.of()));
        var probe = mock(PushSemanticOllamaCapabilityProbe.class);
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision("fixture-capability-v1", true, List.of(), "d".repeat(64))));
        var transport = mock(PushSemanticTransportConfigurationPort.class);
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
        var dependencies = dependencies(refs, probe, transport, contracts).capture(material, version).block();
        var jobs = new PostgresPushEvaluatorTestRunRepository(database, mapper, transactions);
        var snapshot = jobs.create(new Create(UUID.randomUUID(), project, dataset, revision, material, dependencies, List.of(item), "1".repeat(64), "migration-test", Instant.now())).block();
        var work = new PostgresPushEvaluatorTestWorkRepository(database, jobs, transactions);
        var lease = work.claimNext("full-schema-worker", Duration.ofMinutes(5)).block();
        assertThat(lease.runId()).isEqualTo(snapshot.job().id());
        var runtime = PushEvaluatorTestRuntimeSnapshot.freeze(snapshot.job(), contracts, lease.claimedAt(), lease.claimedAt().plusSeconds(3600));
        var executionItem = snapshot.items().getFirst().executionItemId();
        var command = new Bootstrap(runtime, List.of(new Input(executionItem, "5".repeat(64), "6".repeat(64), "pushquality://projects/" + project + "/runs/" + runtime.runId() + "/normalized/" + executionItem)));
        var operational = new PostgresPushEvaluatorTestOperationalRepository(database, jobs, mapper, transactions);
        assertThat(operational.bootstrap(command).block()).isEqualTo(runtime);
        assertThat(operational.find(project, runtime.runId()).block()).isEqualTo(runtime);
        assertThat(work.nextItem(lease).block().executionItemId()).isEqualTo(executionItem);
        assertThat(work.nextItem(lease).block().executionItemId()).isEqualTo(executionItem);
        assertThat(work.renew(lease, Duration.ofMinutes(5)).block()).isTrue();
        assertThat(jobs.loadInputs(project, runtime.runId()).collectList().block()).hasSize(1);
        var completion = new PostgresPushEvaluatorTestCompletionRepository(database, jobs, work, mapper, transactions);
        assertThat(completion.complete(lease, work.nextItem(lease).block(), null, "TEST_SCHEMA_FIXTURE_FAILURE").block().job().status()).isEqualTo(Status.FAILED);
        assertThat(database.sql("SELECT status FROM push_evaluation_runs WHERE id=:run").bind("run", runtime.runId())
            .map((row, metadata) -> row.get("status", String.class)).one().block()).isEqualTo("FAILED");
        work.release(lease).block();
        assertThatThrownBy(() -> work.requireOwned(lease).block()).isInstanceOf(FencedLeaseRunner.LeaseLostException.class);

        // Application worker + encrypted private storage + common deterministic
        // executor + all PostgreSQL adapters. No HTTP or provider call.
        var deterministicVersion = globals.listDefinitions().filter(definition -> definition.currentVersionId() != null)
            .concatMap(definition -> globals.findVersion(definition.evaluatorCode(), definition.currentVersionId()))
            .filter(value -> value.runtimeConfiguration().mechanism() == ExecutionMechanism.DETERMINISTIC
                && value.content().requiredReferenceTypes().isEmpty()
                && value.runtimeConfiguration().inputs().stream().noneMatch(input -> input.source() == InputSource.PROJECT_REFERENCE))
            .next().block(Duration.ofSeconds(30));
        assertThat(deterministicVersion).isNotNull();
        var exact = materialFactory.freeze(project, deterministicVersion, Map.of(), Map.of()).block();
        var dictionaries = mock(PushProjectDictionaryPort.class);
        var exactReferences = new PushEvaluatorProjectReferenceResolver(dictionaries);
        var resolver = dependencies(exactReferences, probe, transport, contracts);
        clearInvocations(probe, transport);
        var frozen = resolver.capture(exact, deterministicVersion).block();
        var queued = jobs.create(new Create(UUID.randomUUID(), project, dataset, revision, exact, frozen, List.of(item), "2".repeat(64), "migration-test", Instant.now())).block();
        byte[] testKey = new byte[32];
        new java.security.SecureRandom().nextBytes(testKey);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        java.util.Arrays.fill(testKey, (byte) 0);
        var artifacts = new PostgresPushQualityDatasetArtifactStore(database);
        var batches = mock(PushSemanticBatchService.class);
        var attempts = mock(PushSemanticStageAttemptExecutor.class);
        var results = mock(PushSemanticStageResultReadPort.class);
        var progress = spy(new PostgresPushEvaluatorProgressProjection(database, mapper));
        var executor = new PushConfigurableEvaluatorExecutionService(
            new PushSemanticStagePlanner(batches, new PushSemanticPromptEnvelopeFactory(contracts), contracts), attempts, results,
            mock(PushSemanticOutputValidator.class), mock(PushEvidenceGroundingValidator.class),
            new PushConfigurableEvaluatorDeterministicEngine(),
            new PushConfigurableEvaluatorSharedCallPlanner(lineage, false), progress);
        var cancellation = new PostgresPushEvaluatorTestCancellationRepository(database, jobs, work, completion,
            new PostgresPushSemanticStageAttemptAdapter(database), new PostgresPushEvaluatorUsageAttributionAdapter(database),
            new PostgresSemanticBudgetLedgerAdapter(database), transactions);
        var processor = new PushEvaluatorTestRunProcessor(work, jobs, operational, completion, cancellation,
            new PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(), mapper), artifacts, new PushRecipientIdentityHasher(properties), globals,
            resolver, exactReferences, new PushConfigurableEvaluatorSelector(), executor, contracts, mock(PushWorkerLeaseMetricsPort.class));
        var finished = processor.processNext().block(Duration.ofSeconds(30));
        if (finished.failure() != null)
            throw new AssertionError("Diagnostic worker failed on fully migrated schema", finished.failure());
        assertThat(finished.status()).isEqualTo(FencedLeaseRunner.FenceStatus.COMPLETED);
        assertThat(finished.value().job().id()).isEqualTo(queued.job().id());
        assertThat(finished.value().job().status()).isEqualTo(Status.COMPLETED);
        var finishedItem = finished.value().items().getFirst();
        assertThat(artifacts.readNormalizedRow(project, queued.job().id(), finishedItem.executionItemId()).block().title()).isEqualTo("Title");
        var canonical = database.sql("SELECT display_metrics_json::text AS json FROM push_row_evaluations WHERE id=:id")
            .bind("id", PushEvaluatorTestRuntimeSnapshot.evaluationId(finishedItem.executionItemId())).map((row, metadata) -> row.get("json", String.class)).one().block();
        var result = mapper.readTree(canonical).path("evaluatorResults").get(0);
        assertThat(result.path("evaluatorVersionId").asText()).isEqualTo(deterministicVersion.versionId().toString());
        assertThat(result.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(result.path("decisionAuthority").asText()).isEqualTo("ADVISORY");
        assertThat(canonical).doesNotContain("liveEvaluatorResults", "synthetic-recipient");
        var output = org.mockito.ArgumentCaptor.forClass(com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorTaskOutput.class);
        org.mockito.Mockito.verify(progress).project(eq(project), eq(queued.job().id()), eq(PushEvaluatorTestRuntimeSnapshot.evaluationId(finishedItem.executionItemId())), output.capture());
        assertThatThrownBy(() -> progress.project(project, queued.job().id(), PushEvaluatorTestRuntimeSnapshot.evaluationId(finishedItem.executionItemId()), output.getValue()).block())
            .hasMessageContaining("projection target is unavailable");
        verifyNoInteractions(probe, transport, dictionaries, batches, attempts, results);
        assertThat(processor.processNext().block()).isNull();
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
