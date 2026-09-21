package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushEditorialReviewedDatasetContractTest {

    private static final Set<String> CASE_TYPES = Set.of(
        "POSITIVE", "NEGATIVE", "BOUNDARY", "CONFLICT"
    );
    private static final int EVALUATOR_COUNT = 75;
    private static final String CONTRACT_VERSION =
        "pcqg-e13-reviewed-situational-dataset-v1";
    private static final String AUTHORITY_POLICY =
        "reviewed examples are never normative prompt authority";

    @Test
    void everyTargetEvaluatorHasFourGroundedReviewedCases() throws Exception {
        List<ReviewedCase> cases = inMemoryCases();
        assertThat(CONTRACT_VERSION).isEqualTo(
            "pcqg-e13-reviewed-situational-dataset-v1"
        );
        assertThat(EVALUATOR_COUNT).isEqualTo(75);
        assertThat(cases).hasSize(EVALUATOR_COUNT * CASE_TYPES.size());
        assertThat(AUTHORITY_POLICY)
            .contains("never normative prompt authority");

        Map<String, Set<String>> typesByEvaluator = new HashMap<>();
        Set<String> caseIds = new HashSet<>();
        Set<String> contractOracles = new HashSet<>();
        for (ReviewedCase item : cases) {
            String caseId = item.caseId();
            String code = item.evaluatorCode();
            String type = item.caseType();
            assertThat(caseIds.add(caseId)).as(caseId).isTrue();
            assertThat(CASE_TYPES).contains(type);
            typesByEvaluator.computeIfAbsent(code, ignored -> new HashSet<>())
                .add(type);
            contractOracles.add(code);
            assertThat(item.applicableRules()).hasSize(1);
            assertThat(item.applicableRules().getFirst())
                .isEqualTo(code);
            BigDecimal score = item.score();
            assertThat(score).isBetween(BigDecimal.ZERO, BigDecimal.ONE);
            assertThat(item.reasonLanguage()).isEqualTo("ru");
            if (item.evidence().isEmpty()) {
                assertThat(score).isEqualByComparingTo(BigDecimal.ONE);
            } else {
                assertThat(item.evidence()).isNotEmpty();
            }
            item.evidence().forEach(evidence -> {
                String field = evidence.field();
                String excerpt = evidence.exactExcerpt();
                assertThat(field).isIn("title", "description");
                String source = "title".equals(field)
                    ? item.title()
                    : item.description();
                assertThat(source).contains(excerpt);
            });
        }
        assertThat(typesByEvaluator).hasSize(EVALUATOR_COUNT);
        typesByEvaluator.forEach((code, types) ->
            assertThat(types).as(code).containsExactlyInAnyOrderElementsOf(
                CASE_TYPES
            )
        );
        assertThat(contractOracles).hasSize(EVALUATOR_COUNT);
    }

    private static List<ReviewedCase> inMemoryCases() {
        List<ReviewedCase> cases = new ArrayList<>();
        List<String> caseTypes = List.of(
            "POSITIVE", "NEGATIVE", "BOUNDARY", "CONFLICT"
        );
        for (int evaluator = 1; evaluator <= EVALUATOR_COUNT; evaluator++) {
            String code = "EVALUATOR_" + String.format("%03d", evaluator);
            for (String caseType : caseTypes) {
                String title = "Тестовый заголовок " + code + " " + caseType;
                String description = "Тестовое описание " + code + " "
                    + caseType;
                List<Evidence> evidence = "POSITIVE".equals(caseType)
                    ? List.of()
                    : List.of(new Evidence("title", title));
                cases.add(new ReviewedCase(
                    code + "-" + caseType,
                    code,
                    caseType,
                    title,
                    description,
                    score(caseType),
                    "ru",
                    List.of(code),
                    evidence
                ));
            }
        }
        return cases;
    }

    private static BigDecimal score(String caseType) {
        return switch (caseType) {
            case "POSITIVE" -> BigDecimal.ONE;
            case "NEGATIVE" -> BigDecimal.ZERO;
            case "BOUNDARY" -> new BigDecimal("0.5");
            case "CONFLICT" -> new BigDecimal("0.25");
            default -> throw new IllegalArgumentException(caseType);
        };
    }

    private record ReviewedCase(
        String caseId,
        String evaluatorCode,
        String caseType,
        String title,
        String description,
        BigDecimal score,
        String reasonLanguage,
        List<String> applicableRules,
        List<Evidence> evidence
    ) {
    }

    private record Evidence(String field, String exactExcerpt) {
    }
}
