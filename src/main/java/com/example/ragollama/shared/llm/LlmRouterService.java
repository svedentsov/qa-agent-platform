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
     * 1. Настройка в БД (ключ `app.llm.models.<CAPABILITY>`).
     * 2. Настройка в application.yml.
     * 3. Fallback-модель из application.yml.
     *
     * @param capability Требуемый уровень возможностей модели.
     * @return {@link Mono} с именем доступной модели.
     */
    public Mono<String> getModelFor(ModelCapability capability) {
        // Формируем ключ настройки, например: app.llm.models.BALANCED
        String settingKey = "app.llm.models." + capability.name();

        // Значение по умолчанию из YAML
        String defaultModel = llmProperties.getModels().getOrDefault(capability, llmProperties.getFallbackModel());

        return settingsRepository.findById(settingKey)
                .map(SystemSetting::getValue) // 1. Берем из БД
                .defaultIfEmpty(defaultModel) // 2. Или берем дефолт
                .flatMap(targetModel -> validateAndResolve(targetModel, capability));
    }

    private Mono<String> validateAndResolve(String targetModel, ModelCapability capability) {
        String fallbackModel = llmProperties.getFallbackModel();

        return ollamaModelManager.getAvailableModels()
                .flatMap(availableModels -> {
                    // Проверяем, существует ли целевая модель в Ollama
                    if (availableModels.contains(targetModel)) {
                        log.trace("Для '{}' выбрана модель '{}' (доступна).", capability, targetModel);
                        return Mono.just(targetModel);
                    }

                    log.warn("Модель '{}', назначенная для '{}', недоступна в Ollama. Попытка использовать fallback '{}'.",
                            targetModel, capability, fallbackModel);

                    if (availableModels.contains(fallbackModel)) {
                        return Mono.just(fallbackModel);
                    }

                    // Если совсем всё плохо
                    log.error("Критическая ошибка: ни целевая '{}', ни fallback '{}' модели недоступны. Доступные: {}",
                            targetModel, fallbackModel, availableModels);
                    return Mono.error(new IllegalStateException("Нет доступных LLM для обработки запроса. Проверьте настройки Ollama."));
                });
    }

    /**
     * Типобезопасная конфигурация для маппинга возможностей на имена моделей.
     */
    @Getter
    @Setter
    @ConfigurationProperties(prefix = "app.llm")
    public static class LlmProperties {
        private String fallbackModel;
        private Map<ModelCapability, String> models;
    }
}
