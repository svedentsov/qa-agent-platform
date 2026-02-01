package com.example.ragollama.agent.datageneration.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.Map;

@Schema(description = "Статистический профиль набора данных")
@Data
@Builder
public class DataProfile {
    private long rowCount;
    private Map<String, ColumnProfile> columnProfiles;

    @Schema(description = "Статистический профиль одной колонки")
    @Data
    @Builder
    public static class ColumnProfile {
        private String dataType;
        private Double min, max, mean, stdDev;
        private Map<String, Long> valueCounts;
        private long nullCount;
    }
}
