package com.example.ragollama.consciousness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GoalFormulatorAgent {

    private static final double HIGH_ERROR_RATE_THRESHOLD = 0.05;
    private static final double HIGH_CPU_LOAD_THRESHOLD = 0.8;

    public record PotentialGoal(String goal, Map<String, Object> context, String justification) {
    }

    public Mono<List<PotentialGoal>> formulateGoals(Beliefs beliefs) {
        return Mono.fromCallable(() -> {
            List<PotentialGoal> goals = new ArrayList<>();
            Map<String, Double> metrics = beliefs.systemMetrics();
            if (metrics.getOrDefault("error_rate_5m", 0.0) > HIGH_ERROR_RATE_THRESHOLD) {
                log.warn("Обнаружен высокий уровень ошибок. Формирование задачи на анализ.");
                goals.add(new PotentialGoal(
                        "Проанализировать логи приложения за последние 10 минут и найти причины ошибок.",
                        Map.of("analysisPeriod", "10m"),
                        "Error rate превысил пороговое значение."
                ));
            }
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
