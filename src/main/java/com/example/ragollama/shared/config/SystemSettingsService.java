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

@Slf4j
@Service
@RequiredArgsConstructor
public class SystemSettingsService {

    private final SystemSettingsRepository settingsRepository;
    private final AppProperties appProperties;
    private final LlmRouterService.LlmProperties llmProperties;
    private final RetrievalProperties retrievalProperties;
    private final RerankingProperties rerankingProperties;

    public Mono<Map<String, Object>> getAllSettings() {
        return settingsRepository.findAll()
                .collectMap(SystemSetting::getKey, SystemSetting::getValue)
                .map(dbSettings -> {
                    Map<String, Object> merged = new HashMap<>();
                    // Defaults from YAML
                    merged.put("app.llm.fallback-model", llmProperties.getFallbackModel());
                    merged.put("app.rag.retrieval.hybrid.vector-search.top-k", String.valueOf(retrievalProperties.hybrid().vectorSearch().topK()));
                    merged.put("app.rag.retrieval.hybrid.vector-search.similarity-threshold", String.valueOf(retrievalProperties.hybrid().vectorSearch().similarityThreshold()));
                    merged.put("app.context.max-tokens", String.valueOf(appProperties.context().maxTokens()));
                    merged.put("app.reranking.enabled", String.valueOf(rerankingProperties.enabled()));

                    // DB Overrides
                    dbSettings.forEach(merged::put);
                    return merged;
                });
    }

    @Transactional
    public Mono<Void> updateSetting(String key, String value) {
        log.info("Обновление системной настройки: {} = {}", key, value);
        return settingsRepository.findById(key)
                .flatMap(existing -> {
                    existing.setValue(value);
                    return settingsRepository.save(existing);
                })
                .switchIfEmpty(Mono.defer(() -> {
                    SystemSetting newSetting = SystemSetting.builder().key(key).value(value).isNew(true).build();
                    return settingsRepository.save(newSetting);
                }))
                .then();
    }

    /**
     * Сбрасывает все настройки к значениям по умолчанию (удаляет из БД).
     */
    @Transactional
    public Mono<Void> factoryReset() {
        log.warn("Выполняется полный сброс системных настроек к заводским (YAML).");
        return settingsRepository.deleteAll();
    }
}
