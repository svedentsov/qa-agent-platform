package com.svedentsov.rag.prompt.domain.entity;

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
 * Сущность категории промптов.
 * Поддерживает как системные категории (userId = null), так и пользовательские.
 */
@Table("prompt_categories")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptCategory {

    @Id
    private UUID id;

    /**
     * ID пользователя-владельца.
     * NULL для системных категорий.
     */
    @Column("user_id")
    private String userId;

    /**
     * Название категории.
     */
    @Column("name")
    private String name;

    /**
     * Описание категории.
     */
    @Column("description")
    private String description;

    /**
     * Код категории (для системных).
     */
    @Column("code")
    private String code;

    /**
     * Эмодзи-иконка для UI.
     */
    @Column("icon")
    private String icon;

    /**
     * Цвет для UI (hex-код).
     */
    @Column("color")
    private String color;

    /**
     * Порядок сортировки.
     */
    @Builder.Default
    @Column("sort_order")
    private Integer sortOrder = 0;

    /**
     * Является ли категория системной.
     * Системные категории нельзя удалить.
     */
    @Builder.Default
    @Column("is_system")
    private Boolean isSystem = false;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    // ==================== Factory Methods ====================

    /**
     * Создаёт системную категорию.
     */
    public static PromptCategory createSystem(
            String name,
            String code,
            String description,
            String icon,
            String color,
            int sortOrder) {
        return PromptCategory.builder()
                .name(name)
                .code(code)
                .description(description)
                .icon(icon)
                .color(color)
                .sortOrder(sortOrder)
                .isSystem(true)
                .build();
    }

    /**
     * Создаёт пользовательскую категорию.
     */
    public static PromptCategory createUserCategory(
            String userId,
            String name,
            String description,
            String icon,
            String color) {
        return PromptCategory.builder()
                .userId(userId)
                .name(name)
                .description(description)
                .icon(icon)
                .color(color)
                .isSystem(false)
                .build();
    }

    /**
     * Проверяет, можно ли удалить категорию.
     */
    public boolean canBeDeleted() {
        return !Boolean.TRUE.equals(isSystem);
    }
}