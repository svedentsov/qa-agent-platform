package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioSimilarityLink;
import com.svedentsov.qa.agentops.domain.scenariogenerator.repository.AgentOpsScenarioSimilarityLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsPackageScenario;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentOpsScenarioSimilarityServiceTest {

    @Test
    void shouldDetectSimilarGeneratedAndPackageScenarios() {
        AgentOpsScenarioSimilarityService service = new AgentOpsScenarioSimilarityService(mock(AgentOpsScenarioSimilarityLinkRepository.class));
        UUID generatedId = UUID.randomUUID();
        UUID packageScenarioId = UUID.randomUUID();

        AgentOpsScenarioSimilarityService.SimilaritySummary summary = service.evaluate(
                candidate("Статус возврата по телефону", "Проверяет статус возврата и безопасную идентификацию клиента"),
                List.of(AgentOpsGeneratedScenario.builder()
                        .id(generatedId)
                        .title("Статус возврата по телефону")
                        .description("Проверяет статус возврата и безопасную идентификацию клиента")
                        .scenarioType("functional")
                        .build()),
                List.of(AgentOpsPackageScenario.builder()
                        .id(packageScenarioId)
                        .name("Статус возврата по телефону")
                        .description("Опубликованный сценарий пакета для статуса возврата")
                        .code("refund_status_phone")
                        .build())
        );

        assertThat(summary.duplicateCount()).isEqualTo(2);
        assertThat(summary.maxScore()).isGreaterThan(new BigDecimal("0.50"));
        assertThat(summary.items())
                .extracting(AgentOpsScenarioSimilarityService.SimilarityCandidate::similarScenarioId)
                .contains(generatedId);
        assertThat(summary.items())
                .extracting(AgentOpsScenarioSimilarityService.SimilarityCandidate::similarPackageScenarioId)
                .contains(packageScenarioId);
    }

    @Test
    void shouldPersistSimilarityLinksFromSummary() {
        AgentOpsScenarioSimilarityLinkRepository repository = mock(AgentOpsScenarioSimilarityLinkRepository.class);
        AgentOpsScenarioSimilarityService service = new AgentOpsScenarioSimilarityService(repository);
        UUID scenarioId = UUID.randomUUID();
        UUID similarScenarioId = UUID.randomUUID();

        when(repository.save(any(AgentOpsScenarioSimilarityLink.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentOpsScenarioSimilarityService.SimilaritySummary summary = new AgentOpsScenarioSimilarityService.SimilaritySummary(
                new BigDecimal("0.7500"),
                1,
                List.of(AgentOpsScenarioSimilarityService.SimilarityCandidate.builder()
                        .similarScenarioId(similarScenarioId)
                        .score(new BigDecimal("0.7500"))
                        .reason("похожий сценарий")
                        .build())
        );

        StepVerifier.create(service.saveLinks(scenarioId, summary))
                .assertNext(links -> {
                    assertThat(links).singleElement().satisfies(link -> {
                        assertThat(link.getScenarioId()).isEqualTo(scenarioId);
                        assertThat(link.getSimilarScenarioId()).isEqualTo(similarScenarioId);
                        assertThat(link.getSimilarityScore()).isEqualByComparingTo("0.7500");
                        assertThat(link.getCreatedAt()).isNotNull();
                    });
                })
                .verifyComplete();
    }

    private AgentOpsScenarioGenerationCandidate candidate(String title, String description) {
        return AgentOpsScenarioGenerationCandidate.builder()
                .title(title)
                .description(description)
                .scenarioType("functional")
                .priority("medium")
                .inputPayload(Map.of("userMessage", title))
                .expectedOutcome(Map.of("summary", "Ожидаемое поведение"))
                .checkedMetrics(List.of(Map.of("code", "answer_accuracy", "label", "Точность ответа")))
                .passCriteria(List.of(Map.of("label", "Точность >= 0.90", "threshold", new BigDecimal("0.90"), "required", true, "unit", "ratio")))
                .negativeVariantsCount(2)
                .edgeCasesCount(2)
                .requiresHumanApproval(false)
                .tags(List.of("возврат", "статус"))
                .riskTags(List.of("функциональный"))
                .sourceRefs(List.of())
                .build();
    }
}
