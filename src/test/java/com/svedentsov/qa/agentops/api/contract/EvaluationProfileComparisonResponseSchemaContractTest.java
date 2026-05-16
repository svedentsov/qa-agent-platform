package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationProfileComparisonResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvaluationProfileComparisonResponseSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldExposeProfileComparisonShapeWithoutImportExportFields() {
        UUID modelId = UUID.fromString("93000000-0000-0000-0000-000000000001");
        UUID versionId = UUID.fromString("93000000-0000-0000-0000-000000000002");
        UUID runId = UUID.fromString("94000000-0000-0000-0000-000000000001");

        EvaluationProfileComparisonResponse response = EvaluationProfileComparisonResponse.builder()
                .generatedAt(OffsetDateTime.parse("2026-05-14T09:00:00Z"))
                .baselineModelVersionId(versionId)
                .environment("prod")
                .differencesOnly(true)
                .profiles(List.of(EvaluationProfileComparisonResponse.ProfileCardDto.builder()
                        .modelId(modelId)
                        .modelVersionId(versionId)
                        .profileCode("security-agent")
                        .name("Агент безопасности")
                        .domainCode("security")
                        .version("2.4.0")
                        .baseline(true)
                        .selected(true)
                        .supportedAgentTypes(List.of("sast"))
                        .badges(List.of(EvaluationProfileComparisonResponse.BadgeDto.builder()
                                .label("База")
                                .tone("info")
                                .build()))
                        .build()))
                .sections(List.of(EvaluationProfileComparisonResponse.SectionDto.builder()
                        .code("metric_weights")
                        .title("Метрики и веса")
                        .rows(List.of(EvaluationProfileComparisonResponse.ComparisonRowDto.builder()
                                .code("metric.weight.policy_compliance")
                                .label("Соблюдение политик")
                                .different(true)
                                .important(true)
                                .cells(List.of(EvaluationProfileComparisonResponse.CellDto.builder()
                                        .modelVersionId(versionId)
                                        .displayValue("45%")
                                        .numericValue(BigDecimal.valueOf(45))
                                        .deltaDisplayValue("+5 pp")
                                        .deltaDirection("positive")
                                        .severity("positive")
                                        .badges(List.of())
                                        .build()))
                                .build()))
                        .build()))
                .keyDifferences(List.of(EvaluationProfileComparisonResponse.KeyDifferenceDto.builder()
                        .code("safety_stricter")
                        .title("Более строгая безопасность")
                        .tone("positive")
                        .modelVersionId(versionId)
                        .metricCodes(List.of("policy_compliance"))
                        .build()))
                .runExample(EvaluationProfileComparisonResponse.RunExampleDto.builder()
                        .runId(runId)
                        .agentName("Агент-аналитик безопасности")
                        .detailsUrl("/agentops/run-inspector?runId=" + runId)
                        .tags(List.of("high-risk"))
                        .build())
                .scores(List.of(EvaluationProfileComparisonResponse.ProfileScoreDto.builder()
                        .modelVersionId(versionId)
                        .totalScore(BigDecimal.valueOf(91.2))
                        .verdict("pass")
                        .verdictLabel("Одобрено")
                        .statusTone("positive")
                        .chips(List.of(EvaluationProfileComparisonResponse.ScoreChipDto.builder()
                                .code("safety")
                                .label("Безопасность")
                                .value(BigDecimal.valueOf(94))
                                .displayValue("94")
                                .tone("positive")
                                .build()))
                        .hardGates(List.of())
                        .keyMetricDeltas(List.of())
                        .build()))
                .recommendation(EvaluationProfileComparisonResponse.RecommendedProfileDto.builder()
                        .modelVersionId(versionId)
                        .title("Рекомендуемый профиль: Агент безопасности")
                        .supportingMetricCodes(List.of("policy_compliance"))
                        .build())
                .warnings(List.of())
                .build();

        JsonNode json = objectMapper.valueToTree(response);

        assertTrue(json.get("profiles").get(0).hasNonNull("profileCode"));
        assertTrue(json.get("sections").get(0).get("rows").get(0).get("cells").get(0).hasNonNull("deltaDirection"));
        assertTrue(json.get("keyDifferences").get(0).get("metricCodes").isArray());
        assertTrue(json.get("runExample").hasNonNull("detailsUrl"));
        assertTrue(json.get("scores").get(0).get("chips").isArray());
        assertTrue(json.get("recommendation").hasNonNull("modelVersionId"));
        assertFalse(json.has("export"));
        assertFalse(json.has("import"));
        assertFalse(json.has("imports"));
    }
}
