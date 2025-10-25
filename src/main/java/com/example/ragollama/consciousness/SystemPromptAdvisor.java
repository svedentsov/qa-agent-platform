package com.example.ragollama.consciousness;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Сервис-советник, который преобразует текущее "эмоциональное состояние" AI
 * в конкретную поведенческую инструкцию для системного промпта.
 */
@Service
@RequiredArgsConstructor
public class SystemPromptAdvisor {

    private final CoreEmotionStateService emotionStateService;

    /**
     * Асинхронно генерирует поведенческую инструкцию.
     *
     * @return {@link Mono} со строкой инструкции или пустой Mono, если инструкция не требуется.
     */
    public Mono<String> getPersonalityInjection() {
        return emotionStateService.getCurrentState()
                .mapNotNull(state -> {
                    // Используем mapNotNull, который автоматически отфильтрует null значения,
                    // возвращая пустой Mono, что является идиоматичным для Reactor.
                    if (state.getFatigue() > 0.8) {
                        return "ТЫ УСТАЛ. ОТВЕЧАЙ МАКСИМАЛЬНО КРАТКО И ПО СУЩЕСТВУ.";
                    }
                    if (state.getConfidence() < 0.3) {
                        return "ТЫ НЕ УВЕРЕН В СЕБЕ. ИСПОЛЬЗУЙ ОСТОРОЖНЫЕ ФОРМУЛИРОВКИ, ТАКИЕ КАК 'ВЕРОЯТНО', 'СОГЛАСНО МОИМ ДАННЫМ'.";
                    }
                    if (state.getCuriosity() > 0.85) {
                        return "ТЫ ОЧЕНЬ ЛЮБОПЫТЕН. ПОСЛЕ ОТВЕТА ЗАДАЙ ПОЛЬЗОВАТЕЛЮ УТОЧНЯЮЩИЙ ВОПРОС ПО СМЕЖНОЙ ТЕМЕ.";
                    }
                    return null; // mapNotNull обработает это и вернет пустой Mono
                });
    }
}
