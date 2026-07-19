package com.svedentsov.qa.assistant.contract;

import java.util.UUID;

public record AssistantArtifactSummary(
        String artifactId,
        String kind,
        String mediaType,
        String checksum,
        long length,
        String verificationStatus,
        UUID sessionId
) {
    public AssistantArtifactSummary {
        if (artifactId == null || artifactId.isBlank() || kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("artifactId and kind are required");
        }
        mediaType = mediaType == null ? "application/octet-stream" : mediaType.trim();
        checksum = checksum == null ? "" : checksum.trim();
        verificationStatus = verificationStatus == null ? "UNVERIFIED" : verificationStatus.trim();
        if (length < 0) {
            throw new IllegalArgumentException("length must be non-negative");
        }
    }
}
