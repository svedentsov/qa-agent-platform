package com.example.ragollama.agent.history;

/**
 * Статистика выполнения агента.
 */
public record AgentExecutionStats(
        String agentName,
        long totalRuns,
        long successCount,
        long failureCount,
        double successRate,
        double averageDurationMs
) {
    /**
     * Получить среднее время выполнения в секундах.
     */
    public double getAverageDurationSeconds() {
        return averageDurationMs / 1000.0;
    }

    /**
     * Получить отформатированное среднее время.
     */
    public String getFormattedAverageDuration() {
        double seconds = getAverageDurationSeconds();
        if (seconds < 1) {
            return String.format("%.0f ms", averageDurationMs);
        } else if (seconds < 60) {
            return String.format("%.2f s", seconds);
        } else {
            long minutes = (long) (seconds / 60);
            double remainingSeconds = seconds % 60;
            return String.format("%dm %.1fs", minutes, remainingSeconds);
        }
    }
}