package com.example.ragollama.agent.executive.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.URL;

import java.util.List;
import java.util.Map;

@Schema(description = "Параметры запроса для генерации Executive Dashboard")
public record ExecutiveDashboardRequest(
        @Schema(description = "Период для анализа исторических данных в днях", defaultValue = "90")
        @NotNull @Min(30) @Max(365)
        Integer analysisPeriodDays,

        @Schema(description = "Список URL сайтов конкурентов для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotEmpty
        List<@URL String> competitorUrls
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of(
                "analysisPeriodDays", this.analysisPeriodDays,
                "days", this.analysisPeriodDays, // For compatibility
                "competitorUrls", this.competitorUrls
        ));
    }
}
