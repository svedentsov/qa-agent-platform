package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Один сгенерированный тест-кейс")
@JsonIgnoreProperties(ignoreUnknown = true)
public record GeneratedTestCase(
        String testName,
        String testType,
        String testCode
) {
}
