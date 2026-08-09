package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushRowDetailRepositoryProjectionTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Test
    void usesTheAuthoritativeSourceRowSemanticClusterProjection() throws Exception {
        JsonNode evaluationMetrics = OBJECT_MAPPER.readTree("""
                {
                  "exactContentGroupSize": 2,
                  "semanticClusterId": "stale-cluster",
                  "semanticClusterSize": 99,
                  "semanticNearDuplicate": false
                }
                """);
        JsonNode sourceRowMetrics = OBJECT_MAPPER.readTree("""
                {
                  "semanticClusterId":
                    "082ac7b3-8e5f-86f0-9e15-363addd863d7",
                  "semanticClusterSize": 3,
                  "semanticUniqueContentCount": 2,
                  "semanticNearDuplicate": true,
                  "semanticClusterAnalysisVersion":
                    "push-semantic-clustering-v1"
                }
                """);

        JsonNode merged =
                PostgresPushRowDetailRepository.mergeDisplayMetrics(
                        evaluationMetrics,
                        sourceRowMetrics
                );

        assertThat(merged.path("exactContentGroupSize").asInt()).isEqualTo(2);
        assertThat(merged.path("semanticClusterId").asText())
                .isEqualTo("082ac7b3-8e5f-86f0-9e15-363addd863d7");
        assertThat(merged.path("semanticClusterSize").asInt()).isEqualTo(3);
        assertThat(merged.path("semanticNearDuplicate").asBoolean()).isTrue();
    }

    @Test
    void clearsStaleSemanticProjectionAfterRetention() throws Exception {
        JsonNode evaluationMetrics = OBJECT_MAPPER.readTree("""
                {
                  "exactContentGroupSize": 2,
                  "semanticClusterId": "stale-cluster",
                  "semanticClusterSize": 3,
                  "semanticNearDuplicate": true
                }
                """);

        JsonNode merged =
                PostgresPushRowDetailRepository.mergeDisplayMetrics(
                        evaluationMetrics,
                        OBJECT_MAPPER.createObjectNode()
                );

        assertThat(merged.path("exactContentGroupSize").asInt()).isEqualTo(2);
        assertThat(merged.has("semanticClusterId")).isFalse();
        assertThat(merged.has("semanticClusterSize")).isFalse();
        assertThat(merged.has("semanticNearDuplicate")).isFalse();
    }

    @Test
    void resolvesExactEvaluatorIdentityFromStoredExecutionMetadata()
            throws Exception {
        String contentHash = "7".repeat(64);
        JsonNode references = OBJECT_MAPPER.readTree("""
                [{
                  "itemRef":
                    "evaluator:7777777777777777:tov_title_length",
                  "contentHash": "%s",
                  "candidateRef": null
                }]
                """.formatted(contentHash));
        JsonNode snapshot = OBJECT_MAPPER.readTree("""
                {
                  "profileRuntime": {
                    "evaluatorPublication": {
                      "bindings": [{
                        "taskType": "CONFIGURABLE_EVALUATOR_EXECUTE",
                        "evaluatorCode": "TOV_TITLE_LENGTH",
                        "evaluatorVersionId":
                          "8637d5fa-6bcd-4be5-9084-1295c515ff84",
                        "evaluatorVersion": 2,
                        "promptVersion":
                          "evaluator-version:8637d5fa-6bcd-4be5-9084-1295c515ff84:2"
                      }]
                    }
                  },
                  "rawRequest": {
                    "ruleCode": "MUST_NOT_BE_CONSULTED"
                  }
                }
                """);

        var metadata = PostgresPushRowDetailRepository
                .stageEvaluatorMetadata(
                        "CONFIGURABLE_EVALUATOR_EXECUTE",
                        references,
                        snapshot
                );

        assertThat(metadata.itemRef()).isEqualTo(
                "evaluator:7777777777777777:tov_title_length"
        );
        assertThat(metadata.evaluatorCode()).isEqualTo("TOV_TITLE_LENGTH");
        assertThat(metadata.evaluatorVersionId()).isEqualTo(UUID.fromString(
                "8637d5fa-6bcd-4be5-9084-1295c515ff84"
        ));
        assertThat(metadata.evaluatorVersion()).isEqualTo(2);
        assertThat(metadata.evaluatorPromptVersion()).isEqualTo(
                "evaluator-version:8637d5fa-6bcd-4be5-9084-1295c515ff84:2"
        );
    }

    @Test
    void doesNotGuessEvaluatorCodeFromAnUnmatchedItemReference()
            throws Exception {
        JsonNode references = OBJECT_MAPPER.readTree("""
                [{
                  "itemRef": "evaluator:0000000000000000:tov_forged",
                  "contentHash":
                    "7777777777777777777777777777777777777777777777777777777777777777",
                  "candidateRef": null
                }]
                """);
        JsonNode snapshot = OBJECT_MAPPER.readTree("""
                {
                  "profileRuntime": {
                    "evaluatorPublication": {
                      "bindings": []
                    }
                  }
                }
                """);

        var metadata = PostgresPushRowDetailRepository
                .stageEvaluatorMetadata(
                        "CONFIGURABLE_EVALUATOR_EXECUTE",
                        references,
                        snapshot
                );

        assertThat(metadata.itemRef()).isEqualTo(
                "evaluator:0000000000000000:tov_forged"
        );
        assertThat(metadata.evaluatorCode()).isNull();
        assertThat(metadata.evaluatorVersionId()).isNull();
        assertThat(metadata.evaluatorVersion()).isNull();
        assertThat(metadata.evaluatorPromptVersion()).isNull();
    }
}
