package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;
import java.util.UUID;

/**
 * Запрос на поиск тест-кейсов с фильтрами и пагинацией.
 */
public record TestCaseSearchRequest(
        UUID projectId,
        List<TestCaseStatus> statuses,
        List<TestType> types,
        List<Priority> priorities,
        String searchText,
        Boolean automated,

        // Пагинация
        @Min(0)
        Integer page,

        @Min(1)
        @Max(100)
        Integer size,

        // Сортировка
        SortField sortBy,
        SortDirection direction
) {
    public TestCaseSearchRequest {
        if (page == null) page = 0;
        if (size == null) size = 20;
        if (sortBy == null) sortBy = SortField.CREATED_AT;
        if (direction == null) direction = SortDirection.DESC;
    }

    /**
     * Поля для сортировки результатов.
     */
    public enum SortField {
        CREATED_AT,      // По дате создания
        UPDATED_AT,      // По дате обновления
        RELEVANCE,       // По релевантности (только при наличии searchText)
        TITLE,           // По названию
        PRIORITY         // По приоритету
    }

    /**
     * Направление сортировки.
     */
    public enum SortDirection {
        ASC, DESC
    }
}