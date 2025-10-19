package com.example.ragollama.agent;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Аннотация для предоставления декларативных метаданных об AI-агенте.
 * <p>
 * Позволяет указать уровень агента в иерархии (L2, L3 и т.д.) прямо
 * над его классом, что упрощает регистрацию и каталогизацию.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface AgentMetadata {
    /**
     * Уровень агента в иерархии.
     * @return Уровень агента.
     */
    AgentLevel level();
}
