package com.svedentsov.rag.prompt.domain.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Модель переменной в промпте.
 * Описывает переменную вида {{variable_name}} в содержимом промпта.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PromptVariable {

    /**
     * Имя переменной (без фигурных скобок).
     * Например: "feature_name"
     */
    private String name;

    /**
     * Описание переменной для пользователя.
     */
    private String description;

    /**
     * Тип переменной.
     */
    @Builder.Default
    private VariableType type = VariableType.STRING;

    /**
     * Является ли переменная обязательной.
     */
    @Builder.Default
    private boolean required = false;

    /**
     * Значение по умолчанию.
     */
    private String defaultValue;

    /**
     * Пример значения.
     */
    private String example;

    /**
     * Типы переменных.
     */
    public enum VariableType {
        STRING,
        NUMBER,
        BOOLEAN,
        LIST,
        JSON
    }

    /**
     * Создаёт переменную типа STRING.
     */
    public static PromptVariable string(String name, String description) {
        return PromptVariable.builder()
                .name(name)
                .description(description)
                .type(VariableType.STRING)
                .build();
    }

    /**
     * Создаёт обязательную переменную.
     */
    public static PromptVariable required(String name, String description, VariableType type) {
        return PromptVariable.builder()
                .name(name)
                .description(description)
                .type(type)
                .required(true)
                .build();
    }

    /**
     * Создаёт переменную со значением по умолчанию.
     */
    public static PromptVariable withDefault(String name, String description, VariableType type, String defaultValue) {
        return PromptVariable.builder()
                .name(name)
                .description(description)
                .type(type)
                .required(false)
                .defaultValue(defaultValue)
                .build();
    }
}