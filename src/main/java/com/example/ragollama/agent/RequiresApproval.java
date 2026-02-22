package com.example.ragollama.agent;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Аннотация, указывающая, требует ли выполнение агента утверждения человеком.
 * Используется для агентов L2 уровня (Tools), которые могут выполнять опасные операции.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresApproval {
    /**
     * @return true, если выполнение агента требует утверждения человеком
     */
    boolean value() default true;
}