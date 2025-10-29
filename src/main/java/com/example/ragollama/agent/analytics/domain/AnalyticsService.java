package com.example.ragollama.agent.analytics.domain;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Сервис для выполнения сложных аналитических SQL-запросов и агрегации данных
 * в полностью неблокирующем, реактивном стиле.
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final DatabaseClient databaseClient;

    /**
     * DTO для хранения агрегированных метрик за один день.
     *
     * @param date          Дата.
     * @param totalRuns     Общее количество запусков сьютов.
     * @param totalTests    Общее количество выполненных тестов.
     * @param totalFailures Общее количество падений.
     * @param passRate      Процент успешно пройденных тестов.
     */
    public record DailyTestMetrics(
            LocalDate date,
            long totalRuns,
            long totalTests,
            long totalFailures,
            double passRate
    ) {
    }

    /**
     * DTO для хранения информации о медленных тестах.
     *
     * @param className         Имя класса теста.
     * @param testName          Имя метода теста.
     * @param averageDurationMs Среднее время выполнения в миллисекундах.
     */
    public record SlowTestInfo(String className, String testName, double averageDurationMs) {
    }

    /**
     * Асинхронно извлекает и агрегирует ежедневные метрики тестовых прогонов.
     *
     * @param days Количество последних дней для анализа.
     * @return {@link Flux} с {@link DailyTestMetrics}, отсортированный по дате.
     */
    public Flux<DailyTestMetrics> getDailyTestMetrics(int days) {
        OffsetDateTime since = OffsetDateTime.now().minusDays(days);
        String sql = """
                SELECT
                    run_timestamp::date AS run_date,
                    COUNT(*) AS total_runs,
                    SUM(total_count) AS total_tests,
                    SUM(failed_count) AS total_failures,
                    (SUM(passed_count)::decimal / NULLIF(SUM(total_count), 0)::decimal) * 100 AS pass_rate
                FROM
                    test_run_metrics
                WHERE
                    run_timestamp >= :since
                GROUP BY
                    run_date
                ORDER BY
                    run_date ASC;
                """;

        return databaseClient.sql(sql)
                .bind("since", since)
                .map((row, metadata) -> new DailyTestMetrics(
                        row.get("run_date", LocalDate.class),
                        row.get("total_runs", Long.class),
                        row.get("total_tests", Long.class),
                        row.get("total_failures", Long.class),
                        row.get("pass_rate", Double.class)
                ))
                .all();
    }

    /**
     * Асинхронно находит N самых медленных тестов по среднему времени выполнения.
     *
     * @param limit Количество самых медленных тестов для возврата.
     * @return {@link Flux} с {@link SlowTestInfo}, отсортированный по убыванию среднего времени.
     */
    public Flux<SlowTestInfo> findSlowestTests(int limit) {
        String sql = """
                SELECT class_name, test_name, AVG(duration_ms) as avg_duration
                FROM test_case_run_results
                GROUP BY class_name, test_name
                HAVING AVG(duration_ms) > 0
                ORDER BY avg_duration DESC
                LIMIT :limit;
                """;
        return databaseClient.sql(sql)
                .bind("limit", limit)
                .map((row, metadata) -> new SlowTestInfo(
                        row.get("class_name", String.class),
                        row.get("test_name", String.class),
                        row.get("avg_duration", Double.class)
                ))
                .all();
    }
}
