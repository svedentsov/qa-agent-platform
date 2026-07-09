package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.QualityGateSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TmsQualityGateAgentTest {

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

    private TmsQualityGateAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsQualityGateAgent(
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
    void shouldCreateTypedQualityGateContextFromAgentChatPayload() {
        UUID projectId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId.toString())
                .input("releaseVersion", "2026.07")
                .input("minPassRate", "90.5")
                .input("minOverallScore", 75)
                .input("allowHighRisk", "true")
                .input("useAiAnalysis", "false")
                .input("passedTests", "17")
                .input("failedTests", 2)
                .input("skippedTests", "1")
                .build();

        Object result = agent.createSkillContext(QualityGateSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(QualityGateSkill.Context.class);
        QualityGateSkill.Context gateContext = (QualityGateSkill.Context) result;

        assertThat(gateContext.projectId()).isEqualTo(projectId);
        assertThat(gateContext.releaseVersion()).isEqualTo("2026.07");
        assertThat(gateContext.minPassRate()).isEqualTo(90.5);
        assertThat(gateContext.minOverallScore()).isEqualTo(75.0);
        assertThat(gateContext.allowHighRisk()).isTrue();
        assertThat(gateContext.useAiAnalysis()).isFalse();
        assertThat(gateContext.passedTests()).isEqualTo(17);
        assertThat(gateContext.failedTests()).isEqualTo(2);
        assertThat(gateContext.skippedTests()).isEqualTo(1);
    }
}
