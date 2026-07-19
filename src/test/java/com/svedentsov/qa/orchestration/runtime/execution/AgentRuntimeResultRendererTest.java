package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeResultRendererTest {

    @Test
    void summaryOrStatusIncludesGeneratedScriptAsSafeCodeBlock() {
        AgentResult result = new AgentResult(
                "bug-repro-script-generator",
                AgentResult.Status.SUCCESS,
                "Script generated.",
                Map.of(
                        "generatedScript", "class Repro {\n    String marker = \"```\";\n}",
                        "language", "java\nunsafe"
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .startsWith("Script generated.")
                .contains("````text\nclass Repro")
                .endsWith("\n}\n````");
    }

    @Test
    void summaryOrStatusIncludesMermaidPayloadAsDiagramFence() {
        AgentResult result = new AgentResult(
                "mermaid-diagram-generator",
                AgentResult.Status.SUCCESS,
                "Diagram generated.",
                Map.of(
                        "code", "flowchart TD\n    A --> B\n",
                        "diagramType", "flowchart"
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .isEqualTo("Diagram generated.\n\n```mermaid\nflowchart TD\n    A --> B\n```");
    }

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
    @SuppressWarnings("unchecked")
    void pipelineObservationHidesTechnicalTraceAndReflectsVisibleFailure() {
        AgentRuntimeObservation observation = AgentRuntimeResultRenderer.pipelineObservation(
                "release-pipeline",
                List.of(
                        new AgentResult(
                                AgentPipelineExecutionService.PIPELINE_TRACE_AGENT,
                                AgentResult.Status.FAILURE,
                                "technical trace must stay hidden",
                                Map.of()
                        ),
                        new AgentResult("prepare", AgentResult.Status.SUCCESS, "prepared", Map.of()),
                        new AgentResult("publish", AgentResult.Status.FAILURE, "publication failed", Map.of())
                )
        );

        List<Map<String, Object>> steps = (List<Map<String, Object>>) observation.details().get("steps");

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.summary())
                .contains("prepare: prepared")
                .contains("publish: publication failed")
                .doesNotContain("technical trace");
        assertThat(steps).hasSize(2);
        assertThat(steps).extracting(step -> step.get("agentName"))
                .containsExactly("prepare", "publish");
    }

    @Test
    void pipelineObservationWithNoVisibleStepsIsSuccessfulAndExplainsTheAbsence() {
        AgentRuntimeObservation observation = AgentRuntimeResultRenderer.pipelineObservation("empty", null);

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.details()).containsEntry("stepCount", 0);
        assertThat(observation.summary()).isNotBlank();
    }

    @Test
    void summaryOrStatusRendersDirectQualityGateMetricsAndEmptyLists() {
        AgentResult result = new AgentResult(
                "test-quality-gate",
                AgentResult.Status.SUCCESS,
                "fallback",
                Map.of(
                        "decision", "GO",
                        "overallScore", 92.0,
                        "coverageScore", 88.0,
                        "automationScore", 67.0,
                        "blockers", List.of(),
                        "recommendations", List.of()
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Quality gate: GO")
                .contains("Coverage score: 88.0")
                .contains("Automation score: 67.0")
                .contains("Blockers: none")
                .contains("Recommendations: none");
    }

    @Test
    void summaryOrStatusCountsOnlyExplicitlyUncoveredRequirementsAndFormatsMixedGaps() {
        AgentResult result = new AgentResult(
                "test-coverage-analyzer",
                AgentResult.Status.SUCCESS,
                "fallback",
                Map.of(
                        "moduleCoverage", Map.of("api", Map.of("totalTests", 2)),
                        "requirementCoverage", Map.of(
                                "REQ-1", Map.of("covered", false),
                                "REQ-2", Map.of("covered", true)
                        ),
                        "coverageGaps", List.of(
                                "manual verification needed",
                                Map.of("entity", "api", "description", "missing integration coverage")
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result))
                .contains("Requirements: 2, uncovered: 1")
                .contains("Coverage gaps: 2")
                .contains("Top gaps: manual verification needed; api: missing integration coverage");
    }

    @Test
    void summaryOrStatusKeepsAnExactLengthAnalogySolutionAndTruncatesOnlyLongerText() {
        String exactLimit = "a".repeat(1200);
        String overLimit = "b".repeat(1201);

        AgentResult atLimit = new AgentResult(
                "analogy-engine", AgentResult.Status.SUCCESS, "fallback",
                Map.of("core_concept", "resilience", "analogies_found", "immune system", "solution", exactLimit)
        );
        AgentResult over = new AgentResult(
                "analogy-engine", AgentResult.Status.SUCCESS, "fallback",
                Map.of("core_concept", "resilience", "analogies_found", "immune system", "solution", overLimit)
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(atLimit)).endsWith(exactLimit).doesNotEndWith("...");
        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(over)).endsWith("b".repeat(1200) + "...");
    }

    @Test
    void summaryOrStatusRendersDirectCreationAndProjectStatisticsCounts() {
        AgentResult creation = new AgentResult(
                "test-case-generator",
                AgentResult.Status.SUCCESS,
                "fallback",
                Map.of(
                        "testCaseIds", List.of("TC-1", "TC-2"),
                        "totalCount", "total-value-881",
                        "statuses", List.of("DRAFT"),
                        "positiveCount", "positive-value-882",
                        "negativeCount", "negative-value-883",
                        "edgeCaseCount", "edge-value-884"
                )
        );
        AgentResult statistics = new AgentResult(
                "project-statistics",
                AgentResult.Status.SUCCESS,
                "fallback",
                Map.of(
                        "totalTestCases", 9,
                        "statistics", Map.of(
                                "activeTestCases", "active-value-885",
                                "draftTestCases", "draft-value-886",
                                "archivedTestCases", "archived-value-887",
                                "highPriorityTests", "high-value-888",
                                "mediumPriorityTests", "medium-value-889",
                                "lowPriorityTests", "low-value-890",
                                "positiveTests", "positive-type-891",
                                "negativeTests", "negative-type-892",
                                "securityTests", "security-type-893",
                                "automationPercentage", "94"
                        )
                )
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(creation))
                .contains("total-value-881")
                .contains("Test-case IDs: TC-1, TC-2")
                .contains("Statuses: DRAFT")
                .contains("positive-value-882")
                .contains("negative-value-883")
                .contains("edge-value-884");
        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(statistics))
                .contains("Project statistics: 9 test cases")
                .contains("active-value-885")
                .contains("draft-value-886")
                .contains("archived-value-887")
                .contains("Priority: high high-value-888, medium medium-value-889, low low-value-890")
                .contains("Types: positive positive-type-891, negative negative-type-892, security security-type-893")
                .contains("Automation: 94%");
    }

    @Test
    void summaryOrStatusUsesNestedUserFacingAnswerBeforeFallbackSummary() {
        AgentResult result = new AgentResult(
                "assistant",
                AgentResult.Status.SUCCESS,
                "fallback summary",
                Map.of("data", Map.of("answer", "nested user-facing answer"))
        );

        assertThat(AgentRuntimeResultRenderer.summaryOrStatus(result)).isEqualTo("nested user-facing answer");
    }

    @Test
    void nullAndEmptyPipelineValuesExerciseEveryUserVisibleFallback() {
        assertThat(this.<List<AgentResult>>invoke(
                "userVisibleResults", new Class<?>[]{List.class}, (Object) null
        )).isEmpty();
        assertThat(this.<List<AgentResult>>invoke(
                "userVisibleResults", new Class<?>[]{List.class}, List.of()
        )).isEmpty();
        assertThat(this.<Map<String, Object>>invoke(
                "resultDetails",
                new Class<?>[]{AgentResult.class},
                new AgentResult(null, null, null, null)
        )).isEmpty();
        assertThat(this.<String>invoke(
                "summarizeResults", new Class<?>[]{List.class}, (Object) null
        )).isNotBlank();
        assertThat(this.<String>invoke(
                "summarizeResults", new Class<?>[]{List.class}, List.of()
        )).isNotBlank();

        String multiple = invoke(
                "summarizeResults",
                new Class<?>[]{List.class},
                List.of(
                        new AgentResult(" ", AgentResult.Status.SUCCESS, "first", Map.of()),
                        new AgentResult("named", AgentResult.Status.SUCCESS, "second", Map.of())
                )
        );
        assertThat(multiple).contains("first").contains("named: second");
        assertThat(this.<String>invoke(
                "primaryDetailsText", new Class<?>[]{Map.class}, (Object) null
        )).isNull();
        assertThat(this.<String>invoke(
                "primaryDetailsText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();

        Map<Object, Object> rawData = new LinkedHashMap<>();
        rawData.put(7, "ignored-key");
        rawData.put("ignored-null", null);
        rawData.put("answer", "nested answer");
        assertThat(this.<String>invoke(
                "primaryDetailsText", new Class<?>[]{Map.class}, Map.of("data", rawData)
        )).isEqualTo("nested answer");
    }

    @Test
    void formatterFallbacksCoverEmptyOptionalMetricsAndAllDataLocations() {
        assertThat(this.<String>invoke(
                "qualityReviewText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();
        assertThat(this.<String>invoke(
                "qualityReviewText", new Class<?>[]{Map.class},
                Map.of("qualityScore", 7, "recommendations", List.of(), "details", Map.of())
        )).contains("Score: 7");
        assertThat(this.<String>invoke(
                "qualityReviewText", new Class<?>[]{Map.class},
                Map.of("data", Map.of("qualityScore", 8, "details", Map.of()))
        )).contains("Score: 8");

        assertThat(this.<String>invoke(
                "qualityGateText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();
        assertThat(this.<String>invoke(
                "qualityGateText", new Class<?>[]{Map.class},
                Map.of("decision", "GO", "overallScore", "")
        )).contains("Quality gate: GO");
        assertThat(this.<String>invoke(
                "qualityGateText", new Class<?>[]{Map.class},
                Map.of("data", Map.of("decision", "GO", "overallScore", 91))
        )).contains("Overall score: 91");

        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();
        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class},
                Map.of("coverageGaps", List.of())
        )).isNull();
        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class},
                Map.of("coverageGaps", List.of(" "))
        )).contains("Coverage gaps: 1").doesNotContain("Top gaps:");
        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class},
                Map.of("data", Map.of("coverageGaps", List.of("nested gap")))
        )).contains("Top gaps: nested gap");

        assertThat(this.<String>invoke(
                "projectStatisticsText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();
        assertThat(this.<String>invoke(
                "projectStatisticsText", new Class<?>[]{Map.class},
                Map.of("totalTestCases", "")
        )).contains("Project statistics: 0 test cases");
        assertThat(this.<String>invoke(
                "projectStatisticsText", new Class<?>[]{Map.class},
                Map.of("data", Map.of("totalTestCases", 4))
        )).contains("Project statistics: 4 test cases");

        assertThat(this.<String>invoke(
                "tmsTestCaseCreationText", new Class<?>[]{Map.class}, Map.of()
        )).isNull();
        assertThat(this.<String>invoke(
                "tmsTestCaseCreationText", new Class<?>[]{Map.class},
                Map.of("testCaseIds", List.of())
        )).isNotBlank().doesNotContain("Test-case IDs:");
        assertThat(this.<String>invoke(
                "tmsTestCaseCreationText", new Class<?>[]{Map.class},
                Map.of("testCaseIds", List.of(), "totalCount", 2)
        )).contains("2");
        assertThat(this.<String>invoke(
                "tmsTestCaseCreationText", new Class<?>[]{Map.class},
                Map.of("data", Map.of("testCaseIds", List.of("TC-NESTED")))
        )).contains("TC-NESTED");
    }

    @Test
    void scalarHelpersCoverInvalidMapsListsGapsLabelsAndNullVarargs() {
        assertThat(this.<String>invoke(
                "analogySolutionText", new Class<?>[]{Map.class},
                Map.of("analogies_found", "a", "solution", "s")
        )).isNull();
        assertThat(this.<String>invoke(
                "analogySolutionText", new Class<?>[]{Map.class},
                Map.of("core_concept", "c", "solution", "s")
        )).isNull();
        assertThat(this.<String>invoke(
                "analogySolutionText", new Class<?>[]{Map.class},
                Map.of("core_concept", "c", "analogies_found", "a")
        )).isNull();

        StringBuilder count = new StringBuilder("base");
        invoke("appendCount", new Class<?>[]{StringBuilder.class, String.class, Object.class},
                count, "Label", " ");
        assertThat(count).hasToString("base");

        Map<Object, Object> rawMap = new LinkedHashMap<>();
        rawMap.put(1, "ignored-key");
        rawMap.put("ignored-null", null);
        rawMap.put("kept", "value");
        assertThat(this.<Map<String, Object>>invoke(
                "mapValue", new Class<?>[]{Object.class}, rawMap
        )).containsOnly(Map.entry("kept", "value"));
        assertThat(this.<Map<String, Object>>invoke(
                "mapValue", new Class<?>[]{Object.class}, "not-a-map"
        )).isNull();
        assertThat(this.<List<?>>invoke(
                "listValue", new Class<?>[]{Object.class}, "not-a-list"
        )).isEmpty();

        assertThat(this.<String>invoke(
                "coverageGapSummary", new Class<?>[]{Object.class}, " "
        )).isEmpty();
        assertThat(this.<String>invoke(
                "coverageGapSummary", new Class<?>[]{Object.class}, Map.of("entity", "checkout")
        )).isEqualTo("checkout");
        assertThat(this.<String>invoke(
                "coverageGapSummary", new Class<?>[]{Object.class}, Map.of("title", "missing tests")
        )).isEqualTo("missing tests");
        assertThat(this.<Object>invoke(
                "value", new Class<?>[]{Map.class, String.class}, null, "key"
        )).isNull();
        assertThat(this.<String>invoke(
                "labeledPart", new Class<?>[]{String.class, Object.class}, "label", " "
        )).isEmpty();
        assertThat(this.<List<String>>invoke(
                "stringList", new Class<?>[]{Object.class}, "not-a-list"
        )).isEmpty();
        assertThat(this.<String>invoke(
                "firstText", new Class<?>[]{Object[].class}, (Object) null
        )).isEmpty();
        assertThat(this.<String>invoke(
                "firstText", new Class<?>[]{Object[].class}, (Object) new Object[]{" ", "chosen"}
        )).isEqualTo("chosen");
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeResultRenderer.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    void remainingCompoundGuardsCoverNonNullEmptyAndPartialNestedData() {
        Map<String, Object> reviewWithoutScore = Map.of("data", Map.of("results", Map.of(
                "review", Map.of("skillResult", Map.of("data", Map.of("other", "value"))))));
        assertThat(this.<String>invoke(
                "qualityReviewText", new Class<?>[]{Map.class}, reviewWithoutScore
        )).isNull();
        assertThat(this.<String>invoke(
                "qualityReviewText", new Class<?>[]{Map.class},
                Map.of("qualityScore", 5, "details", Map.of("issuesCount", 1))
        )).contains("1");

        Map<String, Object> gateWithoutDecision = Map.of("data", Map.of("results", Map.of(
                "quality-gate", Map.of("skillResult", Map.of("data", Map.of("other", "value"))))));
        assertThat(this.<String>invoke(
                "qualityGateText", new Class<?>[]{Map.class}, gateWithoutDecision
        )).isNull();
        assertThat(this.<Map<String, Object>>invoke(
                "qualityGateData", new Class<?>[]{Map.class}, Map.of("decision", "GO")
        )).isNull();
        assertThat(this.<Map<String, Object>>invoke(
                "qualityGateData", new Class<?>[]{Map.class}, Map.of("data", Map.of("decision", "GO"))
        )).isNull();
        assertThat(this.<Map<String, Object>>invoke(
                "qualityGateData", new Class<?>[]{Map.class}, Map.of("data", Map.of("overallScore", 9))
        )).isNull();

        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class}, Map.of("moduleCoverage", Map.of())
        )).isNull();
        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class},
                Map.of("coverageGaps", List.of(), "requirementCoverage", Map.of())
        )).isNull();
        assertThat(this.<String>invoke(
                "coverageAnalysisText", new Class<?>[]{Map.class},
                Map.of("coverageGaps", List.of("gap"), "requirementCoverage", Map.of(
                        "covered", Map.of("isCovered", true), "invalid", "not-a-map"))
        )).contains("Requirements: 2").doesNotContain("uncovered:");
        assertThat(this.<Map<String, Object>>invoke(
                "coverageAnalysisData", new Class<?>[]{Map.class}, Map.of("data", Map.of("other", "value"))
        )).isNull();
        assertThat(this.<Map<String, Object>>invoke(
                "coverageAnalysisData", new Class<?>[]{Map.class},
                Map.of("data", Map.of("moduleCoverage", Map.of("api", Map.of())))
        )).containsKey("moduleCoverage");

        Map<String, Object> statsWithoutTotal = Map.of("data", Map.of("results", Map.of(
                "test-statistics", Map.of("skillResult", Map.of("data", Map.of("other", "value"))))));
        assertThat(this.<String>invoke(
                "projectStatisticsText", new Class<?>[]{Map.class}, statsWithoutTotal
        )).isNull();

        Map<String, Object> creationWithoutIds = Map.of("results", Map.of(
                "test-case-generation", Map.of("skillResult", Map.of("data", Map.of("other", "value"))),
                "test-case-draft", Map.of("skillResult", Map.of("data", Map.of("other", "value")))));
        assertThat(this.<String>invoke(
                "tmsTestCaseCreationText", new Class<?>[]{Map.class}, creationWithoutIds
        )).isNull();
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
