package com.example.ragollama.testcases.api.dto;

import java.util.List;

/**
 * Ответ на запрос поиска тест-кейсов с пагинацией.
 */
public record TestCaseSearchResponse(
        List<TestCaseResponse> content,
        long totalElements,
        int totalPages,
        int currentPage,
        int pageSize,
        boolean hasNext,
        boolean hasPrevious
) {
    /**
     * Создает пустой ответ.
     */
    public static TestCaseSearchResponse empty(int page, int pageSize) {
        return new TestCaseSearchResponse(
                List.of(),
                0L,
                0,
                page,
                pageSize,
                false,
                page > 0
        );
    }
}
