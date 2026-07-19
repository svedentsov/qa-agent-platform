package com.svedentsov.qa.orchestration.runtime.loop;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeLoopDecompositionBoundaryTest {

    @Test
    void orderedDecisionPolicyRemainsAThinFacade() throws Exception {
        Path policy = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/loop/OrderedAgentRuntimeDecisionPolicy.java");
        assertThat(Files.readAllLines(policy)).hasSizeLessThanOrEqualTo(100);
        assertThat(Files.readString(policy))
                .contains("AgentRuntimeDecisionRuleChain")
                .doesNotContain("Pattern.compile")
                .doesNotContain("ObjectMapper");
    }

    @Test
    void decisionRulesAndArgumentBindersStayIndependentAndBounded() throws Exception {
        Path loop = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/loop");
        assertThat(loop.resolve("AgentRuntimeDecisionPolicy.java")).doesNotExist();
        List<String> boundedComponents = List.of(
                "AgentRuntimeDecisionRuleChain.java",
                "SafetyClarificationDecisionRule.java",
                "AccessAndScopeSafetyClarifications.java",
                "TestDesignSafetyClarifications.java",
                "QualityAndComplianceSafetyClarifications.java",
                "TmsOperationClarifications.java",
                "TmsAnalysisClarifications.java",
                "AgentEvidenceDecisionPolicy.java",
                "DirectAgentInvocationResolver.java",
                "AgentCapabilityTargetResolver.java",
                "DirectAgentArgumentBinder.java",
                "JsonArgumentScanner.java",
                "BoundSourceSelector.java",
                "SourceRequestPolicy.java"
        );
        for (String name : boundedComponents) {
            assertThat(Files.readAllLines(loop.resolve(name)))
                    .as(name)
                    .hasSizeLessThanOrEqualTo(300);
        }
        assertThat(Files.readString(loop.resolve("OrderedAgentRuntimeDecisionPolicy.java")))
                .doesNotContain("LegacyAgentRuntimeDecisionRuleSupport")
                .doesNotContain("Pattern.compile")
                .doesNotContain("ObjectMapper");
    }

    @Test
    void capabilityExtensionsUseInjectedRegistryBeforeBuiltInDispatch() throws Exception {
        Path enginePath = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/CapabilityExecutionEngine.java");
        String engine = Files.readString(enginePath);
        assertThat(Files.readAllLines(enginePath)).hasSizeLessThanOrEqualTo(100);
        assertThat(engine)
                .contains("implements RuntimeCapabilityExecutor")
                .contains("private final AgentRuntimeCapabilityExecutionPipeline pipeline")
                .contains("AgentRuntimeCapabilityExecutionDependencies")
                .doesNotContain("LegacyCapabilityExecutionSupport");
        Path pipelinePath = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/AgentRuntimeCapabilityExecutionPipeline.java");
        assertThat(Files.readAllLines(pipelinePath)).hasSizeLessThanOrEqualTo(500);
        assertThat(Files.readString(pipelinePath))
                .doesNotContain("new AgentRuntimeAgentCallExecutor")
                .doesNotContain("new AgentRuntimePipelineExecutor")
                .doesNotContain("new AgentRuntimeCapabilityDispatcher")
                .doesNotContain("@Autowired")
                .doesNotContain("void configure");
        String dispatcher = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/AgentRuntimeCapabilityDispatcher.java"));
        assertThat(dispatcher)
                .contains("AgentRuntimeCapabilityRegistry")
                .contains("registry.execute(decision, state, taskId)")
                .contains("private final AgentRuntimeCapabilityRegistry registry")
                .doesNotContain("bindRegistry")
                .doesNotContain("registry != null");
        Path contextFactory = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/AgentRuntimeExecutionContextFactory.java");
        assertThat(Files.readAllLines(contextFactory)).hasSizeLessThanOrEqualTo(300);
        assertThat(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/execution/LegacyCapabilityExecutionSupport.java"))
                .doesNotExist();
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/capability/spi/TypedAgentRuntimeCapability.java")))
                .contains("AgentRuntimeCapabilityInputBinder")
                .contains("AgentRuntimeCapabilityPolicy")
                .contains("AgentRuntimeTypedCapabilityExecutor")
                .contains("AgentRuntimeCapabilityEvidenceMapper");
    }

    @Test
    void plannerKernelUsesProviderPortsAndContainsNoProviderPayloadGrammar() throws Exception {
        String planner = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/planning/ModelNativeAgentRuntimePlanner.java"));
        String prompt = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/planning/AgentRuntimePlannerPromptFactory.java"));
        assertThat(planner)
                .contains("AgentRuntimePlannerModelPort")
                .contains("AgentRuntimeProviderDecisionAdapter")
                .contains("MAX_REPAIR_OBSERVATIONS = 3")
                .doesNotContain("UnifiedLlmClient")
                .doesNotContain("AgentRuntimeProviderPlannerRequestFactory");
        assertThat(prompt).doesNotContain("tool_calls").doesNotContain("function_call");
    }

    @Test
    void freshAndRecoveryBootstrapShareSnapshotAndLoopPorts() throws Exception {
        String fresh = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeService.java"));
        String recovery = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/transcript/AgentRuntimeRecoveryCoordinator.java"));
        String engine = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/loop/AgentRuntimeLoopEngine.java"));
        assertThat(fresh)
                .contains("AgentRuntimeStateFactory")
                .contains("conversationLoop.run(state")
                .doesNotContain("catalogService.build(new AgentCapabilityCatalogRequest");
        assertThat(recovery)
                .contains("AgentRuntimeCapabilitySnapshotProvider")
                .contains("conversationLoop.resume(")
                .doesNotContain("catalogService.build(new AgentCapabilityCatalogRequest");
        assertThat(engine).contains("AgentRuntimeLoopAssembly.Protocol protocol");
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/loop/AgentRuntimeLoopAssembly.java")))
                .contains("AgentRuntimeCheckpointStep checkpoint");
        assertThat(Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/loop/AgentRuntimeExecutionStep.java")))
                .contains("AgentRuntimeRunJournal journal");
    }

    @Test
    void centralCommandParserIsAThinRegistryFacadeWithoutDomainGrammar() throws Exception {
        Path parser = Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/command/MultilingualDeterministicCommandParser.java");
        assertThat(Files.readAllLines(parser)).hasSizeLessThanOrEqualTo(60);
        assertThat(Files.readString(parser))
                .contains("DeterministicCommandParserRegistry")
                .doesNotContain("Pattern.compile")
                .doesNotContain("parseTmsTestCase")
                .doesNotContain("parseSchedule");
    }

    @Test
    void inboundCoordinatorIsSmallAndAllProtocolStepsAreExplicit() throws Exception {
        Path loop = Path.of("src/main/java/com/svedentsov/qa/orchestration/runtime/loop");
        Path coordinator = loop.resolve("AgentRuntimeLoopCoordinator.java");
        assertThat(Files.readAllLines(coordinator)).hasSizeLessThanOrEqualTo(300);
        assertThat(Files.readAllLines(loop.resolve("AgentConversationLoop.java"))).hasSizeLessThanOrEqualTo(300);
        assertThat(Files.readAllLines(loop.resolve("AgentRuntimeLoopEngine.java")))
                .hasSizeLessThanOrEqualTo(300);
        List<String> protocolSteps = List.of(
                "AgentRuntimeDecisionStep.java",
                "AgentRuntimeExecutionStep.java",
                "AgentRuntimeIterationStep.java",
                "AgentRuntimeEvidenceStep.java",
                "AgentRuntimeCompletionStep.java",
                "AgentRuntimeCheckpointStep.java",
                "AgentRuntimeRunStep.java",
                "AgentRuntimeRecoveryStep.java"
        );
        protocolSteps.forEach(name -> {
            assertThat(loop.resolve(name)).exists();
            try {
                assertThat(Files.readAllLines(loop.resolve(name))).as(name).hasSizeLessThanOrEqualTo(300);
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        assertThat(loop.resolve("AgentRuntimeDecisionExecutionStep.java")).doesNotExist();

        String recoveryStep = Files.readString(loop.resolve("AgentRuntimeRecoveryStep.java"));
        String runStep = Files.readString(loop.resolve("AgentRuntimeRunStep.java"));
        String executionStep = Files.readString(loop.resolve("AgentRuntimeExecutionStep.java"));
        assertThat(recoveryStep)
                .contains("AgentRuntimeExecutionStep")
                .doesNotContain("engine.resume(")
                .doesNotContain("CapabilityExecutionEngine");
        assertThat(runStep)
                .contains("AgentRuntimeIterationStep")
                .doesNotContain("engine.run(");
        assertThat(executionStep)
                .contains("executionEngine.execute(")
                .contains("journal.decision(")
                .contains("evidenceStep.persist(")
                .contains("journal.observation(");

        try (var sources = Files.list(loop)) {
            List<Path> resultWriters = sources
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> {
                        try {
                            return Files.readString(path).contains("new AgentRuntimeResult(");
                        } catch (java.io.IOException error) {
                            throw new java.io.UncheckedIOException(error);
                        }
                    })
                    .toList();
            assertThat(resultWriters)
                    .containsExactly(loop.resolve("AgentRuntimeCompletionStep.java"));
        }

        for (String name : List.of(
                "AgentRuntimeDecisionStep.java",
                "AgentRuntimeExecutionStep.java",
                "AgentRuntimeIterationStep.java",
                "AgentRuntimeRunStep.java",
                "AgentRuntimeRecoveryStep.java",
                "AgentRuntimeCompletionStep.java",
                "AgentRuntimeLoopTraceSupport.java"
        )) {
            assertThat(Files.readString(loop.resolve(name))).as(name)
                    .doesNotContain("Instant.now(")
                    .doesNotContain("UUID.randomUUID(")
                    .doesNotContain("withNewToolCallId(");
        }

        String engine = Files.readString(loop.resolve("AgentRuntimeLoopEngine.java"));
        assertThat(engine)
                .doesNotContain("@Service")
                .doesNotContain("@Component")
                .contains("AgentRuntimeLoopAssembly.Protocol");
        assertThat(Files.readString(coordinator))
                .contains("@Primary")
                .contains("@Service");

        String service = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/AgentRuntimeService.java"));
        assertThat(service).contains("AgentRuntimeLoopPort").doesNotContain("AgentConversationLoop");
    }
}
