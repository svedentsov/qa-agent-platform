package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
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

    @Test
    void explicitChatDraftRequestSavesDetailedDraftWithoutLlm() {
        UUID projectId = UUID.randomUUID();
        UUID savedId = UUID.randomUUID();
        String title = "development-operator explicit draft";
        String requirements = "Через агента test-case-draft-generator "
                + "создай в проекте " + projectId
                + " черновой тест-кейс "
                + "с названием \"" + title + "\". "
                + "Требование: пользователь "
                + "оплачивает заказ банковской "
                + "картой, если 3-D Secure "
                + "подтвержден успешно. "
                + "Включи шаги на русском "
                + "языке и ожидаемый "
                + "результат.";

        when(persistenceService.saveDetailedTestCase(
                any(TestCasePersistenceService.DetailedTestCaseData.class),
                eq(projectId),
                isNull(),
                eq("test-case-draft-skill"),
                eq(0L),
                eq(0L),
                eq(0L)
        )).thenReturn(Mono.just(TestCase.builder()
                .id(savedId)
                .title(title)
                .type(TestType.POSITIVE)
                .priority(Priority.MEDIUM)
                .status(TestCaseStatus.DRAFT)
                .build()));

        StepVerifier.create(skill.execute(new TestCaseDraftSkill.Context(
                        requirements,
                        null,
                        projectId,
                        null,
                        List.of(),
                        1,
                        null
                ), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("totalCount", Integer.class) == 1
                                && result.getAs("testCaseIds", List.class).contains(savedId)
                                && result.getAs("statuses", List.class).contains("DRAFT"))
                .verifyComplete();

        ArgumentCaptor<TestCasePersistenceService.DetailedTestCaseData> dataCaptor =
                ArgumentCaptor.forClass(TestCasePersistenceService.DetailedTestCaseData.class);
        verify(persistenceService).saveDetailedTestCase(
                dataCaptor.capture(),
                eq(projectId),
                isNull(),
                eq("test-case-draft-skill"),
                eq(0L),
                eq(0L),
                eq(0L)
        );
        TestCasePersistenceService.DetailedTestCaseData data = dataCaptor.getValue();
        assertThat(data.title()).isEqualTo(title);
        assertThat(data.description()).contains("3-D Secure");
        assertThat(data.steps())
                .hasSize(3)
                .extracting(TestCaseStep::order)
                .containsExactly(1, 2, 3);
        assertThat(data.steps().get(1).expectedResult()).contains("3-D Secure");
        assertThat(data.expectedResult()).contains("Оплата банковской картой");
        assertThat(data.testData()).containsEntry("source", "test-case-draft-agent-explicit-chat");
        verify(llmClient, never()).callWithTemplateForJsonWithTokenUsage(
                any(),
                anyMap(),
                any(ModelCapability.class)
        );
    }

    @Test
    void explicitRussianUnquotedDraftRequestSavesOneDetailedDraftWithNumberedSteps() {
        UUID projectId = UUID.randomUUID();
        UUID savedId = UUID.randomUUID();
        String title = "QA_V318_RU_1783523970";
        String requirements = "Через агента test-case-draft-generator "
                + "создай черновик тест-кейса "
                + "в проекте " + projectId + ". "
                + "Название: " + title + ". "
                + "Функциональность: "
                + "повторная оплата банковской картой. "
                + "Добавь 3 шага: "
                + "1. Открыть экран оплаты. "
                + "2. Ввести валидную карту и сумму 1200 рублей. "
                + "3. Повторно отправить оплату после временной ошибки. "
                + "Ожидаемый результат: "
                + "платеж повторно принят, "
                + "статус тест-кейса DRAFT.";

        when(persistenceService.saveDetailedTestCase(
                any(TestCasePersistenceService.DetailedTestCaseData.class),
                eq(projectId),
                isNull(),
                eq("test-case-draft-skill"),
                eq(0L),
                eq(0L),
                eq(0L)
        )).thenReturn(Mono.just(TestCase.builder()
                .id(savedId)
                .title(title)
                .type(TestType.POSITIVE)
                .priority(Priority.MEDIUM)
                .status(TestCaseStatus.DRAFT)
                .build()));

        StepVerifier.create(skill.execute(new TestCaseDraftSkill.Context(
                        requirements,
                        null,
                        projectId,
                        null,
                        List.of(),
                        10,
                        null
                ), Map.of()))
                .expectNextMatches(result ->
                        result.isSuccess()
                                && result.getAs("totalCount", Integer.class) == 1
                                && result.getAs("testCaseIds", List.class).contains(savedId)
                                && result.getAs("statuses", List.class).contains("DRAFT"))
                .verifyComplete();

        ArgumentCaptor<TestCasePersistenceService.DetailedTestCaseData> dataCaptor =
                ArgumentCaptor.forClass(TestCasePersistenceService.DetailedTestCaseData.class);
        verify(persistenceService).saveDetailedTestCase(
                dataCaptor.capture(),
                eq(projectId),
                isNull(),
                eq("test-case-draft-skill"),
                eq(0L),
                eq(0L),
                eq(0L)
        );
        TestCasePersistenceService.DetailedTestCaseData data = dataCaptor.getValue();
        assertThat(data.title()).isEqualTo(title);
        assertThat(data.steps())
                .hasSize(3)
                .extracting(TestCaseStep::action)
                .containsExactly(
                        "Открыть экран оплаты",
                        "Ввести валидную карту и сумму 1200 рублей",
                        "Повторно отправить оплату после временной ошибки"
                );
        assertThat(data.expectedResult())
                .isEqualTo("платеж повторно принят, "
                        + "статус тест-кейса DRAFT");
        verify(llmClient, never()).callWithTemplateForJsonWithTokenUsage(
                any(),
                anyMap(),
                any(ModelCapability.class)
        );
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
