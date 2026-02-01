package com.example.ragollama.agent.testanalysis.model;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Серьезность элемента тестового техдолга")
public enum Severity {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW
}
