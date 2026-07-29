package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushContentFingerprintsTest {

    @Test
    void contentHashIsCanonicalForNfcButSeparatesTitleAndDescription() {
        String composed = PushContentFingerprints.normalizedContentHash(
                new NormalizedContent("Café", "Body")
        );
        String decomposed = PushContentFingerprints.normalizedContentHash(
                new NormalizedContent("Cafe\u0301", "Body")
        );
        String differentBoundary = PushContentFingerprints.normalizedContentHash(
                new NormalizedContent("CaféBody", "")
        );

        assertThat(composed).isEqualTo(decomposed);
        assertThat(differentBoundary).isNotEqualTo(composed);
        assertThat(composed).matches("[0-9a-f]{64}");
    }

    @Test
    void cacheKeyIsOrderIndependentAndPartitionedByProjectConfigAndVersions() {
        UUID project = UUID.randomUUID();
        String content = "a".repeat(64);
        String config = "b".repeat(64);
        Map<String, String> firstOrder = new LinkedHashMap<>();
        firstOrder.put("MODEL_FINGERPRINT", "model-v1");
        firstOrder.put("PROMPT_VERSION", "prompt-v1");
        Map<String, String> secondOrder = new LinkedHashMap<>();
        secondOrder.put("PROMPT_VERSION", "prompt-v1");
        secondOrder.put("MODEL_FINGERPRINT", "model-v1");

        String key = PushContentFingerprints.evaluationCacheKey(
                project,
                content,
                config,
                "CLAIM_EXTRACT",
                firstOrder
        );

        assertThat(PushContentFingerprints.evaluationCacheKey(
                project,
                content,
                config,
                "CLAIM_EXTRACT",
                secondOrder
        )).isEqualTo(key);
        assertThat(PushContentFingerprints.evaluationCacheKey(
                UUID.randomUUID(),
                content,
                config,
                "CLAIM_EXTRACT",
                secondOrder
        )).isNotEqualTo(key);
        assertThat(PushContentFingerprints.evaluationCacheKey(
                project,
                content,
                "c".repeat(64),
                "CLAIM_EXTRACT",
                secondOrder
        )).isNotEqualTo(key);
        assertThat(PushContentFingerprints.evaluationCacheKey(
                project,
                content,
                config,
                "CLAIM_EXTRACT",
                Map.of("MODEL_FINGERPRINT", "model-v2")
        )).isNotEqualTo(key);
        assertThat(key).matches("[0-9a-f]{64}");
    }
}
