package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.QualityMetricsTool;
import com.svedentsov.qa.tms.agent.tools.StatisticsCalculatorTool;
import com.svedentsov.qa.tms.agent.tools.TestCaseLoaderTool;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QualityGateSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private TestCaseLoaderTool loaderTool;

    private QualityGateSkill skill;
    private UUID projectId;
    private Map<String, AgentTool<?, ?>> tools;

    @BeforeEach
    void setUp() {
        projectId = UUID.randomUUID();
        skill = new QualityGateSkill(
                llmClient,
                new JsonExtractorUtil(new ObjectMapper())
        );
        tools = Map.of(
                TestCaseLoaderTool.NAME, loaderTool,
                StatisticsCalculatorTool.NAME, new StatisticsCalculatorTool(),
                QualityMetricsTool.NAME, new QualityMetricsTool()
        );
        when(loaderTool.execute(any(TestCaseLoaderTool.Input.class)))
                .thenReturn(Mono.just(TestCaseLoaderTool.Output.list(testCases(projectId))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPublishExactDeterministicQualityGateSignalsWithoutAiTelemetry() {
        QualityGateSkill.Context context = new QualityGateSkill.Context(
                projectId,
                "2026.07",
                85.0,
                70.0,
                false,
                false,
                17,
                2,
                1
        );

        AgentSkillResult result = skill.execute(context, tools).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        Map<String, Object> data = result.getData();
        Map<String, Object> signals = (Map<String, Object>) data.get("qualityGateSignals");
        Map<String, Object> statistics = (Map<String, Object>) data.get("statistics");

        assertThat(signals)
                .containsEntry("total_test_cases", 20)
                .containsEntry("passed_tests", 17)
                .containsEntry("failed_tests", 2)
                .containsEntry("skipped_tests", 1)
                .containsEntry("pass_rate_percent", 85.0)
                .containsKey("coverage_score_percent")
                .containsKey("automation_score_percent")
                .containsKey("overall_quality_score");
        assertThat((double) signals.get("overall_quality_score"))
                .isEqualTo((double) data.get("releaseReadinessScore"));
        assertThat(statistics).containsEntry("criticalPriorityTests", 3L);
        assertThat(data)
                .doesNotContainKeys("inputTokens", "outputTokens", "totalTokens", "modelName");
        verifyNoInteractions(llmClient);
    }

    @Test
    void shouldPreserveProviderTokenUsageWhenAiReviewIsEnabled() {
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                        """
                        {
                          "decision": "GO",
                          "confidence": 91,
                          "summary": "Release criteria are satisfied"
                        }
                        """,
                        311,
                        89,
                        null,
                        "gpt-oss:20b"
                )));
        QualityGateSkill.Context context = new QualityGateSkill.Context(
                projectId,
                "2026.07",
                85.0,
                70.0,
                false,
                true,
                17,
                2,
                1
        );

        AgentSkillResult result = skill.execute(context, tools).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData())
                .containsEntry("inputTokens", 311L)
                .containsEntry("outputTokens", 89L)
                .containsEntry("totalTokens", 400L)
                .containsEntry("modelName", "gpt-oss:20b")
                .containsEntry("decision", "GO");
    }

    private List<TestCase> testCases(UUID projectId) {
        List<TestType> types = new ArrayList<>();
        types.addAll(java.util.Collections.nCopies(12, TestType.POSITIVE));
        types.addAll(java.util.Collections.nCopies(4, TestType.NEGATIVE));
        types.addAll(java.util.Collections.nCopies(2, TestType.EDGE_CASE));
        types.add(TestType.SECURITY);
        types.add(TestType.INTEGRATION);

        List<Priority> priorities = new ArrayList<>();
        priorities.addAll(java.util.Collections.nCopies(3, Priority.CRITICAL));
        priorities.addAll(java.util.Collections.nCopies(5, Priority.HIGH));
        priorities.addAll(java.util.Collections.nCopies(8, Priority.MEDIUM));
        priorities.addAll(java.util.Collections.nCopies(4, Priority.LOW));

        List<TestCase> testCases = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            testCases.add(TestCase.builder()
                    .id(UUID.randomUUID())
                    .projectId(projectId)
                    .title("Quality gate fixture " + (index + 1))
                    .type(types.get(index))
                    .priority(priorities.get(index))
                    .status(TestCaseStatus.ACTIVE)
                    .automated(index < 12)
                    .build());
        }
        return testCases;
    }
}
