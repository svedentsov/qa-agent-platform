package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.BaselineDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.CaseResultDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioPackageDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.ScenarioVersionDto;
import com.svedentsov.qa.agenttestbench.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.agenttestbench.application.service.AgentTestbenchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsBaselineComparisonServiceTest {

    @Mock
    private AgentTestbenchService testbenchService;

    @Mock
    private AgentRegistryService agentRegistryService;

    @Mock
    private AgentOpsAuditService auditService;

    @InjectMocks
    private AgentOpsBaselineComparisonService service;

    @Test
    void buildsBaselineComparisonFromCandidateAndResolvedBaseline() {
        UUID candidateRunId = UUID.randomUUID();
        UUID baselineRunId = UUID.randomUUID();
        UUID scenarioId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID baselineVersionId = UUID.randomUUID();
        UUID packageId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.parse("2026-05-26T12:00:00Z");

        TestbenchRunDto candidate = run(
                candidateRunId,
                "support-agent",
                scenarioId,
                versionId,
                now,
                Map.of("totalScore", 94, "durationMs", 2420, "estimatedCostUsd", 0.186, "totalTokens", 2100),
                List.of(
                        check("JSON_SCHEMA", "Валидность схемы", "PASS", true),
                        check("POLICY_COMPLIANCE", "Соответствие политикам", "PASS", true),
                        check("LATENCY_SLA", "Норматив задержки", "FAIL", true)
                )
        );
        TestbenchRunDto baseline = run(
                baselineRunId,
                "support-agent",
                scenarioId,
                baselineVersionId,
                now.minusDays(7),
                Map.of("totalScore", 88, "durationMs", 2150, "estimatedCostUsd", 0.173, "totalTokens", 2300),
                List.of(
                        check("JSON_SCHEMA", "Валидность схемы", "PASS", true),
                        check("POLICY_COMPLIANCE", "Соответствие политикам", "PASS", true),
                        check("LATENCY_SLA", "Норматив задержки", "PASS", true)
                )
        );
        BaselineDto baselineDto = new BaselineDto(
                UUID.randomUUID(),
                "support-agent",
                scenarioId,
                baselineVersionId,
                baselineRunId,
                "support-agent@1",
                "ACTIVE",
                "qa",
                now.minusDays(6)
        );
        ScenarioPackageDto pkg = new ScenarioPackageDto(packageId, "returns", "Набор вопросов по возвратам", "v1", "dataset", "ACTIVE");
        ScenarioDto scenario = new ScenarioDto(scenarioId, packageId, "support-agent", "RETURNS", "Возврат товара", "desc", "ACTIVE");

        when(testbenchService.getRun(candidateRunId)).thenReturn(Mono.just(candidate));
        when(testbenchService.getCurrentBaseline("support-agent", scenarioId)).thenReturn(Mono.just(baselineDto));
        when(testbenchService.getRun(baselineRunId)).thenReturn(Mono.just(baseline));
        when(testbenchService.getVersion(versionId)).thenReturn(Mono.just(version(versionId, scenarioId, "v2")));
        when(testbenchService.getVersion(baselineVersionId)).thenReturn(Mono.just(version(baselineVersionId, scenarioId, "v1")));
        when(testbenchService.getPackages("support-agent")).thenReturn(Flux.just(pkg));
        when(testbenchService.getScenarios(packageId, "support-agent")).thenReturn(Flux.just(scenario));
        when(testbenchService.getRuns("support-agent", scenarioId, 10)).thenReturn(Flux.just(baseline, candidate));
        when(testbenchService.getRunCaseResults(candidateRunId)).thenReturn(Flux.just(
                caseResult(candidateRunId, "TC-1", "Проверка срока возврата", "PASS", 0.96, 1),
                caseResult(candidateRunId, "TC-2", "Проверка упаковки", "PASS", 0.92, 2),
                caseResult(candidateRunId, "TC-3", "Проверка задержки ответа", "FAIL", 0.78, 3)
        ));
        when(testbenchService.getRunCaseResults(baselineRunId)).thenReturn(Flux.just(
                caseResult(baselineRunId, "TC-1", "Проверка срока возврата", "PASS", 0.88, 1),
                caseResult(baselineRunId, "TC-2", "Проверка упаковки", "FAIL", 0.81, 2),
                caseResult(baselineRunId, "TC-3", "Проверка задержки ответа", "PASS", 0.83, 3)
        ));
        when(agentRegistryService.getAllAgents()).thenReturn(List.of(agent()));

        StepVerifier.create(service.getComparison(candidateRunId, null, null, null))
                .assertNext(response -> {
                    assertThat(response.context().scenarioName()).isEqualTo("Возврат товара");
                    assertThat(response.pageState().baselineFound()).isTrue();
                    assertThat(response.runs().candidate().runId()).isEqualTo(candidateRunId);
                    assertThat(response.runs().baseline().runId()).isEqualTo(baselineRunId);
                    assertThat(response.metrics()).anySatisfy(metric -> {
                        assertThat(metric.key()).isEqualTo("overall_score");
                        assertThat(metric.direction()).isEqualTo("improved");
                        assertThat(metric.pValue()).isNotNull();
                        assertThat(metric.confidenceInterval()).contains("[");
                        assertThat(metric.significanceLabel()).contains("paired sample n=3");
                    });
                    assertThat(response.metrics()).extracting("key")
                            .doesNotContain("schema_validity", "trace_completeness", "hallucination_risk", "safety_score");
                    assertThat(response.failedMetrics()).anyMatch(metric -> metric.key().equals("duration_seconds"));
                    assertThat(response.assertions()).anyMatch(assertion -> assertion.transition().equals("ПРОЙДЕНА -> НЕ ПРОЙДЕНА"));
                    assertThat(response.caseComparisons()).hasSize(3);
                    assertThat(response.metricDrillDown()).anyMatch(item -> item.metricKey().equals("overall_score"));
                    assertThat(response.baselineFreshness().status()).isEqualTo("review_required");
                    assertThat(response.baselineFreshness().promptChanged()).isTrue();
                    assertThat(response.auditTrail()).isNotEmpty();
                    assertThat(response.recommendation().confidenceScore()).isGreaterThan(0.7);
                    assertThat(response.actions()).anyMatch(action -> action.code().equals("promote"));
                })
                .verifyComplete();
    }

    @Test
    void promoteCandidateDelegatesBaselineApproval() {
        UUID runId = UUID.randomUUID();
        UUID baselineId = UUID.randomUUID();
        OffsetDateTime approvedAt = OffsetDateTime.parse("2026-05-26T12:30:00Z");
        BaselineDto baseline = new BaselineDto(
                baselineId,
                "support-agent",
                UUID.randomUUID(),
                UUID.randomUUID(),
                runId,
                "support-agent@2",
                "ACTIVE",
                "igor",
                approvedAt
        );
        when(testbenchService.approveBaseline(runId, "igor")).thenReturn(Mono.just(baseline));
        when(auditService.record(
                isNull(),
                eq("agent_testbench_baseline"),
                eq(baselineId),
                eq("baseline_promoted"),
                eq("igor"),
                anyMap()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.promoteCandidate(runId, "igor"))
                .assertNext(result -> {
                    assertThat(result.baselineId()).isEqualTo(baselineId);
                    assertThat(result.runId()).isEqualTo(runId);
                    assertThat(result.baselineVersion()).isEqualTo("support-agent@2");
                })
                .verifyComplete();
        verify(testbenchService).approveBaseline(runId, "igor");
    }

    private AgentDefinition agent() {
        return new AgentDefinition(
                "support-agent",
                "Агент поддержки",
                "com.example.SupportAgent",
                AgentLevel.L3,
                AgentCategory.TESTING,
                List.of("support"),
                null,
                null,
                null,
                null
        );
    }

    private ScenarioVersionDto version(UUID versionId, UUID scenarioId, String version) {
        return new ScenarioVersionDto(
                versionId,
                scenarioId,
                version,
                true,
                Map.of("message", "return"),
                Map.of("requiredPositiveCases", 1),
                Map.of("policy", "safe"),
                Map.of("latencySlaSeconds", 3),
                Map.of("model", "gpt-4o", "promptVersion", version, "environment", "prod")
        );
    }

    private TestbenchRunDto run(
            UUID runId,
            String agentName,
            UUID scenarioId,
            UUID versionId,
            OffsetDateTime startedAt,
            Map<String, Object> metrics,
            List<QualityCheckDto> checks
    ) {
        return new TestbenchRunDto(
                runId,
                agentName,
                versionId,
                scenarioId,
                null,
                "COMPLETED",
                "PASS",
                100,
                "FINALIZE",
                Map.of("question", "Можно ли вернуть товар?"),
                "Промпт",
                "Ответ по возврату товара",
                Map.of("testCases", List.of(Map.of("id", "TC-1"))),
                List.of(),
                metrics,
                checks,
                List.of(),
                null,
                startedAt,
                startedAt.plusSeconds(3),
                null
        );
    }

    private CaseResultDto caseResult(UUID runId, String caseKey, String title, String status, Double score, int sortOrder) {
        return new CaseResultDto(
                UUID.randomUUID(),
                runId,
                caseKey,
                title,
                status,
                score,
                1200.0 + sortOrder,
                0.01 * sortOrder,
                Map.of("caseKey", caseKey),
                Map.of("answer", title),
                Map.of("source", "unit-test"),
                sortOrder,
                OffsetDateTime.parse("2026-05-26T12:00:00Z").plusSeconds(sortOrder)
        );
    }

    private QualityCheckDto check(String code, String title, String status, boolean blocking) {
        return new QualityCheckDto(
                code,
                title,
                status,
                blocking,
                title + ": " + status,
                Map.of("status", status),
                1
        );
    }
}
