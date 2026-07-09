package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.TestCaseGenerationSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TmsTestDesignerAgentTest {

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

    private TmsTestDesignerAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsTestDesignerAgent(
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
    void shouldExposeTestDesignerName() {
        assertThat(agent.getName()).isEqualTo("test-designer");
    }

    @Test
    void shouldUseGenerationContextForHappyPathDesign() {
        AgentContext context = AgentContext.builder()
                .input("requirements", "Successful card payment")
                .input("testTypes", List.of("POSITIVE"))
                .input("count", 1)
                .build();

        assertThat(agent.canHandle(context)).isTrue();

        Object result = agent.createSkillContext(TestCaseGenerationSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(TestCaseGenerationSkill.Context.class);
        TestCaseGenerationSkill.Context generationContext = (TestCaseGenerationSkill.Context) result;
        assertThat(generationContext.requirements()).isEqualTo("Successful card payment");
        assertThat(generationContext.testTypes()).containsExactly("POSITIVE");
        assertThat(generationContext.count()).isEqualTo(1);
    }
}
