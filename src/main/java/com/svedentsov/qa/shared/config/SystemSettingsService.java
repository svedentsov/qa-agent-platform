package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.agent.config.CiProperties;
import com.svedentsov.qa.agent.config.GitProperties;
import com.svedentsov.qa.agent.config.JiraProperties;
import com.svedentsov.qa.crawler.confluence.ConfluenceProperties;
import com.svedentsov.qa.rag.domain.reranking.RerankingProperties;
import com.svedentsov.qa.rag.retrieval.RetrievalProperties;
import com.svedentsov.qa.shared.config.domain.SystemSetting;
import com.svedentsov.qa.shared.config.domain.SystemSettingsRepository;
import com.svedentsov.qa.shared.config.properties.AccessibilityScannerProperties;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.boot.autoconfigure.r2dbc.R2dbcProperties;
import org.springframework.core.env.Environment;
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

    private final JiraProperties jiraProperties;
    private final ConfluenceProperties confluenceProperties;
    private final GitProperties gitProperties;
    private final CiProperties ciProperties;
    private final AccessibilityScannerProperties accessibilityProperties;

    private final OllamaApi ollamaApi;
    private final Environment environment;

    public Mono<Map<String, Object>> getAllSettings() {
        return settingsRepository.findAll()
                .collectMap(SystemSetting::getKey, SystemSetting::getValue)
                .map(dbSettings -> {
                    Map<String, Object> merged = new HashMap<>();

                    merged.put("app.llm.fallback-model", llmProperties.getFallbackModel());

                    if (llmProperties.getModels() != null) {
                        llmProperties.getModels().forEach((capability, modelName) -> {
                            String key = "app.llm.models." + capability.name();
                            merged.put(key, modelName);
                        });
                    }

                    merged.put("app.rag.retrieval.hybrid.vector-search.top-k", String.valueOf(retrievalProperties.hybrid().vectorSearch().topK()));
                    merged.put("app.rag.retrieval.hybrid.vector-search.similarity-threshold", String.valueOf(retrievalProperties.hybrid().vectorSearch().similarityThreshold()));
                    merged.put("app.rag.retrieval.hybrid.alpha", "0.7");
                    merged.put("app.context.max-tokens", String.valueOf(appProperties.context().maxTokens()));
                    merged.put("spring.ai.ollama.chat.options.num-ctx",
                            environment.getProperty("spring.ai.ollama.chat.options.num-ctx", "4096"));
                    merged.put("app.reranking.enabled", String.valueOf(rerankingProperties.enabled()));

                    if (r2dbcProperties.getUrl() != null) {
                        merged.put("spring.r2dbc.url", r2dbcProperties.getUrl());
                    }
                    if (r2dbcProperties.getUsername() != null) {
                        merged.put("spring.r2dbc.username", r2dbcProperties.getUsername());
                    }

                    merged.put("app.integrations.jira.base-url", jiraProperties.baseUrl());
                    merged.put("app.integrations.confluence.base-url", confluenceProperties.baseUrl());
                    merged.put("app.integrations.git.repository-url", gitProperties.repositoryUrl());
                    merged.put("app.integrations.ci.base-url", ciProperties.baseUrl());
                    merged.put("app.integrations.accessibility-scanner.base-url", accessibilityProperties.baseUrl());

                    merged.put("app.security.pii-redaction.enabled", "true");
                    merged.put("app.file-storage.max-file-size-mb", "10");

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

    @Transactional
    public Mono<Void> factoryReset() {
        log.warn("Performing factory reset of system settings (reverting to YAML defaults).");
        return settingsRepository.deleteAll();
    }

    public Mono<Void> checkLlmConnectivity() {
        return Mono.fromCallable(() -> {
            ollamaApi.listModels();
            return null;
        }).subscribeOn(Schedulers.boundedElastic()).then();
    }

    private boolean isSensitiveKey(String key) {
        String lowerKey = key.toLowerCase();
        return lowerKey.contains("password") || lowerKey.contains("secret") || lowerKey.contains("token");
    }
}
