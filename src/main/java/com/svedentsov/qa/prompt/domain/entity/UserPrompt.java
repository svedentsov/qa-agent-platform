package com.svedentsov.qa.prompt.domain.entity;

import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сущность пользовательского промпта.
 * Глобальный промпт, принадлежащий конкретному пользователю.
 */
@Table("user_prompts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPrompt {

    @Id
    private UUID id;

    /**
     * ID пользователя-владельца промпта.
     */
    @Column("user_id")
    private String userId;

    /**
     * Название промпта.
     */
    @Column("name")
    private String name;

    /**
     * Описание промпта.
     */
    @Column("description")
    private String description;

    /**
     * ID категории промпта.
     */
    @Column("category_id")
    private UUID categoryId;

    /**
     * Содержимое промпта с переменными {{variable_name}}.
     */
    @Column("content")
    private String content;

    /**
     * Схема переменных в формате JSON.
     * Массив объектов PromptVariable.
     */
    @Column("variables")
    private Json variablesJson;

    /**
     * Количество использований промпта.
     */
    @Builder.Default
    @Column("usage_count")
    private Long usageCount = 0L;

    /**
     * Системный шаблон из seed-библиотеки.
     * Такие записи доступны всем пользователям, но не редактируются как пользовательские промпты.
     */
    @Builder.Default
    @Column("is_system_template")
    private Boolean isSystemTemplate = false;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    // ==================== Domain Methods ====================

    /**
     * Увеличивает счётчик использований.
     */
    public void incrementUsage() {
        if (this.usageCount == null) {
            this.usageCount = 1L;
        } else {
            this.usageCount++;
        }
    }

    /**
     * Обновляет содержимое промпта.
     */
    public void updateContent(String newContent) {
        this.content = newContent;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Обновляет категорию промпта.
     */
    public void updateCategory(UUID newCategoryId) {
        this.categoryId = newCategoryId;
        this.updatedAt = OffsetDateTime.now();
    }

    // ==================== Factory Methods ====================

    /**
     * Создаёт новый промпт.
     */
    public static UserPrompt create(
            String userId,
            String name,
            String description,
            UUID categoryId,
            String content,
            Json variablesJson) {
        return UserPrompt.builder()
                .userId(userId)
                .name(name)
                .description(description)
                .categoryId(categoryId)
                .content(content)
                .variablesJson(variablesJson)
                .usageCount(0L)
                .build();
    }
}
