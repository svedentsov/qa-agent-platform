package com.example.ragollama.agent.dashboard.model;

import com.example.ragollama.agent.analytics.model.ReleaseReadinessReport;
import com.example.ragollama.agent.analytics.model.RiskMatrixItem;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Schema(description = "Сводный дашборд состояния QA-процессов")
@Data
@Builder
public class QaDashboard {

    @Schema(description = "Финальный отчет о готовности релиза")
    private ReleaseReadinessReport releaseReadiness;

    @Schema(description = "Топ-5 самых рискованных файлов в текущих изменениях")
    private List<RiskMatrixItem> topRisks;

    @Schema(description = "Ключевые метрики тестового технического долга")
    private TestDebtSummary testDebtSummary;

    @Schema(description = "Сводка по тестовому техническому долгу")
    @Data
    @Builder
    public static class TestDebtSummary {
        private int flakyTestCount;
        private int slowTestCount;
        private int missingCoverageFileCount;
        private int disabledTestCount;
    }
}
