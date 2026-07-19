package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.agent.finops.domain.LlmUsageTracker;
import com.svedentsov.qa.consciousness.SystemPromptAdvisor;
import com.svedentsov.qa.rag.embedding.NormalizingEmbeddingModel;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.config.properties.ExecutorProperties;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.LlmGateway;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ResilientLlmExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.ollama.autoconfigure.OllamaEmbeddingProperties;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
@RequiredArgsConstructor
public class AiConfig {
    private final AppProperties appProperties;
    private final ExecutorProperties executorProperties;

    @Bean
    @Primary
    public OllamaApi ollamaApi(
            @Value("${spring.ai.ollama.base-url}") String ollamaBaseUrl
    ) {
        return buildOllamaApi(ollamaBaseUrl);
    }

    @Bean("directOllamaApi")
    public OllamaApi directOllamaApi(
            @Value("${app.ollama.management-base-url:${spring.ai.ollama.base-url}}") String ollamaBaseUrl
    ) {
        return buildOllamaApi(ollamaBaseUrl);
    }

    private OllamaApi buildOllamaApi(String ollamaBaseUrl) {
        var ollamaHttpClientProps = appProperties.httpClient().ollama();
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(appProperties.httpClient().connectTimeout());
        requestFactory.setReadTimeout(ollamaHttpClientProps.responseTimeout());

        var restClientBuilder = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultStatusHandler(new DefaultResponseErrorHandler())
                .requestInterceptor((request, body, execution) -> {
                    if (body.length > 0) {
                        request.getHeaders().setContentLength(body.length);
                    }
                    request.getHeaders().remove("Transfer-Encoding");
                    return execution.execute(request, body);
                });
        var webClientBuilder = WebClient.builder();

        return OllamaApi.builder()
                .baseUrl(ollamaBaseUrl)
                .restClientBuilder(restClientBuilder)
                .webClientBuilder(webClientBuilder)
                .build();
    }

    @Bean
    public OllamaEmbeddingModel directOllamaEmbeddingModel(
            @Qualifier("directOllamaApi") OllamaApi directOllamaApi,
            OllamaEmbeddingProperties properties
    ) {
        return OllamaEmbeddingModel.builder()
                .ollamaApi(directOllamaApi)
                .defaultOptions(properties.getOptions())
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
