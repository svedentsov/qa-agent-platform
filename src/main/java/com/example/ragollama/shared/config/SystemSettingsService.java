package com.example.ragollama.shared.config;

import com.example.ragollama.agent.config.CiProperties;
import com.example.ragollama.agent.config.GitProperties;
import com.example.ragollama.agent.config.JiraProperties;
import com.example.ragollama.crawler.confluence.ConfluenceProperties;
import com.example.ragollama.rag.domain.reranking.RerankingProperties;
import com.example.ragollama.rag.retrieval.RetrievalProperties;
import com.example.ragollama.shared.config.domain.SystemSetting;
import com.example.ragollama.shared.config.domain.SystemSettingsRepository;
import com.example.ragollama.shared.config.properties.AccessibilityScannerProperties;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.llm.LlmRouterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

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
    private final R2dbcProperties r2dbcProperties;

    // Integration properties for UI status display
    private final JiraProperties jiraProperties;
    private final ConfluenceProperties confluenceProperties;
    private final GitProperties gitProperties;
    private final CiProperties ciProperties;
    private final AccessibilityScannerProperties accessibilityProperties;

    // Inject OllamaApi for direct connectivity check
    private final OllamaApi ollamaApi;

    public Mono<Map<String, Object>> getAllSettings() {
        return settingsRepository.findAll()
                .collectMap(SystemSetting::getKey, SystemSetting::getValue)
                .map(dbSettings -> {
                    Map<String, Object> merged = new HashMap<>();

                    // --- Defaults from YAML (Core) ---
                    merged.put("app.llm.fallback-model", llmProperties.getFallbackModel());

                    // === LLM Models Mapping (Capabilities) ===
                    // Прокидываем дефолтные модели для каждой способности из YAML,
                    // чтобы UI знал исходное состояние системы.
                    if (llmProperties.getModels() != null) {
                        llmProperties.getModels().forEach((capability, modelName) -> {
                            String key = "app.llm.models." + capability.name();
                            merged.put(key, modelName);
                        });
                    }

                    // RAG & Retrieval
                    merged.put("app.rag.retrieval.hybrid.vector-search.top-k", String.valueOf(retrievalProperties.hybrid().vectorSearch().topK()));
                    merged.put("app.rag.retrieval.hybrid.vector-search.similarity-threshold", String.valueOf(retrievalProperties.hybrid().vectorSearch().similarityThreshold()));
                    merged.put("app.rag.retrieval.hybrid.alpha", "0.7"); // Default value if not explicitly in properties object
                    merged.put("app.context.max-tokens", String.valueOf(appProperties.context().maxTokens()));
                    merged.put("app.reranking.enabled", String.valueOf(rerankingProperties.enabled()));

                    // Database
                    if (r2dbcProperties.getUrl() != null) {
                        merged.put("spring.r2dbc.url", r2dbcProperties.getUrl());
                    }
                    if (r2dbcProperties.getUsername() != null) {
                        merged.put("spring.r2dbc.username", r2dbcProperties.getUsername());
                    }

                    // --- Integrations (Read-only from YAML for status check) ---
                    merged.put("app.integrations.jira.base-url", jiraProperties.baseUrl());
                    merged.put("app.integrations.confluence.base-url", confluenceProperties.baseUrl());
                    merged.put("app.integrations.git.repository-url", gitProperties.repositoryUrl());
                    merged.put("app.integrations.ci.base-url", ciProperties.baseUrl());
                    merged.put("app.integrations.accessibility-scanner.base-url", accessibilityProperties.baseUrl());

                    // Other integration settings defaults
                    merged.put("app.security.pii-redaction.enabled", "true");
                    merged.put("app.file-storage.max-file-size-mb", "10");

                    // --- DB Overrides ---
                    // Database values overwrite default YAML values
                    dbSettings.forEach(merged::put);

                    return merged;
                });
    }

    @Transactional
    public Mono<Void> updateSetting(String key, String value) {
        log.info("Updating system setting: {} = {}", key, isSensitiveKey(key) ? "********" : value);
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
        log.warn("Performing factory reset of system settings (reverting to YAML defaults).");
        return settingsRepository.deleteAll();
    }

    /**
     * Проверяет доступность LLM (Ollama) путем запроса списка тегов (моделей).
     * Это самая легкая операция.
     */
    public Mono<Void> checkLlmConnectivity() {
        return Mono.fromCallable(() -> {
            // listModels() выполняет GET /api/tags
            // Это блокирующий вызов внутри OllamaApi, поэтому оборачиваем
            ollamaApi.listModels();
            return null;
        }).subscribeOn(Schedulers.boundedElastic()).then();
    }

    private boolean isSensitiveKey(String key) {
        String lowerKey = key.toLowerCase();
        return lowerKey.contains("password") || lowerKey.contains("secret") || lowerKey.contains("token");
    }
}
