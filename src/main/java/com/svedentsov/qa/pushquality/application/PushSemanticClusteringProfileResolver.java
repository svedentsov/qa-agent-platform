package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.ProfileDocument;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.ClusteringProfile;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.ANALYSIS_VERSION;

@Component
public final class PushSemanticClusteringProfileResolver {

    private static final String CONFIG_KEY = "semanticClustering";

    public Optional<RuntimeProfile> resolve(ProfileDocument document) {
        JsonNode configuration = document.thresholds().path(CONFIG_KEY);
        if (configuration.isMissingNode()
            || configuration.isNull()
            || !configuration.path("enabled").asBoolean(false)) {
            return Optional.empty();
        }
        if (!configuration.isObject()) {
            throw new IllegalArgumentException(
                "semantic clustering profile must be an object"
            );
        }
        return Optional.of(new RuntimeProfile(
            text(configuration, "profileVersion"),
            new ClusteringProfile(
                text(configuration, "algorithmVersion"),
                text(configuration, "candidateIndexVersion"),
                text(configuration, "embeddingVersion"),
                text(configuration, "thresholdVersion"),
                decimal(configuration, "cosineThreshold"),
                integer(
                    configuration,
                    "maxCandidatesPerContent"
                )
            ),
            hash(configuration, "embeddingModelDigest"),
            text(configuration, "normalizationVersion"),
            integer(configuration, "dimensions"),
            integer(configuration, "embeddingBatchSize"),
            integer(configuration, "candidatePageSize"),
            optionalDecimal(
                configuration,
                "minimumEffectiveVariants",
                2.0
            )
        ));
    }

    public void validateCanonicalAlgorithm(RuntimeProfile profile) {
        if (!ANALYSIS_VERSION.equals(
            profile.analyzerProfile().algorithmVersion()
        )) {
            throw new IllegalArgumentException(
                "semantic clustering algorithm is not canonical"
            );
        }
    }

    private static String text(JsonNode source, String field) {
        JsonNode value = source.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException(
                "semantic clustering " + field + " is required"
            );
        }
        return value.textValue();
    }

    private static String hash(JsonNode source, String field) {
        String value = text(source, field);
        if (!value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                "semantic clustering "
                    + field
                    + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    private static int integer(JsonNode source, String field) {
        JsonNode value = source.get(field);
        if (value == null || !value.canConvertToInt()) {
            throw new IllegalArgumentException(
                "semantic clustering " + field + " is required"
            );
        }
        return value.intValue();
    }

    private static double decimal(JsonNode source, String field) {
        JsonNode value = source.get(field);
        if (value == null || !value.isNumber()) {
            throw new IllegalArgumentException(
                "semantic clustering " + field + " is required"
            );
        }
        return value.doubleValue();
    }

    private static double optionalDecimal(
        JsonNode source,
        String field,
        double fallback
    ) {
        JsonNode value = source.get(field);
        if (value == null || value.isNull()) {
            return fallback;
        }
        if (!value.isNumber()) {
            throw new IllegalArgumentException(
                "semantic clustering " + field + " must be numeric"
            );
        }
        return value.doubleValue();
    }
}
