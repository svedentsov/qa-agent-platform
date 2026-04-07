package com.svedentsov.rag.prompt.application.mapper;

import com.svedentsov.rag.prompt.application.dto.PromptCategoryRequest;
import com.svedentsov.rag.prompt.application.dto.PromptCategoryResponse;
import com.svedentsov.rag.prompt.domain.entity.PromptCategory;
import org.springframework.stereotype.Component;

/**
 * Маппер для преобразования между PromptCategory entity и DTO.
 */
@Component
public class PromptCategoryMapper {

    /**
     * Преобразует entity в response DTO.
     */
    public PromptCategoryResponse toResponse(PromptCategory category) {
        return toResponse(category, null);
    }

    /**
     * Преобразует entity в response DTO с количеством промптов.
     */
    public PromptCategoryResponse toResponse(PromptCategory category, Long promptCount) {
        return new PromptCategoryResponse(
                category.getId(),
                category.getUserId(),
                category.getName(),
                category.getDescription(),
                category.getCode(),
                category.getIcon(),
                category.getColor(),
                category.getSortOrder(),
                category.getIsSystem(),
                promptCount,
                category.getCreatedAt(),
                category.getUpdatedAt()
        );
    }

    /**
     * Преобразует request в entity для создания пользовательской категории.
     */
    public PromptCategory toEntity(PromptCategoryRequest request, String userId) {
        return PromptCategory.builder()
                .userId(userId)
                .name(request.name())
                .description(request.description())
                .icon(request.icon())
                .color(request.color())
                .sortOrder(request.sortOrder() != null ? request.sortOrder() : 0)
                .isSystem(false)
                .build();
    }

    /**
     * Обновляет entity из request.
     */
    public void updateEntity(PromptCategory category, PromptCategoryRequest request) {
        if (request.name() != null) {
            category.setName(request.name());
        }
        if (request.description() != null) {
            category.setDescription(request.description());
        }
        if (request.icon() != null) {
            category.setIcon(request.icon());
        }
        if (request.color() != null) {
            category.setColor(request.color());
        }
        if (request.sortOrder() != null) {
            category.setSortOrder(request.sortOrder());
        }
    }
}