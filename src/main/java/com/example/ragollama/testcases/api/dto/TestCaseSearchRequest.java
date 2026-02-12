package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;

import java.util.List;
import java.util.UUID;

public record TestCaseSearchRequest(
        UUID projectId,
        List<TestCase.TestCaseStatus> statuses,
        List<TestCase.TestType> types,
        List<TestCase.Priority> priorities,
        List<String> tags,
        String searchText,
        Boolean automated
) {
}