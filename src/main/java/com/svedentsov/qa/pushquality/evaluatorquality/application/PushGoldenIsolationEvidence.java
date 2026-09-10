package com.svedentsov.qa.pushquality.evaluatorquality.application;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Derived isolation evidence; fingerprints are not a promise of anonymization. */
public record PushGoldenIsolationEvidence(
    UUID projectId,
    String fullContentHash,
    String algorithmBundleVersion,
    String evidenceHash,
    Projection full,
    Projection push,
    Projection insight
) {
    public record Projection(
        String exact,
        String normalized,
        String semantic,
        String template,
        Set<String> nearFeatureIds
    ) {
        public Projection {
            // Keep malformed deserialized values inspectable by the central verifier.
            if (nearFeatureIds != null) {
                nearFeatureIds = Collections.unmodifiableSet(new HashSet<>(nearFeatureIds));
            }
        }
    }
}
