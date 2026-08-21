package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.profile
    .PushSemanticClusteringPublicationPort;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
    .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
    .ClusteringProfile;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static com.svedentsov.qa.pushquality.domain
    .PushSemanticDuplicateContracts.ANALYSIS_VERSION;

/**
 * Converts deployment configuration into an immutable publication-time
 * clustering profile. A blank model digest is the explicit disabled state.
 */
@Component
public final class ConfiguredPushSemanticClusteringPublicationAdapter
    implements PushSemanticClusteringPublicationPort {

    private final PushSemanticClusteringProperties properties;

    public ConfiguredPushSemanticClusteringPublicationAdapter(
        PushSemanticClusteringProperties properties
    ) {
        this.properties = properties;
    }

    @Override
    public Optional<RuntimeProfile> configuredProfile() {
        String digest = properties.getEmbeddingModelDigest();
        if (digest == null || digest.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new RuntimeProfile(
            properties.getProfileVersion(),
            new ClusteringProfile(
                ANALYSIS_VERSION,
                properties.getCandidateIndexVersion(),
                properties.getEmbeddingVersion(),
                properties.getThresholdVersion(),
                properties.getCosineThreshold(),
                properties.getMaxCandidatesPerContent()
            ),
            digest,
            properties.getNormalizationVersion(),
            properties.getDimensions(),
            properties.getEmbeddingBatchSize(),
            properties.getCandidatePageSize(),
            properties.getMinimumEffectiveVariants()
        ));
    }
}
