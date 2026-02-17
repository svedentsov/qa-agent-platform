package com.example.ragollama.knowledge.dto;

import lombok.Builder;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
public class KnowledgeCollectionDto {
    private UUID id;
    private String name;
    private String description;
    private String status;
    private String createdBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Long totalItems;
    private Long indexedCount;
}
