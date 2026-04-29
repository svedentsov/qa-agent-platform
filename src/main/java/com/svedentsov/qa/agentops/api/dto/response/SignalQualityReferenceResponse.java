package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class SignalQualityReferenceResponse {

    private SignalQualityReferenceResponse() {
    }

    @Builder
    public record GroupDto(
            UUID id,
            String code,
            String name,
            String description,
            int sortOrder,
            boolean enabled,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record ProfileDto(
            UUID id,
            String code,
            String name,
            String description,
            List<String> ruleCodes,
            boolean enabled,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }
}
