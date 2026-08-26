package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushEditorialReviewedDatasetContractTest {

    private static final Path DATASET = Path.of(
        "docs/plans/push-content-quality-gate/51j-reviewed-situational-dataset.json"
    );
    private static final Set<String> CASE_TYPES = Set.of(
        "POSITIVE", "NEGATIVE", "BOUNDARY", "CONFLICT"
    );
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void everyTargetEvaluatorHasFourGroundedReviewedCases() throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(DATASET));
        assertThat(root.path("contractVersion").textValue()).isEqualTo(
            "pcqg-e13-reviewed-situational-dataset-v1"
        );
        assertThat(root.path("evaluatorCount").intValue()).isEqualTo(75);
        assertThat(root.path("caseCount").intValue()).isEqualTo(300);
        assertThat(root.path("authorityPolicy").textValue())
            .contains("never normative prompt authority");

        Map<String, Set<String>> typesByEvaluator = new HashMap<>();
        Set<String> caseIds = new HashSet<>();
        for (JsonNode item : root.path("cases")) {
            String caseId = item.path("caseId").textValue();
            String code = item.path("evaluatorCode").textValue();
            String type = item.path("caseType").textValue();
            assertThat(caseIds.add(caseId)).as(caseId).isTrue();
            assertThat(CASE_TYPES).contains(type);
            typesByEvaluator.computeIfAbsent(code, ignored -> new HashSet<>())
                .add(type);
            assertThat(item.path("applicableRules")).hasSize(1);
            assertThat(item.path("applicableRules").get(0).textValue())
                .isEqualTo(code);
            BigDecimal score = item.path("oracle").path("score")
                .decimalValue();
            assertThat(score).isBetween(BigDecimal.ZERO, BigDecimal.ONE);
            assertThat(item.path("oracle").path("reasonLanguage").textValue())
                .isEqualTo("ru");
            if (item.path("oracle").path("evidence").isEmpty()) {
                assertThat(score).isEqualByComparingTo(BigDecimal.ONE);
            } else {
                assertThat(item.path("oracle").path("evidence")).isNotEmpty();
            }
            item.path("oracle").path("evidence").forEach(evidence -> {
                String field = evidence.path("field").textValue();
                String excerpt = evidence.path("exactExcerpt").textValue();
                assertThat(field).isIn("title", "description");
                assertThat(item.path(field).textValue()).contains(excerpt);
            });
        }
        assertThat(typesByEvaluator).hasSize(75);
        typesByEvaluator.forEach((code, types) ->
            assertThat(types).as(code).containsExactlyInAnyOrderElementsOf(
                CASE_TYPES
            )
        );
        assertThat(root.path("contractOracles")).hasSize(75);
    }
}
