package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.service.AgentCoverageService;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TmsProjectAnalyticsAgentTest {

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

    @Mock
    private AgentCoverageService coverageService;

    private TmsProjectAnalyticsAgent agent;

    @BeforeEach
    void setUp() {
        agent = new TmsProjectAnalyticsAgent(
                eventService,
                llmClient,
                new ObjectMapper(),
                new JsonExtractorUtil(new ObjectMapper()),
                skillRegistry,
                toolRegistry,
                strategyResolver,
                coverageService
        );
    }

    @Test
    void shouldExposeRegisteredCoverageSkillName() {
        when(skillRegistry.hasSkill(ProjectCoverageAnalysisSkill.NAME)).thenReturn(true);
        when(skillRegistry.canExecute(ProjectCoverageAnalysisSkill.NAME)).thenReturn(true);

        List<String> availableSkills = agent.getAvailableSkillsForDomain();

        assertThat(availableSkills).containsExactly(ProjectCoverageAnalysisSkill.NAME);
        assertThat(availableSkills).doesNotContain("ProjectCoverageAnalysisSkill");
    }

    @Test
    void shouldCreateTypedCoverageContextFromRussianQueryProjectId() {
        UUID projectId = UUID.randomUUID();

        AgentContext context = AgentContext.builder()
                .input("query", "Проведи реальную аналитику проекта projectId " + projectId + " по покрытию тестами")
                .input("requirements", Map.of("REQ-PA-1", "2", "REQ-PA-2", 1))
                .build();

        Object result = agent.createSkillContext(ProjectCoverageAnalysisSkill.NAME, context, null, null);

        assertThat(result).isInstanceOf(ProjectCoverageAnalysisSkill.Context.class);
        ProjectCoverageAnalysisSkill.Context coverageContext = (ProjectCoverageAnalysisSkill.Context) result;

        assertThat(coverageContext.projectId()).isEqualTo(projectId);
        assertThat(coverageContext.agentName()).isEqualTo("project-analytics");
        assertThat(coverageContext.requirements()).containsEntry("REQ-PA-1", 2);
        assertThat(coverageContext.requirements()).containsEntry("REQ-PA-2", 1);
        assertThat(coverageContext.testCases()).isNull();
        assertThat(coverageContext.testCaseIds()).isNull();
    }
}
