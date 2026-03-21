package com.example.ragollama.tms.domain.testrun.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "Один элемент в отчете о тестовом техническом долге")
public record TestDebtItem(
        DebtType type,
        TestDebtSeverity severity,
        String location,
        String description,
        Map<String, Object> details
) {
}
