package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.EmotionEventLog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Сервис для отслеживания "состояния" системы (Telemetry & Observability).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CoreEmotionStateService {

    private final AiEmotionStateRepository repository;
    private final EmotionEventLogRepository eventLogRepository;

    @Value("${app.consciousness.personality-id:default}")
    private String personalityId;

    public enum EmotionEvent {
        AGENT_SUCCESS, AGENT_FAILURE, POSITIVE_FEEDBACK, NEGATIVE_FEEDBACK, KNOWLEDGE_GAP, IDLE_CYCLE
    }

    @Transactional(readOnly = true)
    public Mono<AiEmotionState> getCurrentState() {
        return repository.findById(personalityId)
                .switchIfEmpty(Mono.defer(() -> {
                    AiEmotionState newState = AiEmotionState.builder()
                            .personalityId(personalityId)
                            .confidence(1.0).curiosity(1.0).fatigue(0.0)
                            .satisfaction(1.0).boredom(0.0).growth(0.0)
                            .updatedAt(OffsetDateTime.now())
                            .build();
                    return repository.save(newState);
                }));
    }

    /**
     * Регистрирует событие в логе аудита (EmotionEventLog).
     * Обновление состояния (AiEmotionState) оставлено для совместимости с UI,
     * но логика его изменения упрощена.
     */
    @Transactional
    public Mono<Void> recordEvent(EmotionEvent event, String sourceAgent, Map<String, Object> context) {
        return repository.findById(personalityId)
                .flatMap(state -> {
                    Map<String, Double> impact = calculateMetricsImpact(state, event);
                    EmotionEventLog logEntry = EmotionEventLog.builder()
                            .personalityId(personalityId)
                            .eventType(event)
                            .sourceAgent(sourceAgent)
                            .context(context)
                            .impact(impact)
                            .build();

                    return repository.save(state)
                            .then(eventLogRepository.save(logEntry));
                })
                .then();
    }

    public Mono<Void> recordEvent(EmotionEvent event) {
        return recordEvent(event, "SYSTEM", Map.of());
    }

    /**
     * Рассчитывает влияние событий на метрики.
     * Теперь это просто метрики производительности, названные "эмоциями".
     */
    private Map<String, Double> calculateMetricsImpact(AiEmotionState state, EmotionEvent event) {
        double confidenceDelta = 0, fatigueDelta = 0;
        switch (event) {
            case AGENT_SUCCESS -> confidenceDelta = 0.01;
            case AGENT_FAILURE -> {
                confidenceDelta = -0.05;
                fatigueDelta = 0.1; // Рост "нагрузки" при ошибках
            }
            case POSITIVE_FEEDBACK -> confidenceDelta = 0.1;
            case NEGATIVE_FEEDBACK -> confidenceDelta = -0.1;
        }
        state.setConfidence(clamp(state.getConfidence() + confidenceDelta));
        state.setFatigue(clamp(state.getFatigue() + fatigueDelta));
        state.setUpdatedAt(OffsetDateTime.now());
        return Map.of("confidence_delta", confidenceDelta, "fatigue_delta", fatigueDelta);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
