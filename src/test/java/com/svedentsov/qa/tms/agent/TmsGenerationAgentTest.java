package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.ChecklistGenerationSkill;
import com.svedentsov.qa.tms.agent.skills.TestCaseGenerationSkill;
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
class TmsGenerationAgentTest {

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

    private TmsGenerationAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsGenerationAgent(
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
    void shouldHandleGenerationRequestWithoutTestCaseId() {
        AgentContext context = AgentContext.builder()
                .input("requirements", "Generate payment tests")
                .build();

        assertThat(agent.canHandle(context)).isTrue();
    }

    @Test
    void shouldCreateTypedTestCaseGenerationContextFromAgentChatPayload() {
        UUID projectId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("requirements", "Card payment requires successful 3DS")
                .input("testTypes", List.of("POSITIVE", "NEGATIVE"))
                .input("count", "2")
                .input("additionalContext", "Use atomic steps")
                .input("projectId", projectId.toString())
                .build();

        Object result = agent.createSkillContext(TestCaseGenerationSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(TestCaseGenerationSkill.Context.class);
        TestCaseGenerationSkill.Context generationContext = (TestCaseGenerationSkill.Context) result;

        assertThat(generationContext.requirements()).isEqualTo("Card payment requires successful 3DS");
        assertThat(generationContext.testTypes()).containsExactly("POSITIVE", "NEGATIVE");
        assertThat(generationContext.count()).isEqualTo(2);
        assertThat(generationContext.additionalContext()).isEqualTo("Use atomic steps");
        assertThat(generationContext.projectId()).isEqualTo(projectId);
    }

    @Test
    void shouldCreateTypedChecklistContextFromAgentChatPayload() {
        UUID projectId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("functionality", "Checkout")
                .input("description", "Card payment checklist")
                .input("testType", "regression")
                .input("maxItems", 12)
                .build();

        Object result = agent.createSkillContext(ChecklistGenerationSkill.NAME, context, null, projectId);

        assertThat(result).isInstanceOf(ChecklistGenerationSkill.Context.class);
        ChecklistGenerationSkill.Context checklistContext = (ChecklistGenerationSkill.Context) result;

        assertThat(checklistContext.functionality()).isEqualTo("Checkout");
        assertThat(checklistContext.description()).isEqualTo("Card payment checklist");
        assertThat(checklistContext.testType()).isEqualTo("regression");
        assertThat(checklistContext.projectId()).isEqualTo(projectId.toString());
        assertThat(checklistContext.maxItems()).isEqualTo(12);
    }
}
