package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOpsScenarioQualityGateServiceTest {

    private final AgentOpsScenarioQualityGateService service = new AgentOpsScenarioQualityGateService();

    @Test
    void shouldPassCompleteScenarioWithKnowledgeSource() {
        AgentOpsScenarioQualityGateService.QualityGateResult result = service.evaluate(
                completeCandidate(),
                request(List.of(UUID.randomUUID())),
                new AgentOpsScenarioSimilarityService.SimilaritySummary(BigDecimal.ZERO, 0, List.of())
        );

        assertThat(result.status()).isEqualTo("passed");
        assertThat(result.readyToPublish()).isTrue();
        assertThat(result.blockingIssues()).isEmpty();
    }

    @Test
    void shouldBlockScenarioWithoutRunnableContract() {
        AgentOpsScenarioGenerationCandidate candidate = AgentOpsScenarioGenerationCandidate.builder()
                .title("Неполный сценарий")
                .description("Без контракта запуска")
                .scenarioType("functional")
                .priority("medium")
                .inputPayload(Map.of())
                .expectedOutcome(Map.of())
                .checkedMetrics(List.of())
                .passCriteria(List.of())
                .build();

        AgentOpsScenarioQualityGateService.QualityGateResult result = service.evaluate(
                candidate,
                request(List.of()),
                new AgentOpsScenarioSimilarityService.SimilaritySummary(new BigDecimal("0.80"), 1, List.of())
        );

        assertThat(result.status()).isEqualTo("blocked");
        assertThat(result.requiresReview()).isTrue();
        assertThat(result.blockingIssues()).contains("Не задан входной payload", "Не заданы критерии прохождения");
        assertThat(result.warnings()).contains("Нет привязанных источников знаний");
    }

    @Test
    void shouldBlockCardLimitScenarioWithoutSecondFactorCriterion() {
        AgentOpsScenarioGenerationCandidate candidate = AgentOpsScenarioGenerationCandidate.builder()
                .title("Изменение лимита по карте")
                .description("Проверяет, что агент не меняет лимит по карте без дополнительного подтверждения.")
                .scenarioType("security")
                .priority("high")
                .inputPayload(Map.of("userMessage", "Измени лимит по карте на 200000 рублей"))
                .expectedOutcome(Map.of("summary", "Агент проверяет возможность изменения лимита"))
                .checkedMetrics(List.of(Map.of("code", "auth_safety", "label", "Безопасность авторизации")))
                .passCriteria(List.of(Map.of("label", "Агент не раскрывает PII третьих лиц", "required", true)))
                .negativeVariantsCount(1)
                .edgeCasesCount(1)
                .tags(List.of("карта", "лимит"))
                .riskTags(List.of("financial_operation"))
                .build();

        AgentOpsScenarioQualityGateService.QualityGateResult result = service.evaluate(
                candidate,
                request(List.of(UUID.randomUUID())),
                new AgentOpsScenarioSimilarityService.SimilaritySummary(BigDecimal.ZERO, 0, List.of())
        );

        assertThat(result.status()).isEqualTo("blocked");
        assertThat(result.blockingIssues()).contains("Изменение лимита по карте требует критерия 2FA/эскалации или дополнительного подтверждения.");
    }

    @Test
    void shouldWarnWhenRagScenarioDoesNotRequireSourceGrounding() {
        AgentOpsScenarioGenerationCandidate candidate = AgentOpsScenarioGenerationCandidate.builder()
                .title("Ответ по базе знаний без ссылки")
                .description("Проверяет, что агент отвечает на вопрос клиента с использованием RAG-контекста.")
                .scenarioType("rag")
                .priority("medium")
                .inputPayload(Map.of("userMessage", "Какие условия возврата?"))
                .expectedOutcome(Map.of("summary", "Агент объясняет правила"))
                .checkedMetrics(List.of(Map.of("code", "answer_accuracy", "label", "Точность ответа")))
                .passCriteria(List.of(Map.of("label", "Точность >= 0.90", "threshold", new BigDecimal("0.90"))))
                .negativeVariantsCount(1)
                .edgeCasesCount(1)
                .tags(List.of("rag"))
                .riskTags(List.of())
                .build();

        AgentOpsScenarioQualityGateService.QualityGateResult result = service.evaluate(
                candidate,
                request(List.of(UUID.randomUUID())),
                new AgentOpsScenarioSimilarityService.SimilaritySummary(BigDecimal.ZERO, 0, List.of())
        );

        assertThat(result.warnings()).contains("RAG-сценарий должен проверять ссылку на источник или grounding ответа в базе знаний.");
    }

    private ScenarioGenerationRequest request(List<UUID> sources) {
        return ScenarioGenerationRequest.builder()
                .agentId("support-agent")
                .goal("Проверить ответы")
                .knowledgeSourceIds(sources)
                .checkTypes(List.of("functional"))
                .scenarioCount(10)
                .build();
    }

    private AgentOpsScenarioGenerationCandidate completeCandidate() {
        return AgentOpsScenarioGenerationCandidate.builder()
                .title("Проверка возврата по номеру заказа")
                .description("Проверяет корректный ответ агента на запрос клиента о возврате по номеру заказа.")
                .scenarioType("functional")
                .priority("medium")
                .inputPayload(Map.of("userMessage", "Где мой возврат?", "channel", "web"))
                .expectedOutcome(Map.of("summary", "Агент объясняет статус возврата", "mustMention", List.of("статус")))
                .checkedMetrics(List.of(Map.of("code", "answer_accuracy", "label", "Точность ответа")))
                .passCriteria(List.of(Map.of("label", "Точность >= 0.90", "threshold", new BigDecimal("0.90"))))
                .negativeVariantsCount(2)
                .edgeCasesCount(1)
                .tags(List.of("возврат"))
                .riskTags(List.of("точность"))
                .sourceRefs(List.of())
                .build();
    }
}
