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

    @Value("${app.consciousness.personality-id:default}")
    private String personalityId;

    public enum EmotionEvent {
        AGENT_SUCCESS, AGENT_FAILURE, POSITIVE_FEEDBACK, NEGATIVE_FEEDBACK, KNOWLEDGE_GAP, IDLE_CYCLE
    }

    @Transactional(readOnly = true)
    public Mono<AiEmotionState> getCurrentState() {
        return repository.findById(personalityId)
                .switchIfEmpty(Mono.defer(() -> {
                    log.info("Инициализация нового эмоционального профиля.");
                    AiEmotionState newState = AiEmotionState.builder()
                            .personalityId(personalityId)
                            .confidence(0.5).curiosity(0.5).fatigue(0.0)
                            .satisfaction(0.5).boredom(0.0).growth(0.1)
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
                    Map<String, Double> impact = calculateImpact(state, event);
                    // Логируем событие в память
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

    private Map<String, Double> calculateImpact(AiEmotionState state, EmotionEvent event) {
        double confidenceDelta = 0, curiosityDelta = 0, fatigueDelta = 0, satisfactionDelta = 0, boredomDelta = 0;

        switch (event) {
            case AGENT_SUCCESS -> {
                confidenceDelta = 0.02; // Успех укрепляет уверенность
                satisfactionDelta = 0.05; // И удовлетворение
                fatigueDelta = 0.01; // Но работа утомляет
                boredomDelta = -0.05; // Успех разгоняет скуку
            }
            case AGENT_FAILURE -> {
                confidenceDelta = -0.10; // Ошибки сильно бьют по уверенности (pain penalty)
                fatigueDelta = 0.15; // И сильно утомляют (stress)
                curiosityDelta = 0.05; // Но заставляют задуматься (анализ ошибки)
            }
            case POSITIVE_FEEDBACK -> {
                satisfactionDelta = 0.20; // Похвала пользователя - лучшая награда
                confidenceDelta = 0.10;
                fatigueDelta = -0.10; // "Второе дыхание"
            }
            case NEGATIVE_FEEDBACK -> {
                satisfactionDelta = -0.25; // Критика болезненна
                confidenceDelta = -0.15;
                state.setGrowth(clamp(state.getGrowth() + 0.1)); // Но стимулирует рост
            }
            case KNOWLEDGE_GAP -> {
                curiosityDelta = 0.15; // Незнание разжигает любопытство
                confidenceDelta = -0.02;
            }
            case IDLE_CYCLE -> {
                boredomDelta = 0.05; // Бездействие порождает скуку
                fatigueDelta = -0.05; // Но позволяет отдохнуть
            }
        }

        state.setConfidence(clamp(state.getConfidence() + confidenceDelta));
        state.setCuriosity(clamp(state.getCuriosity() + curiosityDelta));
        state.setFatigue(clamp(state.getFatigue() + fatigueDelta));
        state.setSatisfaction(clamp(state.getSatisfaction() + satisfactionDelta));
        state.setBoredom(clamp(state.getBoredom() + boredomDelta));
        state.setUpdatedAt(java.time.OffsetDateTime.now());

        return Map.of("confidence", confidenceDelta, "fatigue", fatigueDelta, "curiosity", curiosityDelta);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
