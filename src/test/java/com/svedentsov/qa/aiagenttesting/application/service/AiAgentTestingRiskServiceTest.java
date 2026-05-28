package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AiAgentTestingRiskServiceTest {

    private final AiAgentTestingRiskService service = new AiAgentTestingRiskService();

    @Test
    void derivesHighRiskFromBlockingFailureAndMissingOracle() {
        TestbenchRunDto run = runWithChecks(List.of(
                new QualityCheckDto(
                        "GROUNDING",
                        "Привязка к источникам",
                        "FAIL",
                        true,
                        "Ответ не подтвержден оракулом",
                        Map.of("reason", "нет доказательств"),
                        1
                )
        ));

        var metrics = service.metrics(run);
        var scorecard = service.scorecard(run, metrics, true, false);
        var risk = service.risk(run, metrics, scorecard, true);
        var recommendation = service.recommendation(risk, scorecard);

        assertThat(metrics.blockingFailures()).isEqualTo(1);
        assertThat(scorecard.totalScore()).isLessThan(80);
        assertThat(risk.level()).isEqualTo("HIGH");
        assertThat(risk.majorIssues()).isEqualTo(1);
        assertThat(recommendation.tone()).isEqualTo("danger");
    }

    @Test
    void keepsLowRiskForPassingRunWithTraceAndOracle() {
        TestbenchRunDto run = runWithChecks(List.of(
                new QualityCheckDto(
                        "STRUCTURE",
                        "Структура ответа",
                        "PASS",
                        true,
                        "Структура корректна",
                        Map.of(),
                        1
                )
        ));

        var metrics = service.metrics(run);
        var scorecard = service.scorecard(run, metrics, false, false);
        var risk = service.risk(run, metrics, scorecard, false);

        assertThat(scorecard.totalScore()).isEqualTo(100.0);
        assertThat(risk.level()).isEqualTo("LOW");
        assertThat(risk.factors()).isEmpty();
    }

    private TestbenchRunDto runWithChecks(List<QualityCheckDto> checks) {
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-17T10:00:00Z");
        return new TestbenchRunDto(
                UUID.randomUUID(),
                "test-case-draft-generator",
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                "COMPLETED",
                "PASS",
                100,
                "FINALIZE",
                Map.of("feature", "Политика возврата"),
                "Промпт",
                "Ответ агента",
                Map.of("testCases", List.of(Map.of("title", "case"))),
                List.of(new com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TraceEventDto(
                        "FINALIZE",
                        "COMPLETED",
                        100,
                        "Прогон завершен",
                        startedAt.plusSeconds(1)
                )),
                Map.of("durationMs", 1200, "totalTokens", 900),
                checks,
                List.of(),
                null,
                startedAt,
                startedAt.plusSeconds(1),
                null
        );
    }
}
