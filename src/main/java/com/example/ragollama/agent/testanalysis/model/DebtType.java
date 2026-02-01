package com.example.ragollama.agent.testanalysis.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Тип тестового технического долга")
public enum DebtType {
    MISSING_COVERAGE,
    DISABLED_TEST,
    SLOW_TEST,
    FLAKY_TEST
}
