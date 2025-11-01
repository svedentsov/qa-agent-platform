package com.example.ragollama.consciousness;

import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.consciousness.model.EmotionEventLog;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L6 Сервис-сенсор, отвечающий за сбор и агрегацию "Убеждений" (Beliefs) системы.
 */
@Service
@RequiredArgsConstructor
public class BeliefStateMonitor {

    private final CoreEmotionStateService emotionStateService;
    private final ExecutionStateRepository executionStateRepository;
    private final EmotionEventLogRepository eventLogRepository; // Новая зависимость

    /**
     * Асинхронно собирает полный снимок текущих убеждений системы.
     *
     * @return {@link Mono} с объектом {@link Beliefs}.
     */
    public Mono<Beliefs> getCurrentBeliefs() {
        Mono<AiEmotionState> stateMono = emotionStateService.getCurrentState();

        Mono<List<Map<String, Object>>> memoriesMono = executionStateRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"))
                .take(5) // Сокращаем количество для экономии
                .map(exec -> Map.<String, Object>of(
                        "goal", exec.getAccumulatedContext().getOrDefault("business_goal", "N/A"),
                        "status", exec.getStatus()
                ))
                .collectList();

        // НОВОЕ: Загружаем последние 10 значимых событий
        Mono<List<EmotionEventLog>> recentEventsMono = eventLogRepository
                .findAllByOrderByCreatedAtDesc(PageRequest.of(0, 10))
                .collectList();

        Mono<Map<String, Double>> metricsMono = Mono.just(Map.of(
                "cpu_load", 0.5,
                "error_rate_5m", 0.02
        ));

        return Mono.zip(stateMono, memoriesMono, metricsMono, recentEventsMono)
                .map(tuple -> Beliefs.builder()
                        .emotionState(tuple.getT1())
                        .recentMemories(tuple.getT2())
                        .systemMetrics(tuple.getT3())
                        .recentEvents(tuple.getT4()) // Добавляем события в "Убеждения"
                        .build());
    }
}
