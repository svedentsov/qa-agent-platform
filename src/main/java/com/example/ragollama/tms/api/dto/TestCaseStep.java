package com.example.ragollama.tms.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Представляет шаг выполнения тест-кейса с дополнительными полями
 * для тестовых данных и ожидаемого результата на уровне шага.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TestCaseStep(
        /**
         * Порядковый номер шага (опционально)
         */
        @JsonProperty("order")
        Integer order,

        /**
         * Описание действия/шага
         * Поддерживает алиас "action" для обратной совместимости с LLM-генерируемым JSON
         */
        @JsonAlias({"action"})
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
        this(null, step, null, null);
    }

    /**
     * Конструктор для создания шага с описанием и тестовыми данными
     */
    public TestCaseStep(String step, String testData) {
        this(null, step, testData, null);
    }

    /**
     * Конструктор для создания шага с порядковым номером и описанием
     */
    public TestCaseStep(int order, String step) {
        this(order, step, null, null);
    }

    /**
     * Конструктор для создания шага с описанием, тестовыми данными и ожидаемым результатом
     * (без порядкового номера)
     */
    public TestCaseStep(String step, String testData, String expectedResult) {
        this(null, step, testData, expectedResult);
    }
}
