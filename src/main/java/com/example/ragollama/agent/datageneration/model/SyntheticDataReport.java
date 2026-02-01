package com.example.ragollama.agent.datageneration.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "Отчет о генерации синтетических данных с дифференциальной приватностью")
public record SyntheticDataReport(
        int rowCount,
        DataProfile sourceProfile,
        DataProfile privateProfile,
        List<Map<String, Object>> syntheticData
) {
}
