package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.config.domain.SystemSetting;
import com.svedentsov.qa.shared.config.domain.SystemSettingsRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class LlmRouterService {

    private final LlmProperties llmProperties;
    private final OllamaModelManager ollamaModelManager;
    private final SystemSettingsRepository settingsRepository;

    public Mono<String> getModelFor(ModelCapability capability) {
        return getModelFor(capability, null);
    }

    public Mono<String> getModelFor(ModelCapability capability, String modelNameOverride) {
        if (modelNameOverride != null && !modelNameOverride.isBlank()) {
            return validateAndResolve(modelNameOverride.trim(), capability);
        }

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
                    if (availableModels.contains(targetModel)) {
                        return Mono.just(targetModel);
                    }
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
                    if (availableModels.contains(fallbackModel)) {
                        return Mono.just(fallbackModel);
                    }
                    if (!availableModels.isEmpty()) {
                        String emergencyModel = availableModels.iterator().next();
                        log.warn("!!! EMERGENCY MODE !!! Ни целевая '{}', ни fallback '{}' не найдены. Используется первая доступная модель: '{}'. Пожалуйста, настройте модели в UI.",
                                targetModel, fallbackModel, emergencyModel);
                        return Mono.just(emergencyModel);
                    }
                    log.error("Критическая ошибка: в Ollama нет доступных моделей. Target: {}, Fallback: {}", targetModel, fallbackModel);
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
