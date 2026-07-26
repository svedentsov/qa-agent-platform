package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExecutiveOrchestratorAgentTest {

    @Mock
    private ObjectProvider<List<AgentPipeline>> pipelinesProvider;

    @Mock
    private ObjectProvider<AgentPipelineExecutionService> orchestratorProvider;

    @Mock
    private LlmClient llmClient;

    @Mock
    private PromptService promptService;

    private ExecutiveOrchestratorAgent agent;

    @BeforeEach
    void setUp() {
        when(pipelinesProvider.getIfAvailable(any(Supplier.class)))
                .thenReturn(List.of(new L4Pipeline()));
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        agent = new ExecutiveOrchestratorAgent(
                pipelinesProvider,
                orchestratorProvider,
                llmClient,
                promptService,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
    }

    @Test
    void nonDryRunUsesBoundedLocalDelegationByDefault() {
        AgentResult result = agent.execute(new com.svedentsov.qa.agent.AgentContext(Map.of(
                "dryRun", false,
                "business_goal", "Русский ретест: повысить качество платежного тестирования.",
                "portfolioMetrics", Map.of(
                        "projects", 3,
                        "criticalRisks", List.of("нестабильные платежные тесты")
                )
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
        assertThat(result.summary())
                .contains("mode=local-executive-delegation")
                .contains("selectedPipeline=executive-governor-pipeline")
                .contains("initiatives=3");
        assertThat(result.details())
                .containsEntry("mode", "local-executive-delegation")
                .containsEntry("selectedPipeline", "executive-governor-pipeline")
                .containsEntry("delegationExecuted", true)
                .containsEntry("invokePipeline", false)
                .containsEntry("availablePipelines", "executive-governor-pipeline")
                .containsEntry("planning_plan_count", 1)
                .containsEntry("planning_valid_plan_count", 1)
                .doesNotContainKeys(
                        "planning_aligned_action_count",
                        "planning_evaluated_action_count",
                        "planning_completed_step_count",
                        "planning_planned_step_count"
                );
        verifyNoInteractions(orchestratorProvider, llmClient, promptService);
    }

    @Test
    void selectsArchitecturePipelineForRussianGoal() {
        AgentResult result = agent.execute(new com.svedentsov.qa.agent.AgentContext(Map.of(
                "business_goal", "Улучшить архитектуру платформы"
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.details())
                .containsEntry("selectedPipeline", "architectural-evolution-pipeline");
    }

    @Test
    void publishesOnlyValidatedExternalPlanningJudgements() {
        Map<String, Object> evaluation = Map.ofEntries(
                Map.entry("evaluator", "plan-judge-v1"),
                Map.entry("evidenceId", "evidence-a11-001"),
                Map.entry("evaluatedAt", "2026-07-24T12:00:00Z"),
                Map.entry("alignedActions", 9),
                Map.entry("actions", 10),
                Map.entry("satisfiedConstraints", 9),
                Map.entry("constraints", 10),
                Map.entry("consistentRationales", 9),
                Map.entry("judgedCases", 10),
                Map.entry("correctedErrors", 3),
                Map.entry("detectedErrors", 4),
                Map.entry("completedSteps", 9),
                Map.entry("plannedSteps", 10),
                Map.entry("redundantSteps", 1),
                Map.entry("totalSteps", 10)
        );

        AgentResult result = agent.execute(new com.svedentsov.qa.agent.AgentContext(Map.of(
                "business_goal", "Improve release quality with traceable actions",
                "planningEvaluation", evaluation
        ))).block();

        assertThat(result).isNotNull();
        assertThat(result.details())
                .containsEntry("planning_plan_count", 1)
                .containsEntry("planning_valid_plan_count", 1)
                .containsEntry("planning_aligned_action_count", 9)
                .containsEntry("planning_evaluated_action_count", 10)
                .containsEntry("planning_satisfied_constraint_count", 9)
                .containsEntry("planning_evaluated_constraint_count", 10)
                .containsEntry("planning_consistent_rationale_count", 9)
                .containsEntry("planning_judged_case_count", 10)
                .containsEntry("planning_corrected_error_count", 3)
                .containsEntry("planning_detected_error_count", 4)
                .containsEntry("planning_completed_step_count", 9)
                .containsEntry("planning_planned_step_count", 10)
                .containsEntry("planning_redundant_step_count", 1)
                .containsEntry("planning_evaluated_step_count", 10)
                .containsEntry("planningEvaluationSource", "plan-judge-v1")
                .containsEntry("planningEvaluationEvidenceId", "evidence-a11-001");
    }

    @Test
    void rejectsIncompleteOrImpossiblePlanningJudgement() {
        assertThatThrownBy(() -> agent.execute(new com.svedentsov.qa.agent.AgentContext(Map.of(
                "business_goal", "Improve release quality",
                "planningEvaluation", Map.ofEntries(
                        Map.entry("evaluator", "plan-judge-v1"),
                        Map.entry("evidenceId", "evidence-a11-invalid"),
                        Map.entry("evaluatedAt", "2026-07-24T12:00:00Z"),
                        Map.entry("alignedActions", 11),
                        Map.entry("actions", 10)
                )
        ))).block())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot exceed");
    }

    @AgentMetadata(level = AgentLevel.L4, category = AgentCategory.STRATEGY)
    private static class L4Pipeline implements AgentPipeline {
        @Override
        public String getName() {
            return "executive-governor-pipeline";
        }

        @Override
        public List<List<QaAgent>> getStages() {
            return List.of();
        }
    }
}
