package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.EmotionEventLog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Сервис для управления "эмоциональным состоянием" AI.
 * Теперь включает логирование событий для обеспечения "памяти" и самоанализа.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CoreEmotionStateService {

    private final AiEmotionStateRepository repository;
    private final EmotionEventLogRepository eventLogRepository;

    @Value("${app.consciousness.personality-id}")
    private String personalityId;

    public enum EmotionEvent {
        AGENT_SUCCESS, AGENT_FAILURE, POSITIVE_FEEDBACK, NEGATIVE_FEEDBACK, KNOWLEDGE_GAP
    }

    @Transactional(readOnly = true)
    public Mono<AiEmotionState> getCurrentState() {
        return repository.findById(personalityId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.warn("Эмоциональное состояние для личности '{}' не найдено. Создание нового.", personalityId);
                    AiEmotionState newState = AiEmotionState.builder()
                            .personalityId(personalityId)
                            .confidence(0.5).curiosity(0.5).fatigue(0.1)
                            .satisfaction(0.5).boredom(0.2).growth(0.0)
                            .updatedAt(java.time.OffsetDateTime.now())
                            .build();
                    return repository.save(newState);
                }));
    }

    /**
     * Регистрирует событие, обновляет эмоциональное состояние и сохраняет полный
     * контекст события в лог для последующего анализа.
     *
     * @param event       Тип произошедшего события.
     * @param sourceAgent Имя агента-источника события (если применимо).
     * @param context     Дополнительный контекст события (например, сообщение об ошибке).
     * @return {@link Mono}, завершающийся после обновления состояния и логирования.
     */
    @Transactional
    public Mono<Void> recordEvent(EmotionEvent event, String sourceAgent, Map<String, Object> context) {
        return repository.findById(personalityId)
                .flatMap(state -> {
                    log.debug("Обновление состояния AI из-за события: {} от {}", event, sourceAgent);

                    Map<String, Double> impact = calculateImpact(state, event);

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

    // Перегруженный метод для обратной совместимости
    public Mono<Void> recordEvent(EmotionEvent event) {
        return recordEvent(event, null, Map.of());
    }

    private Map<String, Double> calculateImpact(AiEmotionState state, EmotionEvent event) {
        double confidenceDelta = 0, curiosityDelta = 0, fatigueDelta = 0, satisfactionDelta = 0;

        switch (event) {
            case AGENT_SUCCESS -> {
                confidenceDelta = 0.01;
                fatigueDelta = -0.02;
            }
            case AGENT_FAILURE -> {
                confidenceDelta = -0.05;
                fatigueDelta = 0.1;
            }
            case POSITIVE_FEEDBACK -> {
                satisfactionDelta = 0.1;
                confidenceDelta = 0.02;
            }
            case NEGATIVE_FEEDBACK -> {
                satisfactionDelta = -0.15;
                confidenceDelta = -0.03;
            }
            case KNOWLEDGE_GAP -> curiosityDelta = 0.05;
        }

        state.setConfidence(clamp(state.getConfidence() + confidenceDelta));
        state.setCuriosity(clamp(state.getCuriosity() + curiosityDelta));
        state.setFatigue(clamp(state.getFatigue() + fatigueDelta));
        state.setSatisfaction(clamp(state.getSatisfaction() + satisfactionDelta));

        return Map.of("confidence", confidenceDelta, "curiosity", curiosityDelta, "fatigue", fatigueDelta, "satisfaction", satisfactionDelta);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
