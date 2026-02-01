package com.example.ragollama.agent.datacontract.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Результат проверки контракта данных")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContractValidationResult(
        @Schema(description = "Вердикт о совместимости")
        ValidationStatus validationStatus,
        @Schema(description = "Список обнаруженных изменений")
        List<ContractChange> changes,
        @Schema(description = "Рекомендации для потребителей")
        String recommendations
) {
    public enum ValidationStatus {
        COMPATIBLE, BREAKING_CHANGE, EXTENSION
    }
}
