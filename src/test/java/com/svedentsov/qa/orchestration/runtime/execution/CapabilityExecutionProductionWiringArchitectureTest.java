package com.svedentsov.qa.orchestration.runtime.execution;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CapabilityExecutionProductionWiringArchitectureTest {

    private static final Path ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/orchestration/runtime/execution"
    );

    @Test
    void productionUsesOneExplicitCompositionRootAndNoRuntimeFallbackConstruction() throws Exception {
        String configuration = Files.readString(ROOT.resolve(
                "AgentRuntimeCapabilityExecutionConfiguration.java"));
        String engine = Files.readString(ROOT.resolve("CapabilityExecutionEngine.java"));
        String pipeline = Files.readString(ROOT.resolve(
                "AgentRuntimeCapabilityExecutionPipeline.java"));
        String dispatcher = Files.readString(ROOT.resolve("AgentRuntimeCapabilityDispatcher.java"));
        String registry = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/capability/spi/AgentRuntimeCapabilityRegistry.java"));
        String artifactPolicy = Files.readString(ROOT.resolve(
                "AgentRuntimeObservationArtifactService.java"));
        String dependencies = Files.readString(ROOT.resolve(
                "AgentRuntimeCapabilityExecutionDependencies.java"));

        assertThat(configuration)
                .contains("@Configuration(proxyBeanMethods = false)")
                .contains("AgentRuntimeAuthorizationGuard authorizationGuard")
                .contains("AgentRuntimeCapabilityRegistry registry")
                .contains("AgentRuntimeBuiltInCapabilityBinding")
                .contains("AgentRuntimeCapabilityContractValidator contractValidator")
                .contains("AgentRuntimeObservationArtifactService artifactService")
                .contains("OrchestrationTelemetry telemetry");
        assertThat(engine + pipeline + dispatcher)
                .doesNotContain("@Autowired(required = false)")
                .doesNotContain("void configure")
                .doesNotContain("bindRegistry")
                .doesNotContain("new AgentRuntimeCapabilityDispatcher")
                .doesNotContain("new AgentRuntimeAgentCallExecutor")
                .doesNotContain("new AgentRuntimePipelineExecutor");
        assertThat(artifactPolicy)
                .contains("Objects.requireNonNull(artifactStore")
                .doesNotContain("new AgentRuntimeArtifactStore");
        assertThat(dependencies)
                .contains("Objects.requireNonNull(authorizationGuard")
                .contains("Objects.requireNonNull(telemetry")
                .contains("Objects.requireNonNull(contractValidator")
                .contains("Objects.requireNonNull(observationArtifactService");
        assertThat(registry)
                .contains("if (!binding.mandatoryStagesBound())")
                .contains("decisionFallbacks")
                .doesNotContain("bindings == null");
    }

    @Test
    void compatibilityConstructionExistsOnlyInTestFactory() throws Exception {
        String productionEngine = Files.readString(ROOT.resolve("CapabilityExecutionEngine.java"));
        String testFactory = Files.readString(Path.of(
                "src/test/java/com/svedentsov/qa/orchestration/runtime/execution/CapabilityExecutionEngineTestFactory.java"));

        assertThat(productionEngine)
                .doesNotContain("AgentPipelineExecutionService")
                .doesNotContain("AgentRuntimeRagService")
                .doesNotContain("CustomAgentRuntimeService");
        assertThat(testFactory)
                .contains("public final class CapabilityExecutionEngineTestFactory")
                .contains("new CapabilityExecutionEngine(");
    }

    @Test
    void namedExtensionIsAutomaticallyVisibleToCapabilityCatalog() throws Exception {
        String catalog = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/capability/AgentCapabilityCatalogService.java"));

        assertThat(catalog)
                .contains("List<AgentRuntimeCapabilityBinding> runtimeCapabilityBindings")
                .contains("if (binding.decisionTypeFallback())")
                .contains("binding.definition().capability()")
                .doesNotContain("qa-risk-score");
    }
}
