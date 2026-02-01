package com.example.ragollama.agent.performance.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о потенциальных узких местах в производительности")
public record PerformanceBottleneckReport(
        List<PerformanceFinding> findings
) {
}
