package com.svedentsov.qa.agent;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface AgentMetadata {
    /**
     * Имя агента для идентификации.
     * По умолчанию выводится из имени класса.
     */
    String name() default "";

    /**
     * Описание агента.
     */
    String description() default "";

    /**
     * Уровень агента (L2-L6).
     */
    AgentLevel level();

    /**
     * Категория агента по домену ответственности.
     * По умолчанию GENERAL - общие утилиты.
     */
    AgentCategory category() default AgentCategory.ANALYTICS;

    /**
     * Теги для дополнительной классификации.
     */
    String[] tags() default {};

    /**
     * Имя шаблона системного промпта, которое использует агент в PromptService.
     * Если не задано, UI использует имя агента.
     */
    String promptTemplateName() default "";

    /**
     * Категории, к которым относится агент.
     */
    String[] categories() default {};
}
