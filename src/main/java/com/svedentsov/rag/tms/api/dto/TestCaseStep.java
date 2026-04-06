package com.svedentsov.rag.tms.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Представляет шаг выполнения тест-кейса с дополнительными полями
 * для тестовых данных и ожидаемого результата на уровне шага.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TestCaseStep(
        /**
         * Порядковый номер шага
         */
        @JsonProperty("order")
        Integer order,

        /**
         * Описание действия/шага
         */
        @JsonProperty("action")
        String action,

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
     * Конструктор для создания шага с описанием
     */
    public TestCaseStep(String action) {
        this(null, action, null, null);
    }

    /**
     * Конструктор для создания шага с описанием и тестовыми данными
     */
    public TestCaseStep(String action, String testData) {
        this(null, action, testData, null);
    }

    /**
     * Конструктор для создания шага с порядковым номером и описанием
     */
    public TestCaseStep(int order, String action) {
        this(order, action, null, null);
    }

    /**
     * Конструктор для создания шага с описанием, тестовыми данными и ожидаемым результатом
     * (без порядкового номера)
     */
    public TestCaseStep(String action, String testData, String expectedResult) {
        this(null, action, testData, expectedResult);
    }
}
