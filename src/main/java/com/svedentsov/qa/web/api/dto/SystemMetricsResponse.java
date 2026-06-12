package com.svedentsov.qa.web.api.dto;

/**
 * DTO для ответа с метриками системы.
 */
public record SystemMetricsResponse(
        double cpuUsage,
        Double cpuTemperature,
        MemoryInfo memory,
        GpuInfo gpu
) {
    public record MemoryInfo(
            long usedMb,
            long totalMb,
            double usagePercent
    ) {
    }

    public record GpuInfo(
            String name,
            double usagePercent,
            long usedMb,
            long totalMb,
            double temperature
    ) {
    }
}
