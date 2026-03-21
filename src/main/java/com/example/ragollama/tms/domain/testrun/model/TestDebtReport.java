package com.example.ragollama.tms.domain.testrun.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Полный отчет о тестовом техническом долге")
public record TestDebtReport(
        String summary,
        List<TestDebtItem> items
) {
}
