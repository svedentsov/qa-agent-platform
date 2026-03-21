package com.example.ragollama.tms.domain.testrun.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Тип тестового технического долга")
public enum DebtType {
    MISSING_COVERAGE,
    DISABLED_TEST,
    SLOW_TEST,
    FLAKY_TEST
}
