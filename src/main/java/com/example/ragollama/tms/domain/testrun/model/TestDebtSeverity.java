package com.example.ragollama.tms.domain.testrun.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Серьезность элемента тестового техдолга")
public enum TestDebtSeverity {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW
}
