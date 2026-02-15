package com.example.ragollama.testcases.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Представляет шаг выполнения тест-кейса с дополнительными полями
 * для тестовых данных и ожидаемого результата на уровне шага.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TestCaseStep(
        /**
         * Описание действия/шага
         */
        String step,

        /**
         * Тестовые данные для выполнения шага (опционально)
         */
        String testData,

        /**
         * Ожидаемый результат после выполнения шага (опционально)
         */
        String expectedResult
) {
    /**
     * Конструктор для обратной совместимости - создание шага только с описанием
     */
    public TestCaseStep(String step) {
        this(step, null, null);
    }

    /**
     * Конструктор для создания шага с описанием и тестовыми данными
     */
    public TestCaseStep(String step, String testData) {
        this(step, testData, null);
    }
}
