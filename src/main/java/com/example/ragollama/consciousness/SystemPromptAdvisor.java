package com.example.ragollama.consciousness;

import com.example.ragollama.shared.config.domain.SystemSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Сервис, предоставляющий системную инструкцию (System Prompt) для LLM.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemPromptAdvisor {

    private final SystemSettingsRepository settingsRepository;

    // Дефолтная инструкция, если в БД ничего нет
    private static final String DEFAULT_SYSTEM_PROMPT =
            "ТЫ — ПОМОЩНИК ПО РАЗРАБОТКЕ ПО. ОТВЕЧАЙ ЧЕТКО, ПРОФЕССИОНАЛЬНО И ПО СУЩЕСТВУ. ИСПОЛЬЗУЙ MARKDOWN.";

    /**
     * Возвращает актуальную системную инструкцию.
     *
     * @return Mono со строкой инструкции.
     */
    public Mono<String> getPersonalityInjection() {
        return settingsRepository.findById("app.prompt.system-message")
                .map(setting -> {
                    String customPrompt = setting.getValue();
                    if (customPrompt != null && !customPrompt.isBlank()) {
                        return customPrompt;
                    }
                    return DEFAULT_SYSTEM_PROMPT;
                })
                .defaultIfEmpty(DEFAULT_SYSTEM_PROMPT);
    }
}
