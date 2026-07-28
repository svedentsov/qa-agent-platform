package com.svedentsov.qa.pushquality;

import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.pushquality.agent
        .PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .ResourceKind;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation
        .ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushQualityBoundedContextArchitectureTest {

    private static final Path ROOT =
            Path.of("src/main/java/com/svedentsov/qa/pushquality");
    private static final Path FRONTEND_ROOT = Path.of(
            "src/main/resources/frontend/src/features/push-quality"
    );
    private static final List<String> LAYERS =
            List.of("api", "agent", "application", "domain", "infrastructure", "worker");
    private static final Set<String> ALLOWED_SHARED_LLM_TYPES = Set.of(
            "JsonSchemaResponseFormat",
            "LocalModelManifestReader",
            "LlmProvider",
            "LlmRequestOptions",
            "OllamaRuntimeOptions"
    );
    private static final Pattern SHARED_LLM_TYPE =
            Pattern.compile(
                    "com\\.svedentsov\\.qa\\.shared\\.llm\\."
                            + "([A-Za-z][A-Za-z0-9_]*)"
            );
    private static final List<String> PRODUCT_READ_REPOSITORIES = List.of(
            "PostgresPushAgentOpsScorecardQueryRepository.java",
            "PostgresPushEvaluationQueryRepository.java",
            "PostgresPushExportRepository.java",
            "PostgresPushMetricQueryRepository.java",
            "PostgresPushOperationalDashboardRepository.java",
            "PostgresPushReferenceSnapshotRepository.java"
    );

    @Test
    void declaresTheApprovedBoundedContextLayers() {
        assertThat(ROOT.resolve("package-info.java")).isRegularFile();
        assertThat(LAYERS)
                .allSatisfy(layer -> assertThat(ROOT.resolve(layer).resolve("package-info.java"))
                        .isRegularFile());
    }

    @Test
    void domainDoesNotDependOnFrameworkOrOuterAdapters() throws IOException {
        String imports = importsUnder(ROOT.resolve("domain"));

        assertThat(imports)
                .doesNotContain("org.springframework")
                .doesNotContain("reactor.")
                .doesNotContain("io.r2dbc")
                .doesNotContain("jakarta.")
                .doesNotContain("com.svedentsov.qa.pushquality.api")
                .doesNotContain("com.svedentsov.qa.pushquality.infrastructure")
                .doesNotContain("com.svedentsov.qa.pushquality.worker")
                .doesNotContain("com.svedentsov.qa.web");
    }

    @Test
    void applicationDependsOnOwnedPortsInsteadOfOuterAdapters()
            throws IOException {
        String imports = importsUnder(ROOT.resolve("application"));

        assertThat(imports)
                .doesNotContain(
                        "com.svedentsov.qa.pushquality.infrastructure"
                )
                .doesNotContain(
                        "com.svedentsov.qa.pushquality.agent"
                )
                .doesNotContain("com.svedentsov.qa.agent.")
                .doesNotContain("org.springframework.http")
                .doesNotContain("org.springframework.web.server");
    }

    @Test
    void productReadsUseCanonicalDatabaseProjections() {
        Path infrastructure = ROOT.resolve("infrastructure");
        String productReads = PRODUCT_READ_REPOSITORIES.stream()
                .map(infrastructure::resolve)
                .map(this::read)
                .reduce("", (left, right) -> left + '\n' + right);

        assertThat(productReads)
                .contains("push_quality_product_runs_v1")
                .doesNotContain("push_evaluation_runs");
        assertThat(read(infrastructure.resolve(
                "PostgresPushMetricQueryRepository.java"
        ))).contains("push_quality_product_row_snapshots_v1");
        assertThat(read(infrastructure.resolve(
                "PostgresPushExportRepository.java"
        ))).contains("push_quality_product_row_snapshots_v1");
        assertThat(read(infrastructure.resolve(
                "PostgresPushRowDetailRepository.java"
        ))).contains("push_quality_product_runs_v1");
    }

    @Test
    void everySourceDerivedResourceHasOneCompleteRetentionOwner() {
        var descriptors = RetainedResourceRegistry.descriptors();

        assertThat(descriptors).hasSize(ResourceKind.values().length);
        assertThat(descriptors).extracting(
                RetainedResourceRegistry.Descriptor::kind
        ).containsExactlyInAnyOrder(ResourceKind.values());
        assertThat(descriptors).allSatisfy(descriptor -> {
            assertThat(descriptor.owner()).isNotNull();
            assertThat(descriptor.deadline()).isNotNull();
            assertThat(descriptor.deleter()).isNotNull();
            assertThat(descriptor.orphanScanner()).isNotNull();
        });
    }

    @Test
    void privateArtifactStoresUseSharedCryptoAndPathPrimitives() {
        Path infrastructure = ROOT.resolve("infrastructure");
        String general = read(infrastructure.resolve(
                "EncryptedFilesystemPushQualityArtifactStore.java"
        ));
        String semantic = read(infrastructure.resolve(
                "EncryptedFilesystemPushSemanticArtifactStore.java"
        ));

        assertThat(general)
                .contains("PushQualityAesGcmCipher.create")
                .contains("PushQualityFilesystemPath.requireDirectChild")
                .doesNotContain("new SecretKeySpec", "new GCMParameterSpec");
        assertThat(semantic)
                .contains("PushQualityAesGcmCipher.create")
                .contains("PushQualityFilesystemPath.confined")
                .contains("PushQualityFilesystemPath.rejectSymlinkChain")
                .doesNotContain("new SecretKeySpec", "new GCMParameterSpec");
    }

    @Test
    void contextCannotUseKnowledgeOrGenericFileManagerServices() throws IOException {
        String imports = importsUnder(ROOT);

        assertThat(imports)
                .doesNotContain("com.svedentsov.qa.knowledge")
                .doesNotContain("com.svedentsov.qa.rag")
                .doesNotContain("com.svedentsov.qa.web.application.service.FileManagerService");
    }

    @Test
    void semanticBoundaryCannotBypassItsSecuredProviderContract()
            throws IOException {
        String source = sourceUnder(ROOT);
        Set<String> sharedLlmTypes = sharedLlmTypes(source);

        assertThat(sharedLlmTypes)
                .isSubsetOf(ALLOWED_SHARED_LLM_TYPES);
        assertThat(source)
                .doesNotContain("import com.svedentsov.qa.shared.llm.*")
                .doesNotContain("LlmGateway")
                .doesNotContain("LlmClient")
                .doesNotContain("OpenAiResponsesClient");
    }

    @Test
    void semanticCoreCannotOpenAnAlternativeNetworkClient()
            throws IOException {
        String core = sourceUnder(ROOT.resolve("agent"))
                + sourceUnder(ROOT.resolve("application"))
                + sourceUnder(ROOT.resolve("domain"))
                + sourceUnder(ROOT.resolve("worker"));

        assertThat(core)
                .doesNotContain("org.springframework.ai.")
                .doesNotContain("OllamaApi")
                .doesNotContain("ChatClient")
                .doesNotContain("WebClient")
                .doesNotContain("RestClient")
                .doesNotContain("java.net.http")
                .doesNotContain("okhttp");
    }

    @Test
    void semanticAgentCannotReachPrivateStorageOrBackendFindingWrites()
            throws IOException {
        String agent = sourceUnder(ROOT.resolve("agent"));

        assertThat(agent)
                .doesNotContain("PushSemanticFindingPort")
                .doesNotContain("PrivateArtifactStore")
                .doesNotContain("PushSemanticPrivateArtifactPort")
                .doesNotContain("DatabaseClient")
                .doesNotContain("io.r2dbc")
                .doesNotContain("TransactionalOperator");
    }

    @Test
    void semanticWorkflowHasTypedStageAndAttemptOwners() {
        Path application = ROOT.resolve("application");
        String compatibility = read(application.resolve(
                "PushRowSemanticInitialEvaluationService.java"
        ));
        String runtimeCompatibility = read(application.resolve(
                "PushRowSemanticRuntimeService.java"
        ));
        String workflow = read(application.resolve(
                "PushRowSemanticWorkflowFacade.java"
        ));
        String initial = read(application.resolve(
                "PushSemanticInitialStageOrchestrator.java"
        ));
        String verification = read(application.resolve(
                "PushSemanticVerificationStageOrchestrator.java"
        ));
        String remediation = read(application.resolve(
                "PushSemanticRemediationStageOrchestrator.java"
        ));
        String attempts = read(application.resolve(
                "PushSemanticStageAttemptExecutor.java"
        ));
        String receipts = read(application.resolve(
                "PushSemanticStageReceiptMapper.java"
        ));

        assertThat(compatibility.lines().count()).isLessThanOrEqualTo(1_500);
        assertThat(compatibility)
                .contains("PushSemanticInitialStageOrchestrator")
                .contains("PushSemanticVerificationStageOrchestrator")
                .contains("PushSemanticRemediationStageOrchestrator")
                .doesNotContain("private final PushSemanticStagePlanner")
                .doesNotContain("private final PushSemanticAgentInvoker")
                .doesNotContain("queueAndStart(")
                .doesNotContain("invoker.invoke(");
        assertThat(runtimeCompatibility.lines().count())
                .isLessThanOrEqualTo(200);
        assertThat(runtimeCompatibility)
                .contains("private final PushRowSemanticWorkflowFacade")
                .doesNotContain("validateInitial(")
                .doesNotContain("validateVerification(")
                .doesNotContain("validateRemediation(");
        assertThat(workflow)
                .contains("validateInitial(")
                .contains("validateVerification(")
                .contains("validateRemediation(")
                .contains("persistence.persist(")
                .contains("cacheCompletion(");
        assertThat(initial)
                .contains("planner.planInitialStages(")
                .doesNotContain("planVerificationStages(")
                .doesNotContain("planRemediationStages(");
        assertThat(verification)
                .contains("planner.planVerificationStages(")
                .doesNotContain("planInitialStages(")
                .doesNotContain("planRemediationStages(");
        assertThat(remediation)
                .contains("planner.planRemediationStages(")
                .doesNotContain("planInitialStages(")
                .doesNotContain("planVerificationStages(");
        assertThat(attempts)
                .contains("runtime.queueAndStart(")
                .contains("runtime.completeSuccess(")
                .contains("runtime.completeFailure(")
                .contains("receipts.map(");
        assertThat(receipts)
                .contains("switch (result.status())")
                .doesNotContain("AgentResult");
    }

    @Test
    void genericSemanticAgentDetailsHaveOneDecoderBoundary()
            throws IOException {
        String application = sourceUnder(ROOT.resolve("application"));
        String securedInvoker = read(ROOT.resolve("agent").resolve(
                "SecuredPushSemanticAgentInvoker.java"
        ));
        String decoder = read(ROOT.resolve("agent").resolve(
                "PushSemanticAgentResultAdapter.java"
        ));

        assertThat(application).doesNotContain("AgentResult");
        assertThat(securedInvoker).doesNotContain(".details()");
        assertThat(decoder)
                .contains("Result adapt(AgentResult result)")
                .contains("result.details()");
    }

    @Test
    void calibrationPipelineHasDedicatedOwnersAndFrozenInputs() {
        Path application = ROOT.resolve("application");
        String harness = read(application.resolve(
                "PushSemanticCalibrationHarness.java"
        ));
        String runner = read(application.resolve(
                "PushSemanticProviderCalibrationRunner.java"
        ));
        String evaluator = read(application.resolve(
                "PushSemanticCalibrationTaskEvaluator.java"
        ));
        String accumulator = read(application.resolve(
                "PushSemanticCalibrationMetricsAccumulator.java"
        ));
        String provider = read(application.resolve(
                "PushSemanticCalibrationProviderExecutor.java"
        ));
        String scheduler = read(application.resolve(
                "PushSemanticCalibrationScheduler.java"
        ));
        String observationEvaluator = read(application.resolve(
                "PushSemanticCalibrationObservationEvaluator.java"
        ));
        String workPlanner = read(application.resolve(
                "PushSemanticCalibrationWorkPlanner.java"
        ));
        String publisher = read(application.resolve(
                "PushSemanticCalibrationReportPublisher.java"
        ));

        assertThat(harness.lines().count()).isLessThanOrEqualTo(650);
        assertThat(harness)
                .contains("PushSemanticCalibrationTaskEvaluator")
                .contains("PushSemanticCalibrationReportPublisher")
                .doesNotContain("class MetricAccumulator")
                .doesNotContain("thresholdFailures(")
                .doesNotContain("provider.execute(");
        assertThat(runner.lines().count()).isLessThanOrEqualTo(600);
        assertThat(runner)
                .contains("private final PushSemanticCalibrationScheduler")
                .doesNotContain("Flux.fromIterable(")
                .doesNotContain("provider.execute(")
                .doesNotContain("inspectPinnedOllama(");
        assertThat(evaluator)
                .contains("diagnoseOracleMismatch(")
                .contains("expectedSemanticCode(")
                .doesNotContain("CalibrationReport");
        assertThat(evaluator.lines().count()).isLessThanOrEqualTo(500);
        assertThat(accumulator)
                .contains("class MetricAccumulator")
                .contains("acceptStability(")
                .contains("weightedKappa(")
                .doesNotContain("provider.execute(");
        assertThat(accumulator.lines().count()).isLessThanOrEqualTo(600);
        assertThat(provider)
                .contains("provider.execute(request)")
                .contains("responseGuard.inspectPinnedOllama")
                .contains("decoder.decodeGuarded")
                .contains("outputValidator.validate")
                .contains("groundingValidator.validate")
                .doesNotContain("harness.evaluate(");
        assertThat(provider.lines().count()).isLessThanOrEqualTo(650);
        assertThat(scheduler)
                .contains("Flux.fromIterable(units)")
                .contains("workPlanner.workUnits(")
                .contains("observations.project(")
                .contains("attempts.executeAttempt(")
                .doesNotContain("provider.execute(")
                .doesNotContain("thresholdFailures(")
                .doesNotContain("switch (output)");
        assertThat(scheduler.lines().count()).isLessThanOrEqualTo(500);
        assertThat(observationEvaluator)
                .contains("switch (output)")
                .contains("failed(")
                .contains("baseObservation(")
                .doesNotContain("provider.execute(")
                .doesNotContain("Flux.fromIterable(");
        assertThat(observationEvaluator.lines().count())
                .isLessThanOrEqualTo(500);
        assertThat(workPlanner)
                .contains("workUnits(")
                .contains("verificationInput(")
                .contains("remediationInput(")
                .doesNotContain("provider.execute(")
                .doesNotContain("CalibrationReport");
        assertThat(workPlanner.lines().count()).isLessThanOrEqualTo(400);
        assertThat(publisher)
                .contains("validateCoverage(")
                .contains("denominatorFailures(")
                .contains("thresholdFailures(")
                .contains("reportDigest(")
                .doesNotContain("provider.execute(");
        assertThat(publisher.lines().count()).isLessThanOrEqualTo(550);

        Path calibration = Path.of(
                "src/main/resources/pushquality/calibration"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-clustering-ru-mxbai-v1.manifest.json"
        ))).isEqualTo(
                "3949e0f187b0c32cbf71020675215255"
                        + "f06997a24b75d2c2eeca4c92f8a140f9"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-ru-oracle-corpus-v1.manifest.json"
        ))).isEqualTo(
                "210dc8d63119a58cc6bb026952420736e"
                        + "da0f33eb98eefe93387e9a3c51f8fc7"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-ru-oracle-corpus-v2.manifest.json"
        ))).isEqualTo(
                "7871e2ba5d2f6654f39412c4dc24dd90"
                        + "02237730c08de031b7227cb1235ad9a1"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-ru-oracle-corpus-v3.manifest.json"
        ))).isEqualTo(
                "0f8e6d267556ee13c2d9d9a5e60a958"
                        + "f1f98a88b20997e4ebb7603f2b6cfadcc"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-ru-oracle-corpus-v4.manifest.json"
        ))).isEqualTo(
                "cb6f98397e254890bba63e83bc72322f"
                        + "3a7f6f8d6e60c983b0887e8e341c9749"
        );
        assertThat(canonicalTextSha256(calibration.resolve(
                "push-semantic-ru-oracle-corpus-v5.manifest.json"
        ))).isEqualTo(
                "d90bb04e51cbc893ddf9696b280d98ab"
                        + "8ea84028810223d782b38b31dfa0d070"
        );
    }

    @Test
    void frontendPagesOnlyComposeOwnedWorkspacesAndAsyncContracts() {
        Map<String, String> entrypoints = Map.of(
                "PushQualityPage.tsx", "PushQualityWorkspace",
                "PushQualityRowPage.tsx", "PushQualityRowWorkspace",
                "PushOperationalDashboardPage.tsx",
                "PushOperationalDashboardWorkspace",
                "PushReferenceSnapshotsPage.tsx",
                "PushReferenceSnapshotsWorkspace",
                "PushPersonalizationLabPage.tsx",
                "PushPersonalizationLabWorkspace"
        );
        entrypoints.forEach((file, workspace) -> {
            String source = read(FRONTEND_ROOT.resolve(file));
            assertThat(source.lines().count())
                    .as("%s must stay a thin route entrypoint", file)
                    .isLessThanOrEqualTo(10);
            assertThat(source)
                    .contains(workspace)
                    .doesNotContain("useQuery(")
                    .doesNotContain("useMutation(")
                    .doesNotContain("useEffect(")
                    .doesNotContain("useState(")
                    .doesNotContain("useRouter(");
        });

        String personalization = read(FRONTEND_ROOT.resolve(
                "PushPersonalizationLabWorkspace.tsx"
        ));
        assertThat(personalization)
                .contains("usePushPersonalizationResources(")
                .contains("usePushPersonalizationCommands({")
                .contains("<PushPersonalizationDiagnosticsPanel")
                .doesNotContain("useQuery(")
                .doesNotContain("useMutation(");
        assertThat(personalization.lines().count())
                .isLessThanOrEqualTo(600);
        assertThat(read(FRONTEND_ROOT.resolve(
                "usePushPersonalizationResources.ts"
        )).lines().count()).isLessThanOrEqualTo(150);
        assertThat(read(FRONTEND_ROOT.resolve(
                "usePushPersonalizationCommands.ts"
        )).lines().count()).isLessThanOrEqualTo(400);

        String diagnostics = read(FRONTEND_ROOT.resolve(
                "PushPersonalizationDiagnosticsPanel.tsx"
        ));
        String references = read(FRONTEND_ROOT.resolve(
                "PushReferenceSnapshotsWorkspace.tsx"
        ));
        assertThat(diagnostics).contains("<PushAsyncState");
        assertThat(references).contains("<PushAsyncState");
        assertThat(read(FRONTEND_ROOT.resolve(
                "PushAsyncState.tsx"
        ))).contains(
                "'stale-error'",
                "role=\"alert\"",
                "Повторить загрузку:"
        );

        assertThat(FRONTEND_ROOT.resolve(
                "PushQualityPage.test.tsx"
        )).doesNotExist();
        assertThat(read(FRONTEND_ROOT.resolve(
                "PushQualityPage.testHarness.tsx"
        )).lines().count()).isLessThanOrEqualTo(750);
        assertThat(List.of(
                "PushQualityPage.navigation.test.tsx",
                "PushQualityPage.workflow.test.tsx",
                "PushQualityPage.results.test.tsx"
        )).allSatisfy(file -> assertThat(read(
                FRONTEND_ROOT.resolve(file)
        ).lines().count()).isLessThanOrEqualTo(900));

        assertThat(read(FRONTEND_ROOT.resolve(
                "pushQualityDownloads.ts"
        ))).contains("URL.createObjectURL(blob)");
        assertThat(read(FRONTEND_ROOT.resolve(
                "PushEvaluationHistory.tsx"
        ))).doesNotContain("URL.createObjectURL(");
        assertThat(read(FRONTEND_ROOT.resolve(
                "PushFindingsTable.tsx"
        ))).doesNotContain("URL.createObjectURL(");
        assertThat(read(FRONTEND_ROOT.resolve(
                "PushQualityRowWorkspace.tsx"
        ))).doesNotContain("URL.createObjectURL(");
    }

    @Test
    void declaresExactlyOnePushQualityPlatformAgent()
            throws IOException {
        String otherLayers = sourceUnder(ROOT.resolve("api"))
                + sourceUnder(ROOT.resolve("application"))
                + sourceUnder(ROOT.resolve("domain"))
                + sourceUnder(ROOT.resolve("infrastructure"))
                + sourceUnder(ROOT.resolve("worker"));
        var scanner =
                new ClassPathScanningCandidateComponentProvider(
                        false
                );
        scanner.addIncludeFilter(
                new AssignableTypeFilter(QaAgent.class)
        );
        Set<String> agentTypes = scanner.findCandidateComponents(
                "com.svedentsov.qa.pushquality"
        ).stream().map(definition ->
                definition.getBeanClassName()
        ).collect(java.util.stream.Collectors.toSet());

        assertThat(agentTypes).containsExactly(
                PushMessageSemanticEvaluatorAgent.class.getName()
        );
        assertThat(ToolAgent.class.isAssignableFrom(
                PushMessageSemanticEvaluatorAgent.class
        )).isFalse();
        assertThat(otherLayers)
                .doesNotContain("implements QaAgent")
                .doesNotContain("@AgentMetadata");
    }

    @Test
    void repositoriesRemainProxyableForSpringExceptionTranslation()
            throws ClassNotFoundException {
        var scanner =
                new ClassPathScanningCandidateComponentProvider(
                        false
                );
        scanner.addIncludeFilter(
                new AnnotationTypeFilter(Repository.class)
        );
        Set<Class<?>> repositoryTypes = scanner.findCandidateComponents(
                "com.svedentsov.qa.pushquality"
        ).stream()
                .map(definition -> definition.getBeanClassName())
                .map(this::loadClass)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(repositoryTypes).isNotEmpty();
        assertThat(repositoryTypes).allSatisfy(type ->
                assertThat(Modifier.isFinal(type.getModifiers()))
                        .as("%s must be proxyable", type.getName())
                        .isFalse()
        );
    }

    @Test
    void multiConstructorComponentsSelectTheirProductionConstructor() {
        var scanner =
                new ClassPathScanningCandidateComponentProvider(
                        false
                );
        scanner.addIncludeFilter(
                new AnnotationTypeFilter(Component.class)
        );
        Set<Class<?>> componentTypes = scanner.findCandidateComponents(
                "com.svedentsov.qa.pushquality"
        ).stream()
                .map(definition -> definition.getBeanClassName())
                .map(this::loadClass)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(componentTypes).isNotEmpty();
        assertThat(componentTypes).allSatisfy(type -> {
            var constructors = type.getDeclaredConstructors();
            if (constructors.length > 1) {
                assertThat(Arrays.stream(constructors).anyMatch(
                        constructor -> constructor.isAnnotationPresent(
                                Autowired.class
                        )
                )).as(
                        "%s must select one production constructor",
                        type.getName()
                ).isTrue();
            }
        });
    }

    private String importsUnder(Path root) throws IOException {
        try (var files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java"))
                    .flatMap(path -> read(path).lines())
                    .map(String::strip)
                    .filter(line -> line.startsWith("import "))
                    .reduce("", (left, right) -> left + '\n' + right);
        }
    }

    private String sourceUnder(Path root) throws IOException {
        try (var files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".java"))
                    .map(this::read)
                    .reduce("", (left, right) -> left + '\n' + right);
        }
    }

    private Set<String> sharedLlmTypes(String source) {
        var matcher = SHARED_LLM_TYPE.matcher(source);
        Set<String> types = new LinkedHashSet<>();
        while (matcher.find()) {
            types.add(matcher.group(1));
        }
        return Set.copyOf(types);
    }

    private String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private String canonicalTextSha256(Path path) {
        try {
            byte[] canonicalBytes = Files.readString(
                            path,
                            StandardCharsets.UTF_8
                    )
                    .replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(canonicalBytes)
            );
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException(error);
        }
    }
}
