package com.svedentsov.qa.tms.agent.skills;

import com.svedentsov.qa.tms.agent.service.AgentCoverageService;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.QualityMetricsTool;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectCoverageAnalysisSkillTest {

    @Mock
    private AgentCoverageService coverageService;

    @Mock
    private TestCaseRepository testCaseRepository;

    private ProjectCoverageAnalysisSkill skill;

    @BeforeEach
    void setUp() {
        skill = new ProjectCoverageAnalysisSkill(coverageService, testCaseRepository);
    }

    @Test
    void shouldLoadPersistedTestCasesByIdsBeforeCoverageAnalysis() {
        UUID projectId = UUID.randomUUID();
        UUID firstTestCaseId = UUID.randomUUID();
        UUID secondTestCaseId = UUID.randomUUID();
        List<UUID> testCaseIds = List.of(firstTestCaseId, secondTestCaseId);

        when(testCaseRepository.findAllById(testCaseIds)).thenReturn(Flux.just(
                testCase(firstTestCaseId, projectId, "checkout: card approval", TestType.POSITIVE, Priority.HIGH),
                testCase(secondTestCaseId, projectId, "checkout: card decline", TestType.NEGATIVE, Priority.MEDIUM)
        ));

        Map<String, AgentTool<?, ?>> tools = Map.of(QualityMetricsTool.NAME, new QualityMetricsTool());
        ProjectCoverageAnalysisSkill.Context context = ProjectCoverageAnalysisSkill.Context.forTestCaseIds(
                testCaseIds,
                null,
                projectId,
                null
        );

        AgentSkillResult result = skill.execute(context, tools).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).containsEntry("testCaseCount", 2);
        assertThat(result.getData()).containsEntry("analyzedFrom", "test-case-ids");
        assertThat(result.getMap("moduleCoverage")).containsKey("checkout");
        assertThat(result.getListAs("coverageGaps", ProjectCoverageAnalysisSkill.CoverageGap.class)).isNotEmpty();
        verify(testCaseRepository).findAllById(testCaseIds);
    }

    private static TestCase testCase(UUID id, UUID projectId, String title, TestType type, Priority priority) {
        return TestCase.builder()
                .id(id)
                .projectId(projectId)
                .title(title)
                .description("Coverage fixture")
                .type(type)
                .priority(priority)
                .status(TestCaseStatus.ACTIVE)
                .automated(false)
                .build();
    }
}
