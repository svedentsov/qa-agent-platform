package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorConfigurationFingerprintTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void normalizesNumbersAcrossDatabaseScaleRoundTrips() {
        assertThat(digest(Map.of("option", new java.math.BigDecimal("0.2000"))))
            .isEqualTo(digest(Map.of("option", new java.math.BigDecimal("0.2"))));
        assertThat(digest(Map.of("score", new java.math.BigDecimal("1.0"))))
            .isEqualTo(digest(Map.of("score", 1)));
    }

    @Test
    void sortsObjectKeysRecursivelyAndOnlyUnorderedOutcomeArrays() {
        var first = new LinkedHashMap<String, Object>();
        first.put("runtime", Map.of("output", Map.of("allowedOutcomes", List.of("B", "A"))));
        first.put("fingerprintVersion", "v1");
        var reordered = new LinkedHashMap<String, Object>();
        reordered.put("fingerprintVersion", "v1");
        reordered.put("runtime", Map.of("output", Map.of("allowedOutcomes", List.of("A", "B"))));
        assertThat(digest(first)).isEqualTo(digest(reordered));
    }

    @Test
    void preservesSemanticInputAndConditionOrder() {
        assertThat(digest(Map.of("inputs", List.of("title", "description"))))
            .isNotEqualTo(digest(Map.of("inputs", List.of("description", "title"))));
        assertThat(digest(Map.of("conditions", List.of("present", "matched"))))
            .isNotEqualTo(digest(Map.of("conditions", List.of("matched", "present"))));
    }

    @Test
    void bindsNamesVersionAndRuntimeContractDigests() {
        assertThat(digest(Map.of("a", "b"))).isNotEqualTo(digest(Map.of("b", "a")));
        assertThat(digest(Map.of("fingerprintVersion", "v1"))).isNotEqualTo(digest(Map.of("fingerprintVersion", "v2")));
        for (String key : List.of("envelopeVersion", "inputResolutionVersion", "batchSanitizerVersion",
            "evidenceCanonicalizerVersion", "baseOutputSchemaDigest", "securityPolicyDigest")) {
            assertThat(digest(Map.of("runtimeContracts", Map.of(key, "v1"))))
                .isNotEqualTo(digest(Map.of("runtimeContracts", Map.of(key, "v2"))));
        }
    }

    private String digest(Map<String, Object> fields) {
        return PushEvaluatorConfigurationFingerprint.digest(mapper, fields);
    }
}
