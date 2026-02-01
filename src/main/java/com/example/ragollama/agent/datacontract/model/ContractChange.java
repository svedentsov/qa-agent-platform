package com.example.ragollama.agent.datacontract.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного изменения в контракте")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContractChange(
        String changeType,
        String fieldName,
        String oldValue,
        String newValue,
        boolean breaking
) {
}
