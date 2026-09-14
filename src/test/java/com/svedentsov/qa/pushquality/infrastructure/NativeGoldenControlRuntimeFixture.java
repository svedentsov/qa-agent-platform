package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationStartService;
import com.svedentsov.qa.pushquality.application.run.PushEvaluationUploadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetRepository;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramPort.EvaluatorCandidate;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushPermissionAdapter;
import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory.*;

import static org.mockito.Mockito.*;

/**
 * Real launch, exact material, runtime snapshot and PostgreSQL enqueue. Only hardware inspection is simulated.
 */
final class NativeGoldenControlRuntimeFixture {
    record Frozen(RuntimeConfiguration runtime, String planDigest, EvaluatorBinding binding) {
    }

    record Runtime(PushDatasetTestRunService launches, PushSemanticRuntimeCapabilityPort capabilities,
                   java.util.concurrent.atomic.AtomicBoolean unobservedAdmission) {
    }

    static Frozen publication(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper,
                              UUID project, UUID profile, EvaluatorCandidate evaluator, ArrayNode references) {
        var globals = new PostgresPushGlobalEvaluatorRepository(db, mapper, tx);
        var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
        var materials = new PushEvaluatorSavedVersionMaterialFactory(new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts), lineages(globals));
        var version = globals.findVersion(evaluator.evaluatorCode(), UUID.fromString(evaluator.profileBinding().path("evaluatorVersionId").asText()))
            .block(Duration.ofSeconds(20));
        var material = materials.freeze(project, version, Map.of(), Map.of()).block(Duration.ofSeconds(20));
        var canonical = material.bindings().getFirst();
        // Historical profile publications retain their own definition digest.
        // Using only canonical saved-version bindings here hid admission/execution drift.
        var binding = new EvaluatorBinding(canonical.evaluatorCode(), canonical.familyCode(), canonical.taskType(),
            canonical.evaluatorVersionId(), canonical.evaluatorVersion(), "b".repeat(64),
            canonical.promptVersion(), canonical.promptDigest(), canonical.executionConfiguration());
        var bindings = List.of(binding);
        var lineage = EvaluatorPromptLineage.materialized(bindings, canonical.promptDigest());
        var compiler = new PushProfilePublicationCompiler(mapper, new PushProfileDraftValidator(mapper));
        var formula = compiler.compileScoreFormula(new ScoreFormulaDefinition(FORMULA_SCHEMA_VERSION, Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("CONTROL", "Контроль", 100, 0, GroupAggregation.AVERAGE, true, true)),
            List.of(new EvaluatorWeight(binding.evaluatorCode(), binding.evaluatorVersionId(), "CONTROL", 100, EvaluatorAggregation.AVERAGE, true, true)),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE, BigDecimal.ONE,
            List.of(new DisplayBand("CONTROL", "Контроль", BigDecimal.ZERO, BigDecimal.ONE, "control")),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 2), List.of()));
        var policy = new ProfileScorePolicy(Map.of(binding.evaluatorCode(), 100), 75, 75, "SHOW", formula,
            compiler.compileDecisionPolicy(migratedCurrentBehaviorDecisionPolicy()));
        return new Frozen(new RuntimeConfiguration(RUNTIME_CONFIGURATION_VERSION, profile,
            com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog.CURRENT,
            formula.formulaDigest(), "ADVISORY", policy, lineage), PushEvaluatorExecutionPlan.compileBindings(bindings).digest(), binding);
    }

    static Runtime create(DatabaseClient db, R2dbcTransactionManager tx, ObjectMapper mapper,
                          PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
                          PostgresPushDatasetRepository datasets, PostgresPushDatasetTestRunRepository runs,
                          PostgresPushQualityDatasetArtifactStore artifacts) {
        var globals = new PostgresPushGlobalEvaluatorRepository(db, mapper, tx);
        var lineages = lineages(globals);
        var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
        var compiler = new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts);
        var materials = new PushEvaluatorSavedVersionMaterialFactory(compiler, lineages);
        var references = new PushEvaluatorProjectReferenceResolver(new PostgresPushProjectDictionaryRepository(db, mapper, new PushProjectDictionaryCodec(), tx));
        var settings = new PushEvaluatorLlmSettingsResolver(new PostgresPushEvaluatorLlmSettingsRepository(db, tx), mapper);
        var capabilities = mock(PushSemanticRuntimeCapabilityPort.class);
        when(capabilities.inspect(anyString())).thenAnswer(call -> Mono.just(new PushSemanticRuntimeCapabilityPort.RuntimeFacts(
            "native-control-technical-runtime-v1", call.getArgument(0), "f".repeat(64), "gptoss", "20b", "Q4_K_M", 131072, Set.of("completion"))));
        var probe = mock(PushSemanticOllamaCapabilityProbe.class);
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(
            "native-control-capability-v1", true, List.of(), "f".repeat(64))));
        var transport = mock(PushSemanticTransportConfigurationPort.class);
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1", 180000, 10000, 262144));
        var unobservedAdmission = new java.util.concurrent.atomic.AtomicBoolean();
        var dependencies = spy(new PushEvaluatorControlDependencyCapture(globals, materials,
            new PushEvaluatorTestDependencyResolver(references, probe, transport, contracts, settings, capabilities)));
        doAnswer(call -> ((Mono<PushEvaluatorTestDependencies>) call.callRealMethod()).map(snapshot -> {
            if (!unobservedAdmission.get()) return snapshot;
            var observed = snapshot.inference();
            var historical = new PushSemanticResolvedInferenceManifest.Manifest(PushSemanticResolvedInferenceManifest.VERSION,
                observed.runtimePolicyVersion(), observed.taskType(), observed.provider(), observed.modelName(), observed.modelSource(),
                observed.projectDefaultModelRevision(), observed.projectDefaultModelRevisionStatus(), observed.maxOutputTokens(),
                observed.options(), observed.providerTimeoutPolicyMillis(), observed.structuredOutputMode(), observed.toolsEnabled(),
                observed.streamEnabled(), null, null);
            return new PushEvaluatorTestDependencies(snapshot.snapshotVersion(), snapshot.projectId(), snapshot.evaluatorVersionId(),
                snapshot.materialFingerprint(), snapshot.mechanism(), historical, snapshot.transport(),
                new PushEvaluatorTestDependencies.Capability("native-control-capability-v1", "f".repeat(64)),
                snapshot.references(), snapshot.runtimeContracts(), null);
        })).when(dependencies).capture(any(), any());
        var publications = new PostgresPushEvaluatorProfilePublicationRepository(db, mapper);
        var defaults = new PostgresPushEvaluatorProfileDefaultRepository(db);
        var runtime = new DefaultPushProfileRuntimeSnapshotResolver(globals, settings, capabilities);
        var audit = mock(PushQualityAuditPort.class);
        when(audit.uploadCompleted(any())).thenReturn(Mono.empty());
        when(audit.preflightCompleted(any())).thenReturn(Mono.empty());
        when(audit.evaluationStarted(any())).thenReturn(Mono.empty());
        var receipts = new PushQualityAuditReceiptBoundary(
            new PlatformPushAuditReceiptAdapter(
                new PostgresAuditRuntimeSourceReceiptWriter(
                    db,
                    new AuditRuntimeSourceReceiptOwnershipValidator()
                )
            ),
            tx
        );
        var operationalIdentity =
            new com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter();
        var operationalTelemetry = mock(PushQualityTelemetryPort.class);
        var operationalMetrics = mock(PushQualityMetricsPort.class);
        var evaluationRuns = new PostgresPushEvaluationRunRepository(
            db,
            tx,
            mapper,
            audit,
            receipts,
            com.svedentsov.qa.pushquality.application.PushQualityPortTestDoubles.metrics(),
            new PostgresPushProjectSemanticBudgetRepository(db, mapper, tx)
        );
        var operationalUploads = new PushEvaluationUploadService(
            projects,
            operationalIdentity,
            artifacts,
            new ApacheCommonsPushCsvParser(),
            new XlsxAwarePushUploadNormalizer(),
            evaluationRuns,
            audit,
            receipts,
            Clock.systemUTC(),
            operationalMetrics,
            operationalTelemetry
        );
        var evaluatorRuntimeProfiles = mock(PushEvaluatorProfileRuntimeSelector.class);
        var evaluatorDefaults = new PushEvaluatorProfileDefaultService(
            projects,
            new PlatformPushPermissionAdapter(permissions),
            publications,
            defaults,
            Clock.systemUTC()
        );
        var operationalStarts = new PushEvaluationStartService(
            projects,
            operationalIdentity,
            evaluationRuns,
            mapper,
            Clock.systemUTC(),
            operationalTelemetry,
            new PostgresPushReferenceSnapshotRepository(db, mapper),
            runtime,
            evaluatorRuntimeProfiles,
            evaluatorDefaults
        );
        return new Runtime(new PushDatasetTestRunService(projects, permissions, datasets, runs, publications, globals, lineages,
            operationalUploads, operationalStarts, artifacts, Clock.systemUTC(), mapper, dependencies),
            capabilities, unobservedAdmission);
    }

    private static PushEvaluatorPromptLineageCompiler lineages(PushGlobalEvaluatorPort globals) {
        var contracts = new PushSemanticTaskContractRegistry(new PushSemanticRubricRegistry(), new PushSemanticOutputSchemaRegistry());
        return new PushEvaluatorPromptLineageCompiler(new PushGlobalEvaluatorPromptMaterialResolver(globals,
            new PushEvaluatorPromptCompiler(new PushEvaluatorPromptLintValidator(), contracts)));
    }
}
