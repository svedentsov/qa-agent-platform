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
                .containsEntry("invokePipeline", false);
        verifyNoInteractions(orchestratorProvider, llmClient, promptService);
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
