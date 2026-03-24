package com.svedentsov.rag.tms.api.dto;

public record DraftItemDto(
        String id,
        String title,
        String description,
        String priority
) {
}
