package com.example.ragollama.shared.config;

import com.example.ragollama.agent.finops.domain.LlmUsageTracker;
import com.example.ragollama.consciousness.SystemPromptAdvisor;
import com.example.ragollama.rag.embedding.NormalizingEmbeddingModel;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.config.properties.ExecutorProperties;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.LlmGateway;
import com.example.ragollama.shared.llm.LlmRouterService;
import com.example.ragollama.shared.llm.ResilientLlmExecutor;
import lombok.RequiredArgsConstructor;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.util.Timeout;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClient;

@Configuration
@RequiredArgsConstructor
public class AiConfig {
    private final AppProperties appProperties;
    private final ExecutorProperties executorProperties;

    @Bean
    @Primary
    public OllamaApi ollamaApi(@Value("${spring.ai.ollama.base-url}") String ollamaBaseUrl) {
        var ollamaHttpClientProps = appProperties.httpClient().ollama();
        int maxConnections = executorProperties.llm().maxPoolSize() + 50;
        var connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setDefaultMaxPerRoute(maxConnections);
        connectionManager.setMaxTotal(maxConnections);
        var requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.of(appProperties.httpClient().connectTimeout()))
                .setResponseTimeout(Timeout.of(ollamaHttpClientProps.responseTimeout()))
                .build();

        var httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .setConnectionManager(connectionManager)
                .build();

        var requestFactory = new HttpComponentsClientHttpRequestFactory(httpClient);

        var restClientBuilder = RestClient.builder()
                .baseUrl(ollamaBaseUrl)
                .requestFactory(requestFactory)
                .defaultStatusHandler(new DefaultResponseErrorHandler());

        return OllamaApi.builder()
                .restClientBuilder(restClientBuilder)
                .build();
    }

    @Bean
    @Primary
    public EmbeddingModel normalizingEmbeddingModel(OllamaEmbeddingModel ollamaEmbeddingModel) {
        return new NormalizingEmbeddingModel(ollamaEmbeddingModel);
    }

    @Bean
    @Primary
    public ChatClient chatClient(OllamaChatModel ollamaChatModel) {
        return ChatClient.builder(ollamaChatModel).build();
    }

    @Bean
    public LlmClient llmClient(
            LlmGateway llmGateway,
            LlmRouterService llmRouterService,
            ResilientLlmExecutor resilientExecutor,
            SystemPromptAdvisor systemPromptAdvisor,
            LlmUsageTracker usageTracker
    ) {
        return new LlmClient(
                llmGateway,
                llmRouterService,
                resilientExecutor,
                systemPromptAdvisor,
                usageTracker
        );
    }
}
