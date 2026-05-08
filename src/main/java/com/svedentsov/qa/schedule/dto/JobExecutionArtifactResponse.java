package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record JobExecutionArtifactResponse(
        Long id,
        Long jobExecutionId,
        String fileName,
        String contentType,
        Long sizeBytes,
        String storageUri,
        String checksum,
        Instant createdAt
) {}
