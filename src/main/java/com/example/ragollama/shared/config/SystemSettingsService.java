package com.example.ragollama.shared.config;

import com.example.ragollama.rag.domain.reranking.RerankingProperties;
import com.example.ragollama.rag.retrieval.RetrievalProperties;
import com.example.ragollama.shared.config.domain.SystemSetting;
import com.example.ragollama.shared.config.domain.SystemSettingsRepository;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.llm.LlmRouterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Сервис для управления динамическими настройками.
 * Объединяет статические настройки из application.yml и динамические из БД.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemSettingsService {

    private final SystemSettingsRepository settingsRepository;
    private final AppProperties appProperties;
    // Внедряем специфические конфигурационные бины
    private final LlmRouterService.LlmProperties llmProperties;
    private final RetrievalProperties retrievalProperties;
    private final RerankingProperties rerankingProperties;

    /**
     * Возвращает полную карту настроек (дефолтные + переопределенные).
     */
    public Mono<Map<String, Object>> getAllSettings() {
        return settingsRepository.findAll()
                .collectMap(SystemSetting::getKey, SystemSetting::getValue)
                .map(dbSettings -> {
                    Map<String, Object> merged = new HashMap<>();

                    // 1. Загружаем дефолтные значения из YAML через соответствующие бины
                    // LLM
                    merged.put("app.llm.fallback-model", llmProperties.getFallbackModel());
                    // RAG Retrieval
                    merged.put("app.rag.retrieval.hybrid.vector-search.top-k", String.valueOf(retrievalProperties.hybrid().vectorSearch().topK()));
                    merged.put("app.rag.retrieval.hybrid.vector-search.similarity-threshold", String.valueOf(retrievalProperties.hybrid().vectorSearch().similarityThreshold()));
                    // Context
                    merged.put("app.context.max-tokens", String.valueOf(appProperties.context().maxTokens()));
                    // Reranking
                    merged.put("app.reranking.enabled", String.valueOf(rerankingProperties.enabled()));

                    // 2. Накладываем переопределения из БД
                    dbSettings.forEach(merged::put);

                    return merged;
                });
    }

    /**
     * Обновляет конкретную настройку.
     */
    @Transactional
    public Mono<Void> updateSetting(String key, String value) {
        log.info("Обновление системной настройки: {} = {}", key, value);
        return settingsRepository.findById(key)
                .flatMap(existing -> {
                    existing.setValue(value);
                    return settingsRepository.save(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    SystemSetting newSetting = SystemSetting.builder()
                            .key(key)
                            .value(value)
                            .isNew(true)
                            .build();
                    return settingsRepository.save(newSetting);
                }))
                .then();
    }
}
