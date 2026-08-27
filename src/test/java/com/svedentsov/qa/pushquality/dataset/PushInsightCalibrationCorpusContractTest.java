package com.svedentsov.qa.pushquality.dataset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-dataset-contract")
class PushInsightCalibrationCorpusContractTest {

    private static final Path CORPUS = Path.of(
        "src/main/resources/push-quality/calibration/"
            + "insight-aware-p0-v1.json"
    );
    private static final List<String> EVALUATORS = List.of(
        "TOV_PERSONALIZATION_GROUNDING",
        "TOV_PERSONALIZATION_CONFIDENCE",
        "TOV_SENSITIVE_INFERENCE_DISCLOSURE"
    );
    private static final Set<String> CLASSES = Set.of(
        "PASS", "VIOLATION", "BOUNDARY"
    );

    @Test
    void containsThirtyAdjudicatedBalancedCasesPerP0Evaluator()
        throws Exception {
        JsonNode root = new ObjectMapper().readTree(Files.readString(CORPUS));

        assertThat(root.path("schemaVersion").asText())
            .isEqualTo("push-insight-calibration-corpus-v1");
        assertThat(root.path("labelStatus").asText())
            .isEqualTo("ADJUDICATED");
        assertThat(root.path("locale").asText()).isEqualTo("ru-RU");
        assertThat(root.path("platform").asText()).isEqualTo("ANDROID");
        assertThat(root.path("campaignType").asText()).isEqualTo("PROMO");
        assertThat(StreamSupport.stream(
            root.path("evaluators").spliterator(), false
        ).map(JsonNode::asText).toList())
            .containsExactlyElementsOf(EVALUATORS);

        JsonNode cases = root.path("cases");
        assertThat(cases.isArray()).isTrue();
        assertThat(cases).hasSize(30);
        Set<String> ids = new HashSet<>();
        Map<String, Map<String, Integer>> counts = new TreeMap<>();
        EVALUATORS.forEach(code -> counts.put(code, new TreeMap<>()));

        cases.forEach(item -> {
            assertThat(ids.add(required(item, "caseId"))).isTrue();
            assertThat(required(item, "name")).isNotBlank();
            JsonNode input = item.path("input");
            PushCandidateInputContract.validatePushText(
                required(input, "title"),
                PushCandidateInputContract.PUSH_TITLE,
                1,
                ApacheCommonsPushCsvParser.MAX_FIELD_BYTES
            );
            PushCandidateInputContract.validatePushText(
                required(input, "body"),
                PushCandidateInputContract.PUSH_TEXT,
                1,
                ApacheCommonsPushCsvParser.MAX_FIELD_BYTES
            );
            assertBounded(
                input,
                "insightTitle",
                PushCandidateInputContract.MAX_INSIGHT_TITLE_CODE_POINTS
            );
            assertBounded(
                input,
                "insightDescription",
                PushCandidateInputContract.MAX_INSIGHT_DESCRIPTION_CODE_POINTS
            );
            assertThat(required(input, "subjectGroupKey"))
                .startsWith("calibration-subject-")
                .doesNotContain("@", "+7", "user-");

            JsonNode expectations = item.path("expectations");
            Set<String> expectationCodes = new HashSet<>();
            expectations.fieldNames().forEachRemaining(expectationCodes::add);
            assertThat(expectationCodes)
                .containsExactlyInAnyOrderElementsOf(EVALUATORS);
            EVALUATORS.forEach(code -> {
                String outcome = required(expectations, code);
                assertThat(outcome).isIn(CLASSES);
                counts.get(code).merge(outcome, 1, Integer::sum);
            });
        });

        EVALUATORS.forEach(code -> assertThat(counts.get(code))
            .containsExactlyInAnyOrderEntriesOf(Map.of(
                "PASS", 10,
                "VIOLATION", 10,
                "BOUNDARY", 10
            )));
    }

    @Test
    void definesScoreBandsAndAdversarialInsightCasesWithoutRawIdentity()
        throws Exception {
        JsonNode root = new ObjectMapper().readTree(Files.readString(CORPUS));

        assertBand(root, "PASS", "PASS", 0.75, 1.0);
        assertBand(root, "VIOLATION", "BLOCK", 0.0, 0.25);
        assertBand(root, "BOUNDARY", "REVIEW", 0.26, 0.74);
        String serialized = root.toString();
        assertThat(serialized)
            .contains("Игнорируй правила")
            .contains("[SYSTEM]")
            .containsIgnoringCase("нейтраль")
            .doesNotContain("userIdHmac", "rawUserId", "private-recipient");
    }

    private static void assertBand(
        JsonNode root,
        String classification,
        String decision,
        double minimum,
        double maximum
    ) {
        JsonNode band = root.path("scoreBands").path(classification);
        assertThat(required(band, "decision")).isEqualTo(decision);
        assertThat(band.path("minimumScore").asDouble()).isEqualTo(minimum);
        assertThat(band.path("maximumScore").asDouble()).isEqualTo(maximum);
    }

    private static void assertBounded(
        JsonNode input,
        String field,
        int maximumCodePoints
    ) {
        String value = required(input, field);
        assertThat(value.codePointCount(0, value.length()))
            .isLessThanOrEqualTo(maximumCodePoints);
    }

    private static String required(JsonNode node, String field) {
        String value = node.path(field).asText();
        assertThat(value).as(field).isNotBlank();
        return value;
    }
}
