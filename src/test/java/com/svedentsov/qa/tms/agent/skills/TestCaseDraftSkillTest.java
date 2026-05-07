package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseDraftSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private TestCasePersistenceService persistenceService;

    private TestCaseDraftSkill skill;

    @BeforeEach
    void setUp() {
        JsonExtractorUtil jsonExtractorUtil = new JsonExtractorUtil(new ObjectMapper());
        skill = new TestCaseDraftSkill(llmClient, jsonExtractorUtil, persistenceService);
    }

    @Test
    void shouldAcceptTestCasesRootKeyFromLlmResponse() {
        UUID projectId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();

        when(llmClient.callWithTemplateForJsonWithTokenUsage(
                eq("test-case-draft"),
                anyMap(),
                eq(ModelCapability.BALANCED)
        )).thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("""
                {
                  "test_cases": [
                    {
                      "id": "TC001",
                      "title": "RFP with RSM - Positive",
                      "description": "Submit an RFP with a valid RSM attachment.",
                      "priority": "HIGH",
                      "type": "POSITIVE"
                    },
                    {
                      "id": "TC002",
                      "title": "RFP without RSM - Negative",
                      "description": "Submit an RFP without an RSM attachment.",
                      "priority": "HIGH",
                      "type": "NEGATIVE"
                    }
                  ]
                }
                """, 100, 50)));

        when(persistenceService.saveDraftsWithTokensAndDuration(
                anyList(),
                eq(projectId),
                eq(sourceId),
                eq("test-case-draft-skill"),
                eq(100L),
                eq(50L),
                anyLong()
        )).thenAnswer(invocation -> {
            List<TestCasePersistenceService.DraftItem> items = invocation.getArgument(0);
            List<TestCase> saved = items.stream()
                    .map(item -> TestCase.builder()
                            .id(UUID.randomUUID())
                            .title(item.title())
                            .type(TestType.valueOf(item.type()))
                            .priority(Priority.valueOf(item.priority()))
                            .build())
                    .toList();
            return Mono.just(saved);
        });

        StepVerifier.create(skill.execute(context(projectId, sourceId), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("totalCount", Integer.class) == 2
                                && result.getAs("positiveCount", Long.class) == 1L
                                && result.getAs("negativeCount", Long.class) == 1L)
                .verifyComplete();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> templateParamsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(llmClient).callWithTemplateForJsonWithTokenUsage(
                eq("test-case-draft"),
                templateParamsCaptor.capture(),
                eq(ModelCapability.BALANCED)
        );
        Map<String, Object> templateParams = templateParamsCaptor.getValue();
        assertThat(templateParams)
                .containsEntry("count", 20)
                .containsEntry("maxCount", 20)
                .containsKey("suggestedCount");
        assertThat((Integer) templateParams.get("suggestedCount"))
                .isPositive()
                .isLessThanOrEqualTo(20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TestCasePersistenceService.DraftItem>> draftItemsCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(persistenceService).saveDraftsWithTokensAndDuration(
                draftItemsCaptor.capture(),
                eq(projectId),
                eq(sourceId),
                eq("test-case-draft-skill"),
                eq(100L),
                eq(50L),
                anyLong()
        );
        assertThat(draftItemsCaptor.getValue())
                .extracting(TestCasePersistenceService.DraftItem::title)
                .containsExactly("RFP with RSM - Positive", "RFP without RSM - Negative");
    }

    private TestCaseDraftSkill.Context context(UUID projectId, UUID sourceId) {
        return new TestCaseDraftSkill.Context(
                "RFP processing requirements",
                null,
                projectId,
                sourceId,
                List.of(),
                20,
                "AUTO"
        );
    }
}
