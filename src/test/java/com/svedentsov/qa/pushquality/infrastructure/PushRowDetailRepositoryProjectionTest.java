package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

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
}
