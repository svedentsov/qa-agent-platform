package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticClusteringProfileResolverTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CONFIG_FINGERPRINT = "c".repeat(64);
    private static final String INPUT_FINGERPRINT = "f".repeat(64);
    private static final String EMBEDDING_DIGEST = "d".repeat(64);
    private static final String CALIBRATION_DIGEST = "e".repeat(64);

    private final PushSemanticClusteringProfileResolver resolver =
            new PushSemanticClusteringProfileResolver();

    @Test
    void missingOrDisabledProfileDoesNotEnableClustering() {
        assertThat(resolve(null)).isEmpty();

        ObjectNode disabled = JSON.createObjectNode()
                .put("enabled", false);

        assertThat(resolve(disabled)).isEmpty();
    }

    @Test
    void resolvesCompletePinnedCanonicalProfile() {
        RuntimeProfile profile = resolve(validProfile()).orElseThrow();

        assertThat(profile.profileVersion())
                .isEqualTo("push-semantic-clustering-v1");
        assertThat(profile.analyzerProfile().algorithmVersion())
                .isEqualTo(ANALYSIS_VERSION);
        assertThat(profile.analyzerProfile().candidateIndexVersion())
                .isEqualTo("pgvector-hnsw-cosine-v1");
        assertThat(profile.analyzerProfile().embeddingVersion())
                .isEqualTo("mxbai-embed-large:1.0.0");
        assertThat(profile.analyzerProfile().thresholdVersion())
                .isEqualTo("push-near-duplicate-ru-v1");
        assertThat(profile.analyzerProfile().cosineThreshold())
                .isEqualTo(0.82);
        assertThat(profile.analyzerProfile().maxCandidatesPerContent())
                .isEqualTo(32);
        assertThat(profile.embeddingModelDigest())
                .isEqualTo(EMBEDDING_DIGEST);
        assertThat(profile.normalizationVersion())
                .isEqualTo("l2-normalization-v1");
        assertThat(profile.calibrationManifestDigest())
                .isEqualTo(CALIBRATION_DIGEST);
        assertThat(profile.dimensions()).isEqualTo(1_024);
        assertThat(profile.embeddingBatchSize()).isEqualTo(64);
        assertThat(profile.candidatePageSize()).isEqualTo(2_048);
        resolver.validateCanonicalAlgorithm(profile);
    }

    @Test
    void missingPinnedFieldOrInvalidDigestFailsClosed() {
        ObjectNode missingDigest = validProfile();
        missingDigest.remove("embeddingModelDigest");

        assertThatThrownBy(() -> resolve(missingDigest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "semantic clustering embeddingModelDigest is required"
                );

        ObjectNode invalidDigest = validProfile()
                .put("calibrationManifestDigest", "not-a-digest");

        assertThatThrownBy(() -> resolve(invalidDigest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be a lowercase SHA-256 hash");
    }

    @Test
    void unknownAlgorithmFailsClosed() {
        ObjectNode unknown = validProfile()
                .put("algorithmVersion", "semantic-cluster-unknown-v9");

        assertThatThrownBy(() -> resolve(unknown))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unsupported semantic cluster algorithm");
    }

    @Test
    void thresholdCandidateAndRuntimeBoundsFailClosed() {
        assertThatThrownBy(() -> resolve(
                validProfile().put("cosineThreshold", 0.49)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cosineThreshold");
        assertThatThrownBy(() -> resolve(
                validProfile().put("maxCandidatesPerContent", 129)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxCandidatesPerContent");
        assertThatThrownBy(() -> resolve(
                validProfile().put("dimensions", 768)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1024 embedding dimensions");
        assertThatThrownBy(() -> resolve(
                validProfile().put("embeddingBatchSize", 257)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("embeddingBatchSize is out of bounds");
        assertThatThrownBy(() -> resolve(
                validProfile().put("candidatePageSize", 4_097)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("candidatePageSize is out of bounds");
    }

    private Optional<RuntimeProfile> resolve(ObjectNode configuration) {
        ObjectNode thresholds = JSON.createObjectNode();
        if (configuration != null) {
            thresholds.set("semanticClustering", configuration);
        }
        return resolver.resolve(new ProfileDocument(
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("20000000-0000-0000-0000-000000000002"),
                CONFIG_FINGERPRINT,
                INPUT_FINGERPRINT,
                3,
                thresholds,
                Instant.parse("2026-08-06T00:00:00Z")
        ));
    }

    private static ObjectNode validProfile() {
        return JSON.createObjectNode()
                .put("enabled", true)
                .put(
                        "profileVersion",
                        "push-semantic-clustering-v1"
                )
                .put("algorithmVersion", ANALYSIS_VERSION)
                .put(
                        "candidateIndexVersion",
                        "pgvector-hnsw-cosine-v1"
                )
                .put(
                        "embeddingVersion",
                        "mxbai-embed-large:1.0.0"
                )
                .put(
                        "thresholdVersion",
                        "push-near-duplicate-ru-v1"
                )
                .put("cosineThreshold", 0.82)
                .put("maxCandidatesPerContent", 32)
                .put("embeddingModelDigest", EMBEDDING_DIGEST)
                .put(
                        "normalizationVersion",
                        "l2-normalization-v1"
                )
                .put(
                        "calibrationManifestDigest",
                        CALIBRATION_DIGEST
                )
                .put("dimensions", 1_024)
                .put("embeddingBatchSize", 64)
                .put("candidatePageSize", 2_048);
    }
}
