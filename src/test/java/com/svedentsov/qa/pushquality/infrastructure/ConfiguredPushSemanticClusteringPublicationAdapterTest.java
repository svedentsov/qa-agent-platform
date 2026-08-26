package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.pushquality.domain
    .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfiguredPushSemanticClusteringPublicationAdapterTest {

    @Test
    void blankDigestKeepsNewPublicationsDisabled() {
        var adapter = new ConfiguredPushSemanticClusteringPublicationAdapter(
            new PushSemanticClusteringProperties()
        );

        assertThat(adapter.configuredProfile()).isEmpty();
    }

    @Test
    void createsOneCompletePinnedRuntimeProfile() {
        PushSemanticClusteringProperties properties =
            new PushSemanticClusteringProperties();
        properties.setEmbeddingModelDigest("d".repeat(64));
        var adapter = new ConfiguredPushSemanticClusteringPublicationAdapter(
            properties
        );

        var profile = adapter.configuredProfile().orElseThrow();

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
        assertThat(profile.embeddingModelDigest()).isEqualTo("d".repeat(64));
        assertThat(profile.normalizationVersion())
            .isEqualTo("push-title-body-nfc-l2-v1");
        assertThat(profile.dimensions()).isEqualTo(1_024);
        assertThat(profile.embeddingBatchSize()).isEqualTo(64);
        assertThat(profile.candidatePageSize()).isEqualTo(2_048);
        assertThat(profile.minimumEffectiveVariants()).isEqualTo(2.0);
    }

    @Test
    void invalidConfiguredDigestFailsClosedAtPublicationTime() {
        PushSemanticClusteringProperties properties =
            new PushSemanticClusteringProperties();
        properties.setEmbeddingModelDigest("not-a-digest");
        var adapter = new ConfiguredPushSemanticClusteringPublicationAdapter(
            properties
        );

        assertThatThrownBy(adapter::configuredProfile)
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("embeddingModelDigest");
    }
}
