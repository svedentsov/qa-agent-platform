package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.ProjectCoverageAnalysisSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class TmsTestCoverageAnalyzerAliasAgentTest {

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

    private TmsTestCoverageAnalyzerAliasAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsTestCoverageAnalyzerAliasAgent(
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
    void shouldCreateTypedCoverageContextFromAgentChatPayload() {
        UUID projectId = UUID.randomUUID();
        UUID firstTestCaseId = UUID.randomUUID();
        UUID secondTestCaseId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId.toString())
                .input("testCaseIds", List.of(firstTestCaseId.toString(), secondTestCaseId.toString()))
                .input("requirements", Map.of("REQ-COV-1", "2", "REQ-COV-2", 1))
                .build();

        Object result = agent.createSkillContext(ProjectCoverageAnalysisSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(ProjectCoverageAnalysisSkill.Context.class);
        ProjectCoverageAnalysisSkill.Context coverageContext = (ProjectCoverageAnalysisSkill.Context) result;

        assertThat(coverageContext.projectId()).isEqualTo(projectId);
        assertThat(coverageContext.agentName()).isEqualTo("test-coverage-analyzer");
        assertThat(coverageContext.testCaseIds()).containsExactly(firstTestCaseId, secondTestCaseId);
        assertThat(coverageContext.requirements()).containsEntry("REQ-COV-1", 2);
        assertThat(coverageContext.requirements()).containsEntry("REQ-COV-2", 1);
        assertThat(coverageContext.testCases()).isNull();
    }
}
