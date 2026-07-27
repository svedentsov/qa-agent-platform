package com.svedentsov.qa.tms.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import io.r2dbc.postgresql.codec.Json;

import java.time.OffsetDateTime;
import java.util.Map;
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
        DocumentInfo document,
        // Контекст оценки связи (reason, evidence, suggestedLinkType)
        EvaluationContext context
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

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
                null,
                parseContext(link.getContext())
        );
    }

    /**
     * Создать DTO с информацией о документе
     */
    public static TraceabilityLinkDto from(TraceabilityLink link, DocumentRegistry document) {
        DocumentInfo docInfo = document != null ? new DocumentInfo(
                document.getId(),
                document.getExternalId(),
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
                docInfo,
                parseContext(link.getContext())
        );
    }

    /**
     * Парсит JSON context в EvaluationContext
     */
    private static EvaluationContext parseContext(Json context) {
        if (context == null) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = MAPPER.readValue(context.asString(), Map.class);
            String suggestedLinkType = (String) map.get("suggestedLinkType");
            String reason = (String) map.get("reason");
            String evidence = (String) map.get("evidence");
            // Возвращаем только если есть хотя бы одно непустое поле
            if ((suggestedLinkType != null && !suggestedLinkType.isBlank()) ||
                (reason != null && !reason.isBlank()) ||
                (evidence != null && !evidence.isBlank())) {
                return new EvaluationContext(suggestedLinkType, reason, evidence);
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Информация о документе
     */
    public record DocumentInfo(
            UUID id,
            String externalId,
            String title,
            String documentType,
            String sourceSystem,
            String sourceUrl
    ) {
    }

    /**
     * Контекст оценки связи
     */
    public record EvaluationContext(
            String suggestedLinkType,
            String reason,
            String evidence
    ) {
    }
}
