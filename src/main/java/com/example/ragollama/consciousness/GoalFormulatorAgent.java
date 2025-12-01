package com.example.ragollama.consciousness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Сервис для автоматического формирования задач обслуживания.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoalFormulatorAgent {

    // Пороги срабатывания
    private static final double HIGH_ERROR_RATE_THRESHOLD = 0.05; // 5% ошибок
    private static final double HIGH_CPU_LOAD_THRESHOLD = 0.8; // 80% CPU

    public record PotentialGoal(String goal, Map<String, Object> context, String justification) {
    }

    /**
     * Генерирует список задач обслуживания на основе состояния системы.
     *
     * @param beliefs Текущее состояние системы (метрики).
     * @return {@link Mono} со списком задач.
     */
    public Mono<List<PotentialGoal>> formulateGoals(Beliefs beliefs) {
        return Mono.fromCallable(() -> {
            List<PotentialGoal> goals = new ArrayList<>();
            Map<String, Double> metrics = beliefs.systemMetrics();
            // Правило 1: Если много ошибок, запускаем анализ логов
            if (metrics.getOrDefault("error_rate_5m", 0.0) > HIGH_ERROR_RATE_THRESHOLD) {
                log.warn("Обнаружен высокий уровень ошибок. Формирование задачи на анализ.");
                goals.add(new PotentialGoal(
                        "Проанализировать логи приложения за последние 10 минут и найти причины ошибок.",
                        Map.of("analysisPeriod", "10m"),
                        "Error rate превысил пороговое значение."
                ));
            }
            // Правило 2: Если высокая нагрузка, запускаем оптимизацию ресурсов
            if (metrics.getOrDefault("cpu_load", 0.0) > HIGH_CPU_LOAD_THRESHOLD) {
                log.warn("Обнаружена высокая нагрузка CPU. Формирование задачи на оптимизацию.");
                goals.add(new PotentialGoal(
                        "Проанализировать потребление ресурсов и предложить оптимизацию конфигурации.",
                        Map.of("target", "cpu"),
                        "CPU load превысил пороговое значение."
                ));
            }
            return goals;
        });
    }
}
