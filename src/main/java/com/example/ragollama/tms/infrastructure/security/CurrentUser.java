package com.example.ragollama.tms.infrastructure.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Аннотация для автоматического извлечения текущего пользователя из заголовка X-User-Name.
 * Используется в параметрах контроллеров вместо ручного извлечения заголовка.
 * <p>
 * Пример использования:
 * <pre>
 * &#64;PostMapping
 * public Mono<ResponseEntity<TestCaseResponse>> create(
 *     @RequestBody CreateTestCaseRequest request,
 *     @CurrentUser String userName) {
 *     // ...
 * }
 * </pre>
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface CurrentUser {

    /**
     * Значение по умолчанию, если заголовок не передан.
     */
    String defaultValue() default "system";
}