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
import java.util.*;
import java.util.regex.Matcher;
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
        List.of(
            "api",
            "agent",
            "application",
            "configuration",
            "domain",
            "infrastructure",
            "worker"
        );
    private static final Set<String> ALLOWED_SHARED_LLM_TYPES = Set.of(
        "LocalModelManifestReader"
    );
    private static final Pattern SHARED_LLM_TYPE =
        Pattern.compile(
            "com\\.svedentsov\\.qa\\.shared\\.llm\\."
                + "([A-Za-z][A-Za-z0-9_]*)"
        );
    private static final List<String> PORTABLE_CORE_LAYERS = List.of(
        "domain",
        "application",
        "worker"
    );
    private static final List<String> HOST_TYPE_IMPORT_PREFIXES = List.of(
        "com.svedentsov.qa.iam.",
        "com.svedentsov.qa.projects.",
        "com.svedentsov.qa.tms.",
        "com.svedentsov.qa.agentops.",
        "com.svedentsov.qa.agent.",
        "com.svedentsov.qa.shared.llm.",
        "com.svedentsov.qa.pushquality.integration.platform."
    );
    private static final Pattern FULLY_QUALIFIED_HOST_TYPE = Pattern.compile(
        "com\\.svedentsov\\.qa\\.(?:iam|projects|tms|agentops|agent|"
            + "shared\\.llm|pushquality\\.integration\\.platform)"
            + "(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+(?:\\.\\*)?"
    );
    private static final Map<Path, CoreHostDependencyExclusion>
        REGISTERED_GOLDEN_HOST_DEPENDENCIES = Map.of(
            ROOT.resolve(
                "application/PushGoldenExecutionIntakePreparationService.java"
            ),
            new CoreHostDependencyExclusion(
                Set.of(
                    "com.svedentsov.qa.iam.security.PermissionDecisionService",
                    "com.svedentsov.qa.iam.domain.IamPermissionCatalog.*"
                ),
                "Golden-only intake integration is outside the current "
                    + "refactoring scope and remains a full-application "
                    + "dependency."
            ),
            ROOT.resolve(
                "application/PushGoldenExecutionIntakeAuditService.java"
            ),
            new CoreHostDependencyExclusion(
                Set.of(
                    "com.svedentsov.qa.iam.security.PermissionDecisionService",
                    "com.svedentsov.qa.iam.domain.IamPermissionCatalog.*"
                ),
                "Golden-only intake integration is outside the current "
                    + "refactoring scope and remains a full-application "
                    + "dependency."
            )
        );
    private static final List<String> PRODUCT_READ_REPOSITORIES = List.of(
        "PostgresPushAgentOpsScorecardQueryRepository.java",
        "PostgresPushRunReadRepository.java",
        "PostgresPushRowReadRepository.java",
        "PostgresPushEvaluatorResultsReadRepository.java",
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
    void hostImportsOneModuleCompositionAndKeepsSchedulingAtTheHostEdge()
        throws IOException {
        String host = read(Path.of(
            "src/main/java/com/svedentsov/qa/Application.java"
        ));
        String module = read(ROOT.resolve(
            "configuration/PushQualityModuleConfiguration.java"
        ));
        String adapters = read(ROOT.resolve(
            "integration/platform/PushQualityPlatformAdaptersConfiguration.java"
        ));

        assertThat(host)
            .contains("@ComponentScan", "excludeFilters")
            .contains(
                "pattern = \"com\\\\.svedentsov\\\\.qa\\\\.pushquality(?:\\\\..*)?\""
            )
            .contains("PushQualityModuleConfiguration.class")
            .contains("PushQualityPlatformAdaptersConfiguration.class")
            .contains("@EnableScheduling");
        assertThat(module)
            .contains("basePackages = \"com.svedentsov.qa.pushquality\"")
            .contains("integration\\\\.platform")
            .doesNotContain("@EnableScheduling");
        assertThat(adapters)
            .contains("PlatformPushActorAdapter.class")
            .contains("PlatformPushProjectAccessAdapter.class")
            .contains("PlatformPushPermissionAdapter.class")
            .contains("PlatformPushExecutionIdentityAdapter.class")
            .contains("PlatformPushAuditReceiptAdapter.class");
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
        String imports = importsUnder(ROOT.resolve("application"))
            + importsUnder(ROOT.resolve("domain"));

        assertThat(imports)
            .doesNotContain(
                "com.svedentsov.qa.pushquality.infrastructure"
            )
            .doesNotContain(
                "com.svedentsov.qa.pushquality.agent"
            )
            .doesNotContain("com.svedentsov.qa.agent.")
            .doesNotContain(
                "com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine"
            )
            .doesNotContain("org.springframework.http")
            .doesNotContain("org.springframework.web.server");
    }

    @Test
    void portableCoreUsesOwnedContractsForHostTypesAndRecordsGoldenResiduals()
        throws IOException {
        assertThat(PORTABLE_CORE_LAYERS)
            .containsExactly("domain", "application", "worker")
            .doesNotContain("agent");

        Map<Path, Set<String>> observed = new LinkedHashMap<>();
        for (String layer : PORTABLE_CORE_LAYERS) {
            Path layerRoot = ROOT.resolve(layer);
            try (var paths = Files.walk(layerRoot)) {
                for (Path sourcePath : paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList()) {
                    Set<String> references = hostTypeReferences(read(sourcePath));
                    if (!references.isEmpty()) {
                        observed.put(sourcePath, references);
                    }
                }
            }
        }

        Map<Path, Set<String>> expectedExclusions =
            REGISTERED_GOLDEN_HOST_DEPENDENCIES.entrySet().stream()
                .collect(java.util.stream.Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> entry.getValue().references()
                ));
        assertThat(observed).isEqualTo(expectedExclusions);
        assertThat(REGISTERED_GOLDEN_HOST_DEPENDENCIES).hasSize(2);
        REGISTERED_GOLDEN_HOST_DEPENDENCIES.forEach((sourcePath, exception) -> {
            assertThat(sourcePath).isRegularFile();
            assertThat(exception.reason())
                .contains("Golden-only", "outside the current refactoring scope");
        });

        String agentSources = sourceUnder(ROOT.resolve("agent"));
        assertThat(agentSources)
            .contains("com.svedentsov.qa.agent.QaAgent")
            .contains("com.svedentsov.qa.agent.AgentPipelineExecutionService");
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
    void privateArtifactStoresUseOnlyPostgresAndHaveNoFilesystemAdapter() {
        Path infrastructure = ROOT.resolve("infrastructure");
        String general = read(infrastructure.resolve(
            "PostgresPushDatasetRunArtifactStore.java"
        ));
        String semantic = read(infrastructure.resolve(
            "PostgresPushDatasetSemanticArtifactStore.java"
        ));

        assertThat(general)
            .contains("PushDatasetRunDatabaseArtifacts")
            .doesNotContain(
                "PushQualityAesGcmCipher",
                "javax.crypto",
                "new SecretKeySpec",
                "new GCMParameterSpec", "java.nio.file", "ordinary", "EncryptedFilesystem"
            );
        assertThat(semantic)
            .contains("PushDatasetRunDatabaseArtifacts")
            .doesNotContain(
                "PushQualityAesGcmCipher",
                "javax.crypto",
                "new SecretKeySpec",
                "new GCMParameterSpec", "java.nio.file", "ordinary", "EncryptedFilesystem"
            );
        assertThat(infrastructure.resolve("EncryptedFilesystemPushQualityArtifactStore.java")).doesNotExist();
        assertThat(infrastructure.resolve("EncryptedFilesystemPushSemanticArtifactStore.java")).doesNotExist();
        assertThat(infrastructure.resolve("PushQualityFilesystemPath.java")).doesNotExist();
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
    void semanticCoreUsesOwnedInferenceContracts() throws IOException {
        String core = sourceUnder(ROOT.resolve("agent"))
            + sourceUnder(ROOT.resolve("application"))
            + sourceUnder(ROOT.resolve("domain"))
            + sourceUnder(ROOT.resolve("worker"));

        assertThat(sharedLlmTypes(core)).isEmpty();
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
    void semanticWorkflowUsesExactSelectionAndSequentialExecution() {
        Path application = ROOT.resolve("application");
        String workflow = read(application.resolve(
            "PushRowSemanticWorkflowFacade.java"
        ));
        String selector = read(application.resolve(
            "PushConfigurableEvaluatorSelector.java"
        ));
        String execution = read(application.resolve(
            "PushConfigurableEvaluatorExecutionService.java"
        ));
        String attempts = read(application.resolve(
            "PushSemanticStageAttemptExecutor.java"
        ));
        String receipts = read(application.resolve(
            "PushSemanticStageReceiptMapper.java"
        ));

        assertThat(workflow)
            .contains("private final PushConfigurableEvaluatorSelector")
            .contains(
                "private final PushConfigurableEvaluatorExecutionService"
            )
            .contains("evaluatorSelector.select(")
            .contains("evaluatorExecution.evaluate(")
            .doesNotContain("PushSemanticInitialStageOrchestrator")
            .doesNotContain("PushSemanticVerificationStageOrchestrator")
            .doesNotContain("PushSemanticRemediationStageOrchestrator");
        assertThat(selector)
            .contains("selectBindings(exactPublication.bindings(), content, resolvedReferences)")
            .contains("selectMaterial(")
            .contains("List<EvaluatorBinding> bindings = exactBindings.stream()")
            .contains("binding.executionConfiguration()")
            .contains("selectedEvaluators.forEach(selected ->")
            .contains("List.of(item(")
            .contains(
                "One evaluator call must contain exactly one check"
            );
        assertThat(execution)
            .contains("== ExecutionMechanism.LLM")
            .contains("== ExecutionMechanism.DETERMINISTIC")
            .contains("deterministic::evaluate")
            .contains("planner.planConfigurableEvaluatorStages(")
            .contains("Flux.range(0,")
            .contains(".concatMap(index -> attempts.execute(")
            .doesNotContain(".flatMap(index -> attempts.execute(");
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
    void frontendPagesOnlyComposeOwnedWorkspacesAndAsyncContracts() {
        Map<String, String> entrypoints = Map.of(
            "PushQualityPage.tsx", "PushQualityWorkspace",
            "PushQualityRowNextPage.tsx", "PushQualityRowNextWorkspace",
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
        // Shared evaluator metadata and per-row completion mocks keep the split page suites
        // on the same family-agnostic API contract without duplicating setup in each suite.
        assertThat(read(FRONTEND_ROOT.resolve(
            "PushQualityPage.testHarness.tsx"
        )).lines().count()).isLessThanOrEqualTo(780);
        assertThat(read(FRONTEND_ROOT.resolve(
            "PushQualityPage.navigation.test.tsx"
        )).lines().count()).isLessThanOrEqualTo(950);
        assertThat(List.of(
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
            "PushQualityRowNextWorkspace.tsx"
        ))).doesNotContain("URL.createObjectURL(");
    }

    @Test
    void legacyPushQualityRowFrontendCannotReturn() {
        assertThat(List.of(
            "PushQualityRowPage.tsx",
            "PushQualityRowWorkspace.tsx",
            "PushQualityRowPage.module.css",
            "PushQualityRowPage.test.tsx",
            "pushQualityRowRoute.test.ts",
            "pushQualityRowRoute.ts"
        )).allSatisfy(file -> assertThat(
            FRONTEND_ROOT.resolve(file)
        ).doesNotExist());

        assertThat(read(FRONTEND_ROOT.resolve(
            "PushSourceRowsTable.tsx"
        )))
            .contains("label: 'Строка'")
            .contains("sortable: true")
            .contains("buildPushQualityRowNextRoute({");
        assertThat(read(FRONTEND_ROOT.resolve(
            "PushFindingsTable.tsx"
        ))).contains("buildPushQualityRowNextRoute({");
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

    private Set<String> hostTypeReferences(String source) {
        Set<String> references = new LinkedHashSet<>();
        Matcher fullyQualified = FULLY_QUALIFIED_HOST_TYPE.matcher(source);
        while (fullyQualified.find()) {
            references.add(fullyQualified.group());
        }
        source.lines()
            .map(String::strip)
            .filter(line -> line.startsWith("import "))
            .map(line -> line.substring("import ".length()).strip())
            .map(importName -> importName.startsWith("static ")
                ? importName.substring("static ".length()).strip()
                : importName)
            .map(importName -> importName.endsWith(";")
                ? importName.substring(0, importName.length() - 1)
                : importName)
            .filter(importName -> HOST_TYPE_IMPORT_PREFIXES.stream()
                .anyMatch(importName::startsWith))
            .forEach(references::add);
        return Set.copyOf(references);
    }

    private record CoreHostDependencyExclusion(
        Set<String> references,
        String reason
    ) {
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
