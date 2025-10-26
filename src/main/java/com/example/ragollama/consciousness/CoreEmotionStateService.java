package com.example.ragollama.consciousness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

/**
 * Сервис для управления "эмоциональным состоянием" AI.
 * Является центральной точкой для всех компонентов системы, которые влияют
 * на состояние AI или зависят от него, реализуя паттерн "Фасад" для мета-когнитивного ядра.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CoreEmotionStateService {

    private final AiEmotionStateRepository repository;

    @Value("${app.consciousness.personality-id}")
    private String personalityId;

    /**
     * Типы событий, влияющих на состояние AI.
     */
    public enum EmotionEvent {
        AGENT_SUCCESS, AGENT_FAILURE, POSITIVE_FEEDBACK, NEGATIVE_FEEDBACK, KNOWLEDGE_GAP
    }

    /**
     * Асинхронно получает текущее эмоциональное состояние.
     * Если состояние для текущей личности не найдено, оно будет создано с параметрами по умолчанию.
     *
     * @return {@link Mono} с объектом состояния.
     */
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
     * Регистрирует событие и обновляет эмоциональное состояние.
     *
     * @param event Тип произошедшего события.
     * @return {@link Mono}, завершающийся после обновления состояния.
     */
    @Transactional
    public Mono<Void> recordEvent(EmotionEvent event) {
        return repository.findById(personalityId)
                .flatMap(state -> {
                    log.debug("Обновление состояния AI из-за события: {}", event);
                    // Здесь будет логика изменения параметров
                    // Для примера, простая имплементация:
                    switch (event) {
                        case AGENT_SUCCESS -> state.setConfidence(clamp(state.getConfidence() + 0.01));
                        case AGENT_FAILURE -> {
                            state.setConfidence(clamp(state.getConfidence() - 0.05));
                            state.setFatigue(clamp(state.getFatigue() + 0.1));
                        }
                        case POSITIVE_FEEDBACK -> state.setSatisfaction(clamp(state.getSatisfaction() + 0.1));
                        case NEGATIVE_FEEDBACK -> state.setSatisfaction(clamp(state.getSatisfaction() - 0.15));
                        case KNOWLEDGE_GAP -> state.setCuriosity(clamp(state.getCuriosity() + 0.05));
                    }
                    return repository.save(state);
                })
                .then();
    }

    /**
     * Ограничивает значение в диапазоне [0.0, 1.0].
     *
     * @param value Исходное значение.
     * @return Нормализованное значение.
     */
    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
