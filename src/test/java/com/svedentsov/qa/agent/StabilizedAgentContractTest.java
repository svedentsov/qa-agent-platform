package com.svedentsov.qa.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class StabilizedAgentContractTest {

    private static final Pattern AGENT_NAME_PATTERN = Pattern.compile("[a-z0-9][a-z0-9-]*");

    private static final Set<String> ABSTRACT_STABILIZED_BASES = Set.of(
            "com.svedentsov.qa.tms.agent.TestCaseAgent"
    );

    static Stream<String> stabilizedAgentClasses() {
        return Stream.of(
                "com.svedentsov.qa.agent.analytics.domain.CanaryAnalyzerAgent",
                "com.svedentsov.qa.agent.analytics.domain.CanaryDecisionOrchestratorAgent",
                "com.svedentsov.qa.agent.analytics.domain.CustomerImpactAnalyzerAgent",
                "com.svedentsov.qa.agent.analytics.domain.RegressionPredictorAgent",
                "com.svedentsov.qa.agent.analytics.domain.RiskMatrixGeneratorAgent",
                "com.svedentsov.qa.agent.autonomy.AutonomousMaintenanceAgent",
                "com.svedentsov.qa.agent.buganalysis.domain.BugReportEnhancerAgent",
                "com.svedentsov.qa.agent.buganalysis.domain.BugReproScriptGeneratorAgent",
                "com.svedentsov.qa.agent.ci.domain.CiTriggerAgent",
                "com.svedentsov.qa.agent.ci.domain.DeploymentRollbackAgent",
                "com.svedentsov.qa.agent.compliance.domain.ComplianceReportGeneratorAgent",
                "com.svedentsov.qa.agent.compliance.domain.RequirementLinkerAgent",
                "com.svedentsov.qa.agent.datageneration.impl.DataGeneratorAgent",
                "com.svedentsov.qa.agent.datageneration.impl.DataSubsetMaskerAgent",
                "com.svedentsov.qa.agent.datageneration.impl.DifferentiallyPrivateDataAgent",
                "com.svedentsov.qa.agent.datageneration.impl.SyntheticDataBuilderAgent",
                "com.svedentsov.qa.agent.datageneration.impl.TestDataBindingAgent",
                "com.svedentsov.qa.agent.datageneration.impl.TestDataConversationalAgent",
                "com.svedentsov.qa.agent.executive.domain.EngineeringVelocityGovernorAgent",
                "com.svedentsov.qa.agent.executive.domain.PolicyGuardianAgent",
                "com.svedentsov.qa.agent.filesystem.domain.FileSystemAgent",
                "com.svedentsov.qa.agent.git.domain.GitMetricsFetcherAgent",
                "com.svedentsov.qa.agent.incidentresponse.domain.IncidentCommanderAgent",
                "com.svedentsov.qa.agent.incidentresponse.domain.IncidentSummarizerAgent",
                "com.svedentsov.qa.agent.integrations.domain.ConfluenceFetcherAgent",
                "com.svedentsov.qa.agent.integrations.domain.SlackNotifierAgent",
                "com.svedentsov.qa.agent.jira.domain.JiraFetcherAgent",
                "com.svedentsov.qa.agent.jira.domain.JiraMetricsFetcherAgent",
                "com.svedentsov.qa.agent.knowledge.domain.DocumentationAnalyzerAgent",
                "com.svedentsov.qa.agent.knowledge.domain.KnowledgeToTestAgent",
                "com.svedentsov.qa.agent.knowledge.domain.TestScenarioExtractorAgent",
                "com.svedentsov.qa.agent.knowledgegraph.domain.CodeGraphBuilderAgent",
                "com.svedentsov.qa.agent.metrics.domain.TestMetricsCollectorAgent",
                "com.svedentsov.qa.agent.openapi.domain.OpenApiAgent",
                "com.svedentsov.qa.agent.openapi.domain.SpecDriftSentinelAgent",
                "com.svedentsov.qa.agent.orchestration.domain.HumanInTheLoopGateAgent",
                "com.svedentsov.qa.agent.security.domain.AuthRiskDetectorAgent",
                "com.svedentsov.qa.agent.security.domain.FuzzingTestGeneratorAgent",
                "com.svedentsov.qa.agent.security.domain.SastAgent",
                "com.svedentsov.qa.agent.security.domain.SecurityLogAnalyzerAgent",
                "com.svedentsov.qa.agent.strategy.domain.KnowledgeValueAssessorAgent",
                "com.svedentsov.qa.agent.strategy.domain.ProductPortfolioStrategistAgent",
                "com.svedentsov.qa.agent.strategy.domain.SprintPlannerAgent",
                "com.svedentsov.qa.agent.testanalysis.domain.AdversarialTesterAgent",
                "com.svedentsov.qa.agent.testanalysis.domain.TestGeneratorAgent",
                "com.svedentsov.qa.agent.ux.domain.UserBehaviorSimulatorAgent",
                "com.svedentsov.qa.cognitive.KnowledgeGraphExtractorAgent",
                "com.svedentsov.qa.cognitive.KnowledgeIntegrationAgent",
                "com.svedentsov.qa.crawler.web.WebCrawlerAgent",
                "com.svedentsov.qa.dependency.DependencyGraphAgent",
                "com.svedentsov.qa.evaluation.domain.EvaluationComparatorAgent",
                "com.svedentsov.qa.evaluation.domain.FeedbackToTestAgent",
                "com.svedentsov.qa.optimization.ChartGeneratorAgent",
                "com.svedentsov.qa.optimization.CurationActionAgent",
                "com.svedentsov.qa.optimization.DataSummarizerAgent",
                "com.svedentsov.qa.optimization.ErrorHandlerAgent",
                "com.svedentsov.qa.optimization.KnowledgeConsistencyGuardianAgent",
                "com.svedentsov.qa.optimization.ObservabilityDirectorAgent",
                "com.svedentsov.qa.optimization.PrioritizationAgent",
                "com.svedentsov.qa.optimization.PromptRefinementAgent",
                "com.svedentsov.qa.optimization.PromptTestManagerAgent",
                "com.svedentsov.qa.optimization.TestDataOpsOrchestratorAgent",
                "com.svedentsov.qa.rag.domain.generation.RagAnswerRefinerAgent",
                "com.svedentsov.qa.scaffolding.ApiContractAgent",
                "com.svedentsov.qa.scaffolding.AutonomousDeveloperAgent",
                "com.svedentsov.qa.scaffolding.CompilerAgent",
                "com.svedentsov.qa.scaffolding.CrossSystemNegotiatorAgent",
                "com.svedentsov.qa.scaffolding.ExecutiveOrchestratorAgent",
                "com.svedentsov.qa.scaffolding.GitCommitAgent",
                "com.svedentsov.qa.scaffolding.PullRequestCreatorAgent",
                "com.svedentsov.qa.scaffolding.ServiceLayerAgent",
                "com.svedentsov.qa.tms.agent.TestCaseAgent",
                "com.svedentsov.qa.tms.agent.TmsBulkOperationsAgent",
                "com.svedentsov.qa.tms.agent.TmsChatAgent",
                "com.svedentsov.qa.tms.agent.UnifiedTmsAgent"
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("stabilizedAgentClasses")
    void stabilizedAgentClassKeepsQaAgentContract(String className) throws Exception {
        Class<?> type = Class.forName(className);

        assertThat(QaAgent.class.isAssignableFrom(type))
                .as("%s should implement QaAgent", className)
                .isTrue();

        boolean isAbstract = Modifier.isAbstract(type.getModifiers());
        if (ABSTRACT_STABILIZED_BASES.contains(className)) {
            assertThat(isAbstract)
                    .as("%s should remain a known abstract base", className)
                    .isTrue();
            return;
        }

        assertThat(isAbstract)
                .as("%s should be concrete", className)
                .isFalse();

        QaAgent agent = instantiate(type);
        assertThat(agent.getName())
                .as("%s exposes stable agent name", className)
                .isNotBlank()
                .matches(AGENT_NAME_PATTERN);
        assertThat(agent.getDescription())
                .as("%s exposes human-readable description", className)
                .isNotBlank();
        assertThatCode(() -> agent.canHandle(new AgentContext(Map.of())))
                .as("%s can safely reject or accept empty context", className)
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("stabilizedAgentClasses")
    void stabilizedToolAgentsSafelyRejectUnknownTool(String className) throws Exception {
        Class<?> type = Class.forName(className);
        if (Modifier.isAbstract(type.getModifiers())) {
            return;
        }

        QaAgent agent = instantiate(type);
        if (agent instanceof ToolAgent toolAgent) {
            assertThatCode(() -> toolAgent.hasTool("__unknown_tool__"))
                    .as("%s can check unknown tool availability safely", className)
                    .doesNotThrowAnyException();
            assertThat(toolAgent.hasTool("__unknown_tool__"))
                    .as("%s rejects unknown tool names", className)
                    .isFalse();
        }
    }

    private static QaAgent instantiate(Class<?> type) throws Exception {
        Constructor<?> constructor = Stream.of(type.getDeclaredConstructors())
                .max(Comparator.comparingInt(Constructor::getParameterCount))
                .orElseThrow();
        constructor.setAccessible(true);

        Object[] args = Stream.of(constructor.getParameterTypes())
                .map(StabilizedAgentContractTest::testDoubleFor)
                .toArray();
        return (QaAgent) constructor.newInstance(args);
    }

    private static Object testDoubleFor(Class<?> type) {
        if (type == String.class) {
            return "";
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == int.class || type == Integer.class) {
            return 0;
        }
        if (type == long.class || type == Long.class) {
            return 0L;
        }
        if (type == double.class || type == Double.class) {
            return 0D;
        }
        if (type == float.class || type == Float.class) {
            return 0F;
        }
        if (type == List.class || type == Collection.class) {
            return List.of();
        }
        if (type == Set.class) {
            return Set.of();
        }
        if (type == Map.class) {
            return Map.of();
        }
        if (type == ObjectMapper.class) {
            return new ObjectMapper().findAndRegisterModules();
        }
        if (type == JsonExtractorUtil.class) {
            return new JsonExtractorUtil(new ObjectMapper().findAndRegisterModules());
        }
        try {
            return Mockito.mock(type);
        } catch (RuntimeException mockFailure) {
            return instantiateDefault(type, mockFailure);
        }
    }

    private static Object instantiateDefault(Class<?> type, RuntimeException mockFailure) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException reflectionFailure) {
            mockFailure.addSuppressed(reflectionFailure);
            throw mockFailure;
        }
    }
}
