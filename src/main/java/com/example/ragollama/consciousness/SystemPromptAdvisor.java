package com.example.ragollama.consciousness;

import com.example.ragollama.shared.config.domain.SystemSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class SystemPromptAdvisor {

    private final SystemSettingsRepository settingsRepository;

    private static final String DEFAULT_SYSTEM_PROMPT =
            "ТЫ — ПОМОЩНИК ПО РАЗРАБОТКЕ ПО. ОТВЕЧАЙ ЧЕТКО, ПРОФЕССИОНАЛЬНО И ПО СУЩЕСТВУ. ИСПОЛЬЗУЙ MARKDOWN.";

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
