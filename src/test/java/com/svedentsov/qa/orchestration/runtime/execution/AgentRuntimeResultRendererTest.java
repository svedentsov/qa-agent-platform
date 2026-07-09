package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeResultRendererTest {

    @Test
    @SuppressWarnings("unchecked")
    void pipelineObservationExportsImmutableDetailsAndStepMaps() {
        AgentRuntimeObservation observation = AgentRuntimeResultRenderer.pipelineObservation(
                "release-pipeline",
                List.of(new AgentResult(
                        "release-step",
                        AgentResult.Status.SUCCESS,
                        "Конвейер завершен",
                        Map.of("answer", "готово")
                ))
        );

        Map<String, Object> details = observation.details();
        List<Map<String, Object>> steps = (List<Map<String, Object>>) details.get("steps");
        Map<String, Object> firstStep = steps.getFirst();

        assertThat(details)
                .containsEntry("pipelineName", "release-pipeline")
                .containsEntry("stepCount", 1);
        assertThat(firstStep)
                .containsEntry("agentName", "release-step")
                .containsEntry("status", "SUCCESS")
                .containsEntry("summary", "Конвейер завершен");
        assertThatThrownBy(() -> details.put("later", true))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> steps.add(Map.of("late", true)))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> firstStep.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void summaryOrStatusUsesRussianStatusFallback() {
        AgentResult result = new AgentResult(
                "approval-step",
                AgentResult.Status.PENDING,
                "",
                Map.of()
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .isEqualTo("Статус: ожидает подтверждения");
    }

    @Test
    void summaryOrStatusRendersNestedTmsReviewResult() {
        AgentResult result = new AgentResult(
                "test-case-analyzer",
                AgentResult.Status.SUCCESS,
                "{mode=COMBINED, agentName=test-case-analyzer, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "review", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "qualityScore", 85,
                                                                "qualityCategory", "GOOD",
                                                                "details", Map.of(
                                                                        "issuesCount", 3,
                                                                        "criticalIssuesCount", 0
                                                                ),
                                                                "overallAssessment", "Требуется уточнить ожидаемые результаты.",
                                                                "recommendations", List.of("Уточнить шаги и ожидаемые результаты")
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Score: 85 (GOOD)")
                .contains("Проблемы: 3, критические: 0")
                .contains("Оценка: Требуется уточнить ожидаемые результаты.")
                .contains("Рекомендации: Уточнить шаги и ожидаемые результаты");
    }

    @Test
    void summaryOrStatusRendersNestedTmsDraftCreatedIds() {
        AgentResult result = new AgentResult(
                "test-case-draft-generator",
                AgentResult.Status.SUCCESS,
                "{mode=SINGLE, agentName=test-case-draft-generator, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "test-case-draft", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "summary", "Создано 1 черновиков тест-кейсов",
                                                                "totalCount", 1,
                                                                "testCaseIds", List.of("d41781fd-a4ac-4d17-8f9c-59479466d986"),
                                                                "statuses", List.of("DRAFT"),
                                                                "positiveCount", 1,
                                                                "negativeCount", 0,
                                                                "edgeCaseCount", 0
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Создано 1 черновиков тест-кейсов")
                .contains("Test-case IDs: d41781fd-a4ac-4d17-8f9c-59479466d986")
                .contains("Statuses: DRAFT")
                .contains("Позитивные: 1")
                .doesNotContain("mode=SINGLE");
    }

    @Test
    void summaryOrStatusRendersNestedTmsGenerationCreatedIds() {
        AgentResult result = new AgentResult(
                "test-case-generator",
                AgentResult.Status.SUCCESS,
                "{mode=SINGLE, agentName=test-case-generator, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "test-case-generation", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "summary", "Generated 2 test cases",
                                                                "totalCount", 2,
                                                                "testCaseIds", List.of(
                                                                        "820909a2-1b34-46a9-8594-da91ac8f4b2a",
                                                                        "4bf4c70d-4e7c-4cb8-89d7-1a5aae7f6f3c"
                                                                ),
                                                                "statuses", List.of("DRAFT"),
                                                                "positiveCount", 1,
                                                                "negativeCount", 1,
                                                                "edgeCaseCount", 0
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Generated 2 test cases")
                .contains("Test-case IDs: 820909a2-1b34-46a9-8594-da91ac8f4b2a, 4bf4c70d-4e7c-4cb8-89d7-1a5aae7f6f3c")
                .contains("Statuses: DRAFT")
                .doesNotContain("mode=SINGLE");
    }

    @Test
    void summaryOrStatusRendersNestedTmsQualityGateDecision() {
        AgentResult result = new AgentResult(
                "test-quality-gate",
                AgentResult.Status.SUCCESS,
                "{mode=SINGLE, agentName=test-quality-gate, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "quality-gate", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "decision", "NO_GO",
                                                                "gateStatus", "FAILED",
                                                                "overallScore", 62.5,
                                                                "passRate", 75.0,
                                                                "coverageScore", 68.0,
                                                                "automationScore", 40.0,
                                                                "blockers", List.of("Pass rate below threshold: 75.0%"),
                                                                "recommendations", List.of("Fix failed tests before release")
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Quality gate: NO_GO (FAILED)")
                .contains("Overall score: 62.5")
                .contains("Pass rate: 75.0%")
                .contains("Blockers: Pass rate below threshold: 75.0%")
                .contains("Recommendations: Fix failed tests before release")
                .doesNotContain("mode=SINGLE");
    }

    @Test
    void summaryOrStatusRendersNestedTmsCoverageAnalysis() {
        AgentResult result = new AgentResult(
                "test-coverage-analyzer",
                AgentResult.Status.SUCCESS,
                "{mode=SINGLE, agentName=test-coverage-analyzer, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "project-coverage-analysis", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "testCaseCount", 2,
                                                                "analyzedFrom", "test-case-ids",
                                                                "moduleCoverage", Map.of(
                                                                        "checkout", Map.of(
                                                                                "totalTests", 2,
                                                                                "automatedTests", 0,
                                                                                "automationPercent", 0.0
                                                                        )
                                                                ),
                                                                "requirementCoverage", Map.of(
                                                                        "REQ-COV-1", Map.of(
                                                                                "requiredTests", 3,
                                                                                "actualTests", 2,
                                                                                "isCovered", false
                                                                        )
                                                                ),
                                                                "coverageGaps", List.of(
                                                                        Map.of(
                                                                                "type", "MODULE",
                                                                                "entityId", "checkout",
                                                                                "title", "Low test coverage"
                                                                        )
                                                                )
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Coverage analysis: 2 test cases from test-case-ids")
                .contains("Modules: 1")
                .contains("Requirements: 1, uncovered: 1")
                .contains("Coverage gaps: 1")
                .contains("Top gaps: MODULE checkout: Low test coverage")
                .doesNotContain("mode=SINGLE");
    }

    @Test
    void summaryOrStatusDoesNotTreatTmsDetailEnrichmentAsCreation() {
        AgentResult result = new AgentResult(
                "test-case-detail-generator",
                AgentResult.Status.SUCCESS,
                "{mode=SINGLE, agentName=test-case-detail-generator, errorCount=0, totalSkills=1, successCount=1}",
                Map.of(
                        "data", Map.of(
                                "results", Map.of(
                                        "test-case-enrichment", Map.of(
                                                "skillResult", Map.of(
                                                        "data", Map.of(
                                                                "summary", "Enriched 1 test-case",
                                                                "count", 1,
                                                                "testCaseIds", List.of("8eedcc33-6576-42e1-85b4-44931f054e18")
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("test-case-detail-generator")
                .doesNotContain("Test-case IDs: 8eedcc33-6576-42e1-85b4-44931f054e18")
                .doesNotContain("Positive");
    }
    @Test
    void summaryOrStatusRendersAnalogyEngineSolutionDetails() {
        AgentResult result = new AgentResult(
                "analogy-engine",
                AgentResult.Status.SUCCESS,
                "Сгенерировано решение на основе аналогии.",
                Map.of(
                        "core_concept", "Отказоустойчивость",
                        "analogies_found", "Иммунная система, Противопожарные отсеки",
                        "solution", "Практическое решение: health-check, circuit breaker, fallback на read-only реплику."
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Agent: analogy-engine")
                .contains("Core concept: Отказоустойчивость")
                .contains("Analogies: Иммунная система, Противопожарные отсеки")
                .contains("Solution: Практическое решение: health-check, circuit breaker")
                .doesNotContain("Сгенерировано решение на основе аналогии.");
    }
}
