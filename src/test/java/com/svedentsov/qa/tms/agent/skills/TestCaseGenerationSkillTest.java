package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseGenerationResult;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCaseGenerationSkillTest {

    @Mock
    private UnifiedLlmClient llmClient;

    @Mock
    private TestCasePersistenceService persistenceService;

    private TestCaseGenerationSkill skill;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        skill = new TestCaseGenerationSkill(
                llmClient,
                objectMapper,
                new JsonExtractorUtil(objectMapper)
        );
        skill.setPersistenceService(persistenceService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldParseWrappedTestsAndNormalizeObjectSteps() {
        String response = """
                {
                  "tests": [
                    {
                      "title": "Successful 3DS payment",
                      "type": "POSITIVE",
                      "priority": "CRITICAL",
                      "description": "Card payment succeeds",
                      "preconditions": "User has a card",
                      "steps": [
                        {"step": 1, "action": "Open checkout", "expected": "Checkout is opened"},
                        {"step": 2, "action": "Confirm 3DS", "expected": "Order is paid"}
                      ],
                      "expectedResult": "Order status is PAID",
                      "tags": ["payment", "3ds"]
                    }
                  ]
                }
                """;
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                        response, 321, 123, null, "gpt-oss:20b"
                )));

        AgentSkillResult result = skill.execute(
                new TestCaseGenerationSkill.Context(
                        "Card payment requires 3DS",
                        List.of("POSITIVE"),
                        1,
                        null,
                        null
                ),
                Map.of()
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData())
                .containsEntry("totalCount", 1)
                .containsEntry("promptTokens", 321L)
                .containsEntry("completionTokens", 123L)
                .containsEntry("inputTokens", 321L)
                .containsEntry("outputTokens", 123L)
                .containsEntry("totalTokens", 444L)
                .containsEntry("modelName", "gpt-oss:20b");
        assertThat(result.getData().get("usage")).isEqualTo(Map.of(
                "promptTokens", 321L,
                "completionTokens", 123L,
                "totalTokens", 444L,
                "modelName", "gpt-oss:20b"
        ));

        List<TestCaseGenerationResult> testCases = (List<TestCaseGenerationResult>) result.getData().get("testCases");
        assertThat(testCases).hasSize(1);
        assertThat(testCases.getFirst().title()).isEqualTo("Successful 3DS payment");
        assertThat(testCases.getFirst().steps()).containsExactly(
                "1. Open checkout -> Checkout is opened",
                "2. Confirm 3DS -> Order is paid"
        );
    }

    @Test
    void shouldFailWhenGenerationProducesZeroTestCases() {
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(
                        "{\"tests\":[]}", 25, 4, null, "gpt-oss:20b"
                )));

        AgentSkillResult result = skill.execute(
                new TestCaseGenerationSkill.Context(
                        "Card payment requires 3DS",
                        List.of("POSITIVE"),
                        1,
                        null,
                        null
                ),
                Map.of()
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getErrorMessage()).isEqualTo("Generation produced zero test cases");
        assertThat(result.getData())
                .containsEntry("inputTokens", 25L)
                .containsEntry("outputTokens", 4L)
                .containsEntry("totalTokens", 29L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldParseSingleTestCaseObjectAndNormalizeObjectSteps() {
        String response = """
                {
                  "title": "Successful 3DS payment",
                  "type": "POSITIVE",
                  "priority": "CRITICAL",
                  "description": "Card payment succeeds",
                  "preconditions": "User has a card",
                  "steps": [
                    {"step": 1, "action": "Open checkout", "expected": "Checkout is opened"}
                  ],
                  "expectedResult": "Order status is PAID",
                  "tags": ["payment", "3ds"]
                }
                """;
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(response, 80, 30)));

        AgentSkillResult result = skill.execute(
                new TestCaseGenerationSkill.Context(
                        "Card payment requires 3DS",
                        List.of("POSITIVE"),
                        1,
                        null,
                        null
                ),
                Map.of()
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).containsEntry("totalCount", 1);

        List<TestCaseGenerationResult> testCases = (List<TestCaseGenerationResult>) result.getData().get("testCases");
        assertThat(testCases).hasSize(1);
        assertThat(testCases.getFirst().title()).isEqualTo("Successful 3DS payment");
        assertThat(testCases.getFirst().steps()).containsExactly("1. Open checkout -> Checkout is opened");
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPersistGeneratedTestCasesWhenProjectIdProvided() {
        UUID projectId = UUID.randomUUID();
        UUID savedId = UUID.randomUUID();
        String response = """
                {
                  "testCases": [
                    {
                      "title": "Успешная оплата картой",
                      "type": "POSITIVE",
                      "priority": "CRITICAL",
                      "description": "Покупатель оплачивает заказ банковской картой",
                      "preconditions": "Корзина содержит один товар",
                      "steps": [
                        {"step": 1, "action": "Открыть форму оплаты", "expected": "Форма оплаты отображается"},
                        {"step": 2, "action": "Подтвердить 3-D Secure", "expected": "Банк возвращает успешную авторизацию"}
                      ],
                      "expectedResult": "Заказ получает статус Оплачен",
                      "tags": ["payment", "3ds"]
                    }
                  ]
                }
                """;
        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse(response, 120, 60)));
        when(persistenceService.saveDetailedTestCases(
                anyList(),
                eq(projectId),
                isNull(),
                eq("test-case-generation-skill")
        )).thenReturn(Mono.just(List.of(TestCase.builder()
                .id(savedId)
                .title("Успешная оплата картой")
                .type(TestType.POSITIVE)
                .priority(Priority.CRITICAL)
                .status(TestCaseStatus.DRAFT)
                .build())));

        AgentSkillResult result = skill.execute(
                new TestCaseGenerationSkill.Context(
                        "Оплата банковской картой должна проходить через 3-D Secure",
                        List.of("POSITIVE"),
                        1,
                        null,
                        projectId
                ),
                Map.of()
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData())
                .containsEntry("totalCount", 1)
                .containsEntry("persistedCount", 1)
                .containsEntry("testCaseIds", List.of(savedId))
                .containsEntry("statuses", List.of("DRAFT"));

        ArgumentCaptor<List<TestCasePersistenceService.DetailedTestCaseData>> dataCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(persistenceService).saveDetailedTestCases(
                dataCaptor.capture(),
                eq(projectId),
                isNull(),
                eq("test-case-generation-skill")
        );
        TestCasePersistenceService.DetailedTestCaseData data = dataCaptor.getValue().getFirst();
        assertThat(data.title()).isEqualTo("Успешная оплата картой");
        assertThat(data.type()).isEqualTo(TestType.POSITIVE);
        assertThat(data.priority()).isEqualTo(Priority.CRITICAL);
        assertThat(data.steps())
                .hasSize(2)
                .extracting(TestCaseStep::expectedResult)
                .containsExactly("Форма оплаты отображается", "Банк возвращает успешную авторизацию");
        assertThat(data.testData()).containsEntry("source", "test-case-generation-agent");
    }
}
