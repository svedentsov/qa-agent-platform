package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.DocumentRegistry;
import com.example.ragollama.testcases.domain.entity.TraceabilityLink;
import com.example.ragollama.testcases.domain.entity.TraceabilityLink.EntityType;
import com.example.ragollama.testcases.domain.entity.TraceabilityLink.LinkType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для представления связи отслеживания.
 */
public record TraceabilityLinkDto(
        UUID id,
        String sourceEntityType,
        UUID sourceEntityId,
        String targetEntityType,
        UUID targetEntityId,
        String linkType,
        Float strength,
        Float confidence,
        Boolean isManual,
        OffsetDateTime createdAt,
        String createdBy,
        // Информация о связанном документе (если есть)
        DocumentInfo document
) {
    /**
     * Создать DTO из entity
     */
    public static TraceabilityLinkDto from(TraceabilityLink link) {
        return new TraceabilityLinkDto(
                link.getId(),
                link.getSourceEntityType().name(),
                link.getSourceEntityId(),
                link.getTargetEntityType().name(),
                link.getTargetEntityId(),
                link.getLinkType().name(),
                link.getStrength(),
                link.getConfidence(),
                link.getIsManual(),
                link.getCreatedAt(),
                link.getCreatedBy(),
                null
        );
    }

    /**
     * Создать DTO с информацией о документе
     */
    public static TraceabilityLinkDto from(TraceabilityLink link, DocumentRegistry document) {
        DocumentInfo docInfo = document != null ? new DocumentInfo(
                document.getId(),
                document.getTitle(),
                document.getDocumentType().name(),
                document.getSourceSystem().name(),
                document.getSourceUrl()
        ) : null;
        return new TraceabilityLinkDto(
                link.getId(),
                link.getSourceEntityType().name(),
                link.getSourceEntityId(),
                link.getTargetEntityType().name(),
                link.getTargetEntityId(),
                link.getLinkType().name(),
                link.getStrength(),
                link.getConfidence(),
                link.getIsManual(),
                link.getCreatedAt(),
                link.getCreatedBy(),
                docInfo
        );
    }

    /**
     * Информация о документе
     */
    public record DocumentInfo(
            UUID id,
            String title,
            String documentType,
            String sourceSystem,
            String sourceUrl
    ) {}
}