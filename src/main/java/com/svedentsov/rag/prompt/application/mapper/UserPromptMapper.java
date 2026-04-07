package com.svedentsov.rag.prompt.application.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.prompt.application.dto.UserPromptCreateRequest;
import com.svedentsov.rag.prompt.application.dto.UserPromptResponse;
import com.svedentsov.rag.prompt.domain.entity.PromptCategory;
import com.svedentsov.rag.prompt.domain.entity.UserPrompt;
import com.svedentsov.rag.prompt.domain.model.PromptVariable;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Маппер для преобразования между UserPrompt entity и DTO.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserPromptMapper {

    private final ObjectMapper objectMapper;

    /**
     * Преобразует entity в response DTO.
     */
    public UserPromptResponse toResponse(UserPrompt prompt) {
        return toResponse(prompt, null);
    }

    /**
     * Преобразует entity в response DTO с информацией о категории.
     */
    public UserPromptResponse toResponse(UserPrompt prompt, PromptCategory category) {
        return new UserPromptResponse(
                prompt.getId(),
                prompt.getUserId(),
                prompt.getName(),
                prompt.getDescription(),
                prompt.getCategoryId(),
                category != null ? category.getName() : null,
                category != null ? category.getIcon() : null,
                category != null ? category.getColor() : null,
                prompt.getContent(),
                parseVariables(prompt.getVariablesJson()),
                prompt.getUsageCount(),
                prompt.getCreatedAt(),
                prompt.getUpdatedAt()
        );
    }

    /**
     * Преобразует create request в entity.
     */
    public UserPrompt toEntity(UserPromptCreateRequest request, String userId) {
        return UserPrompt.builder()
                .userId(userId)
                .name(request.name())
                .description(request.description())
                .categoryId(request.categoryId())
                .content(request.content())
                .variablesJson(toJson(request.variables()))
                .usageCount(0L)
                .build();
    }

    /**
     * Обновляет entity из update request.
     */
    public void updateEntity(UserPrompt prompt, UserPromptCreateRequest request) {
        if (request.name() != null) {
            prompt.setName(request.name());
        }
        if (request.description() != null) {
            prompt.setDescription(request.description());
        }
        if (request.categoryId() != null) {
            prompt.setCategoryId(request.categoryId());
        }
        if (request.content() != null) {
            prompt.setContent(request.content());
        }
        if (request.variables() != null) {
            prompt.setVariablesJson(toJson(request.variables()));
        }
    }

    /**
     * Преобразует список переменных в JSON.
     */
    public Json toJson(List<PromptVariable> variables) {
        if (variables == null || variables.isEmpty()) {
            return null;
        }
        try {
            return Json.of(objectMapper.writeValueAsString(variables));
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize variables to JSON", e);
            return null;
        }
    }

    /**
     * Парсит JSON в список переменных.
     */
    public List<PromptVariable> parseVariables(Json json) {
        if (json == null) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json.asArray(), new TypeReference<>() {});
        } catch (IOException e) {
            log.error("Failed to parse variables from JSON", e);
            return Collections.emptyList();
        }
    }
}