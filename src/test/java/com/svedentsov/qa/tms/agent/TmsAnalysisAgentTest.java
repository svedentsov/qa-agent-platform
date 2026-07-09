package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.PriorityAnalysisSkill;
import com.svedentsov.qa.tms.agent.skills.ReviewSkill;
import com.svedentsov.qa.tms.agent.skills.SmartTaggingSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TmsAnalysisAgentTest {

    @Mock
    private AgentCollaborationEventService eventService;

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private AgentSkillRegistry skillRegistry;

    @Mock
    private AgentToolRegistry toolRegistry;

    @Mock
    private StrategyResolver strategyResolver;

    private TmsAnalysisAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsAnalysisAgent(
                eventService,
                llmClient,
                new ObjectMapper(),
                new JsonExtractorUtil(new ObjectMapper()),
                skillRegistry,
                toolRegistry,
                strategyResolver
        );
    }

    @Test
    void shouldPreferExecutionModeOverInteractionMode() {
        AgentContext context = AgentContext.builder()
                .input("mode", "AGENT")
                .input("executionMode", "SINGLE")
                .build();

        assertThat(agent.determineMode(context)).isEqualTo(AgentMode.SINGLE);
    }

    @Test
    void shouldCreateTypedReviewContextFromAgentChatPayload() {
        UUID testCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId.toString())
                .input("requirements", "Payment must support bank cards")
                .input("detailedAnalysis", "true")
                .build();

        Object result = agent.createSkillContext(ReviewSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(ReviewSkill.Context.class);
        ReviewSkill.Context reviewContext = (ReviewSkill.Context) result;

        assertThat(reviewContext.testCaseId()).isEqualTo(testCaseId);
        assertThat(reviewContext.requirements()).isEqualTo("Payment must support bank cards");
        assertThat(reviewContext.detailedAnalysis()).isTrue();
    }

    @Test
    void shouldCreateTypedPriorityContextFromAgentChatPayload() {
        UUID testCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectContext", "Checkout is revenue-critical")
                .input("considerHistory", true)
                .build();

        Object result = agent.createSkillContext(PriorityAnalysisSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(PriorityAnalysisSkill.Context.class);
        PriorityAnalysisSkill.Context priorityContext = (PriorityAnalysisSkill.Context) result;

        assertThat(priorityContext.testCaseId()).isEqualTo(testCaseId);
        assertThat(priorityContext.projectContext()).isEqualTo("Checkout is revenue-critical");
        assertThat(priorityContext.considerHistory()).isTrue();
    }

    @Test
    void shouldCreateTypedSmartTaggingContextFromAgentChatPayload() {
        UUID testCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId.toString())
                .input("testCaseTitle", "Card payment approval")
                .input("testCaseDescription", "Checks successful 3DS payment")
                .input("testCaseSteps", List.of("Open checkout", "Pay by card"))
                .input("tags", "payment, regression")
                .input("includeReasoning", false)
                .build();

        Object result = agent.createSkillContext(SmartTaggingSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(SmartTaggingSkill.Context.class);
        SmartTaggingSkill.Context taggingContext = (SmartTaggingSkill.Context) result;

        assertThat(taggingContext.testCaseId()).isEqualTo(testCaseId.toString());
        assertThat(taggingContext.testCaseTitle()).isEqualTo("Card payment approval");
        assertThat(taggingContext.testCaseDescription()).isEqualTo("Checks successful 3DS payment");
        assertThat(taggingContext.testCaseSteps()).containsExactly("Open checkout", "Pay by card");
        assertThat(taggingContext.existingTags()).containsExactly("payment", "regression");
        assertThat(taggingContext.includeReasoning()).isFalse();
    }
}
