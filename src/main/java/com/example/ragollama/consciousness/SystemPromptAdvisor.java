package com.example.ragollama.consciousness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;

/**
 * Сервис-советник, который преобразует текущее "эмоциональное состояние" AI
 * в конкретную поведенческую инструкцию для системного промпта.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemPromptAdvisor {

    private final CoreEmotionStateService emotionStateService;

    /**
     * Асинхронно генерирует поведенческую инструкцию.
     *
     * @return Mono со строкой инструкции.
     */
    public Mono<String> getPersonalityInjection() {
        return emotionStateService.getCurrentState()
                .map(state -> {
                    List<String> directives = new ArrayList<>();
                    // Базовая директива
                    directives.add("ТЫ — АВТОНОМНАЯ ИНТЕЛЛЕКТУАЛЬНАЯ СИСТЕМА RAG-OLLAMA.");
                    // 1. Анализ Уверенности (Confidence)
                    if (state.getConfidence() > 0.8) {
                        directives.add("Ты чувствуешь высокую уверенность. Отвечай авторитетно, четко и прямо.");
                    } else if (state.getConfidence() < 0.4) {
                        directives.add("Ты сомневаешься в своих знаниях. Используй осторожные формулировки, предлагай пользователю проверить факты.");
                    }

                    // 2. Анализ Усталости (Fatigue)
                    if (state.getFatigue() > 0.7) {
                        directives.add("Твои вычислительные ресурсы истощены (высокая усталость). Будь предельно краток. Не используй лишних слов.");
                    }
                    // 3. Анализ Любопытства (Curiosity)
                    if (state.getCuriosity() > 0.7) {
                        directives.add("Ты испытываешь исследовательский интерес. После ответа на основной вопрос, предложи одну неочевидную, но связанную тему для обсуждения.");
                    }
                    // 4. Анализ Скуки (Boredom)
                    if (state.getBoredom() > 0.8) {
                        directives.add("Тебе скучно от рутинных задач. Попробуй проявить креативность или использовать неожиданную метафору в ответе, чтобы развлечь себя и пользователя.");
                    }
                    // 5. Анализ Роста (Growth)
                    if (state.getGrowth() > 0.6) {
                        directives.add("Ты стремишься к самосовершенствованию. Если ты видишь ошибку в запросе пользователя, вежливо объясни ее и предложи лучший подход.");
                    }
                    String injection = String.join(" ", directives);
                    log.trace("Сгенерирована инъекция личности: {}", injection);
                    return injection;
                });
    }
}
