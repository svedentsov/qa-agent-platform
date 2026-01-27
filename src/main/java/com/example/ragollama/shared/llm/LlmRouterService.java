package com.example.ragollama.shared.llm;

import com.example.ragollama.shared.config.domain.SystemSetting;
import com.example.ragollama.shared.config.domain.SystemSettingsRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Сервис-роутер, отвечающий за интеллектуальный выбор LLM.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmRouterService {

    private final LlmProperties llmProperties;
    private final OllamaModelManager ollamaModelManager;
    private final SystemSettingsRepository settingsRepository;

    /**
     * Асинхронно выбирает наиболее подходящую и доступную модель.
     * <p>
     * Порядок разрешения:
     * 1. Настройка в БД.
     * 2. Настройка в YAML.
     * 3. Fallback из YAML.
     * 4. <b>Emergency:</b> Любая доступная модель в Ollama.
     */
    public Mono<String> getModelFor(ModelCapability capability) {
        String settingKey = "app.llm.models." + capability.name();
        String defaultModel = llmProperties.getModels().getOrDefault(capability, llmProperties.getFallbackModel());

        return settingsRepository.findById(settingKey)
                .map(SystemSetting::getValue)
                .defaultIfEmpty(defaultModel)
                .flatMap(targetModel -> validateAndResolve(targetModel, capability));
    }

    private Mono<String> validateAndResolve(String targetModel, ModelCapability capability) {
        String fallbackModel = llmProperties.getFallbackModel();

        return ollamaModelManager.getAvailableModels()
                .flatMap(availableModels -> {
                    // 1. Точное совпадение целевой модели
                    if (availableModels.contains(targetModel)) {
                        return Mono.just(targetModel);
                    }

                    // 2. Нечеткое совпадение (например, настройка "llama3", а в Ollama "llama3:latest")
                    String partialMatch = availableModels.stream()
                            .filter(m -> m.startsWith(targetModel + ":"))
                            .findFirst()
                            .orElse(null);

                    if (partialMatch != null) {
                        log.debug("Найдено нечеткое совпадение модели: '{}' -> '{}'", targetModel, partialMatch);
                        return Mono.just(partialMatch);
                    }

                    log.warn("Модель '{}' (для '{}') недоступна. Попытка fallback: '{}'.",
                            targetModel, capability, fallbackModel);

                    // 3. Fallback модель
                    if (availableModels.contains(fallbackModel)) {
                        return Mono.just(fallbackModel);
                    }

                    // 4. Emergency Mode (Аварийный режим)
                    // Если у нас есть хоть какие-то модели, берем первую попавшуюся, чтобы не валить приложение 500-й ошибкой.
                    if (!availableModels.isEmpty()) {
                        String emergencyModel = availableModels.iterator().next();
                        log.warn("!!! EMERGENCY MODE !!! Ни целевая '{}', ни fallback '{}' не найдены. " +
                                        "Используется первая доступная модель: '{}'. Пожалуйста, настройте модели в UI.",
                                targetModel, fallbackModel, emergencyModel);
                        return Mono.just(emergencyModel);
                    }

                    // 5. Полный крах (Ollama пуста или недоступна)
                    log.error("Критическая ошибка: в Ollama нет доступных моделей. Target: {}, Fallback: {}",
                            targetModel, fallbackModel);
                    return Mono.error(new IllegalStateException("Нет доступных LLM моделей. Пожалуйста, скачайте модель через меню 'Модели'."));
                });
    }

    @Getter
    @Setter
    @ConfigurationProperties(prefix = "app.llm")
    public static class LlmProperties {
        private String fallbackModel;
        private Map<ModelCapability, String> models;
    }
}
