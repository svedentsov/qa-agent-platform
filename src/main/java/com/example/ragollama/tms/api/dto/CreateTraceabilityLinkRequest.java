package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.EntityType;
import com.example.ragollama.tms.domain.integration.entity.TraceabilityLink.LinkType;

import java.util.UUID;

/**
 * Запрос на создание связи отслеживания.
 */
public record CreateTraceabilityLinkRequest(
        String sourceEntityType,
        UUID sourceEntityId,
        String targetEntityType,
        UUID targetEntityId,
        String linkType,
        Float strength,
        Float confidence,
        Boolean isManual,
        String createdBy
) {
    /**
     * Получить тип исходной сущности
     */
    public EntityType getSourceEntityTypeEnum() {
        return EntityType.valueOf(sourceEntityType);
    }

    /**
     * Получить тип целевой сущности
     */
    public EntityType getTargetEntityTypeEnum() {
        return EntityType.valueOf(targetEntityType);
    }

    /**
     * Получить тип связи
     */
    public LinkType getLinkTypeEnum() {
        return LinkType.valueOf(linkType);
    }
}