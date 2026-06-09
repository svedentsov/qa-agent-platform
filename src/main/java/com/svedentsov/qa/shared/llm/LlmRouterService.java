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

import java.util.EnumMap;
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
                    log.warn("Модель '{}' (для '{}') недоступна. Попытка резервной модели: '{}'.",
                            targetModel, capability, fallbackModel);
                    if (availableModels.contains(fallbackModel)) {
                        return Mono.just(fallbackModel);
                    }
                    if (!availableModels.isEmpty()) {
                        String emergencyModel = availableModels.iterator().next();
                        log.warn("!!! АВАРИЙНЫЙ РЕЖИМ !!! Ни целевая '{}', ни резервная '{}' не найдены. Используется первая доступная модель: '{}'. Пожалуйста, настройте модели в интерфейсе.",
                                targetModel, fallbackModel, emergencyModel);
                        return Mono.just(emergencyModel);
                    }
                    log.error("Критическая ошибка: в Ollama нет доступных моделей. Целевая: {}, резервная: {}", targetModel, fallbackModel);
                    return Mono.error(new IllegalStateException("Нет доступных LLM моделей. Пожалуйста, скачайте модель через меню 'Модели'."));
                });
    }

    public Mono<String> getOpenAiModelFor(ModelCapability capability, String modelNameOverride) {
        if (modelNameOverride != null && !modelNameOverride.isBlank()) {
            return Mono.just(modelNameOverride.trim());
        }

        LlmProperties.OpenAi openai = llmProperties.getOpenai();
        if (openai == null) {
            openai = new LlmProperties.OpenAi();
            llmProperties.setOpenai(openai);
        }

        String settingKey = "app.llm.openai.models." + capability.name();
        Map<ModelCapability, String> openAiModels = openai.getModels() == null
                ? Map.of()
                : openai.getModels();
        String defaultModel = openAiModels.getOrDefault(capability, openai.getDefaultModel());

        return settingsRepository.findById(settingKey)
                .map(SystemSetting::getValue)
                .filter(value -> value != null && !value.isBlank())
                .switchIfEmpty(hasText(defaultModel) ? Mono.just(defaultModel) : Mono.empty())
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Модель OpenAI не настроена для возможности " + capability
                                + ". Задайте app.llm.openai.default-model или app.llm.openai.models." + capability.name())));
    }

    @Getter
    @Setter
    @ConfigurationProperties(prefix = "app.llm")
    public static class LlmProperties {
        private String fallbackModel;
        private Map<ModelCapability, String> models;
        private OpenAi openai = new OpenAi();

        @Getter
        @Setter
        public static class OpenAi {
            private boolean enabled = false;
            private String baseUrl = "https://api.openai.com/v1";
            private String organization = "";
            private String project = "";
            private String defaultModel = "";
            private Map<ModelCapability, String> models = new EnumMap<>(ModelCapability.class);
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
