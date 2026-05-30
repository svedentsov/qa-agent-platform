package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.TraceabilityAnalysisSkill;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TmsTraceabilityAgentTest {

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

    private TmsTraceabilityAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsTraceabilityAgent(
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
    void shouldFallbackProjectIdFromContextWhenPayloadDoesNotContainProjectId() {
        UUID projectId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input(TmsTraceabilityAgent.TEST_CASE_ID_KEY, testCaseId.toString())
                .build();

        Object result = agent.createSkillContext(
                TraceabilityAnalysisSkill.NAME,
                context,
                null,
                projectId
        );

        assertThat(result).isInstanceOf(TraceabilityAnalysisSkill.Context.class);
        TraceabilityAnalysisSkill.Context traceabilityContext = (TraceabilityAnalysisSkill.Context) result;

        assertThat(traceabilityContext.projectId()).isEqualTo(projectId);
        assertThat(traceabilityContext.testCaseId()).isEqualTo(testCaseId);
    }

    @Test
    void shouldPreferProjectIdFromPayloadOverContextArgument() {
        UUID contextProjectId = UUID.randomUUID();
        UUID payloadProjectId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input(TmsTraceabilityAgent.PROJECT_ID_KEY, payloadProjectId.toString())
                .input(TmsTraceabilityAgent.TEST_CASE_ID_KEY, testCaseId.toString())
                .build();

        Object result = agent.createSkillContext(
                TraceabilityAnalysisSkill.NAME,
                context,
                null,
                contextProjectId
        );

        assertThat(result).isInstanceOf(TraceabilityAnalysisSkill.Context.class);
        TraceabilityAnalysisSkill.Context traceabilityContext = (TraceabilityAnalysisSkill.Context) result;

        assertThat(traceabilityContext.projectId()).isEqualTo(payloadProjectId);
        assertThat(traceabilityContext.testCaseId()).isEqualTo(testCaseId);
    }

    @Test
    void shouldPassCreatedByFromPayloadToSkillContext() {
        UUID testCaseId = UUID.randomUUID();
        String createdBy = "traceability-bot";

        AgentContext context = AgentContext.builder()
                .input(TmsTraceabilityAgent.TEST_CASE_ID_KEY, testCaseId.toString())
                .input(TmsTraceabilityAgent.CREATED_BY_KEY, createdBy)
                .build();

        Object result = agent.createSkillContext(
                TraceabilityAnalysisSkill.NAME,
                context,
                null,
                null
        );

        assertThat(result).isInstanceOf(TraceabilityAnalysisSkill.Context.class);
        TraceabilityAnalysisSkill.Context traceabilityContext = (TraceabilityAnalysisSkill.Context) result;

        assertThat(traceabilityContext.createdBy()).isEqualTo(createdBy);
        assertThat(traceabilityContext.testCaseId()).isEqualTo(testCaseId);
    }
}
