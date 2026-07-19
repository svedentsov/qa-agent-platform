package com.svedentsov.qa.orchestration.improvement.contract;

import java.time.Instant;
import java.util.Map;

/** Verified artifact descriptor without a dependency on runtime storage classes. */
public record ImprovementArtifactEvidence(
        String artifactId,
        String kind,
        String contentHash,
        String schemaVersion,
        String verificationStatus,
        Instant createdAt,
        Instant expiresAt,
        Map<String, Object> metadata
) {
    public ImprovementArtifactEvidence {
        artifactId = text(artifactId);
        kind = text(kind);
        contentHash = text(contentHash);
        schemaVersion = text(schemaVersion);
        verificationStatus = text(verificationStatus);
        metadata = ImprovementContractValues.immutableMap(metadata);
    }

    public boolean verified() {
        return "RESOLVED".equals(verificationStatus)
                && contentHash.matches("[0-9a-f]{64}")
                && createdAt != null
                && expiresAt != null
                && expiresAt.isAfter(createdAt);
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
