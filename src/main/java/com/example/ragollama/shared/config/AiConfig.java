package com.example.ragollama.shared.config;

import com.example.ragollama.agent.finops.domain.LlmUsageTracker;
import com.example.ragollama.consciousness.SystemPromptAdvisor;
import com.example.ragollama.rag.embedding.NormalizingEmbeddingModel;
import com.example.ragollama.shared.config.properties.AppProperties;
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

/**
 * Конфигурационный класс для централизованного создания и настройки бинов, связанных с AI.
 */
@Configuration
@RequiredArgsConstructor
public class AiConfig {
    private final AppProperties appProperties;

    /**
     * Создает и настраивает централизованный бин OllamaApi с кастомными таймаутами и пулом соединений.
     * Этот бин является фундаментом для всех взаимодействий с Ollama.
     *
     * @param ollamaBaseUrl Базовый URL сервиса Ollama.
     * @return Сконфигурированный экземпляр OllamaApi.
     */
    @Bean
    @Primary
    public OllamaApi ollamaApi(@Value("${spring.ai.ollama.base-url}") String ollamaBaseUrl) {
        var ollamaHttpClientProps = appProperties.httpClient().ollama();
        var requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.of(appProperties.httpClient().connectTimeout()))
                .setResponseTimeout(Timeout.of(ollamaHttpClientProps.responseTimeout()))
                .build();

        var connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setDefaultMaxPerRoute(100);
        connectionManager.setMaxTotal(200);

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

    /**
     * Создает бин EmbeddingModel с добавлением L2-нормализации.
     *
     * @param ollamaEmbeddingModel Стандартная реализация от Spring AI.
     * @return Декорированная модель, которая автоматически нормализует все векторы.
     */
    @Bean
    @Primary
    public EmbeddingModel normalizingEmbeddingModel(OllamaEmbeddingModel ollamaEmbeddingModel) {
        return new NormalizingEmbeddingModel(ollamaEmbeddingModel);
    }

    /**
     * Предоставляет стандартный ChatClient для компонентов, которые могут его использовать.
     *
     * @param ollamaChatModel Основная модель чата.
     * @return Бин ChatClient.
     */
    @Bean
    @Primary
    public ChatClient chatClient(OllamaChatModel ollamaChatModel) {
        return ChatClient.builder(ollamaChatModel).build();
    }

    /**
     * Создает и предоставляет наш кастомный фасад {@link LlmClient}, который является
     * единой точкой входа для всех LLM-вызовов в приложении.
     *
     * @param llmGateway          Низкоуровневый шлюз для прямого вызова LLM.
     * @param llmRouterService    Сервис-роутер для выбора оптимальной модели.
     * @param resilientExecutor   Декоратор для обеспечения отказоустойчивости.
     * @param systemPromptAdvisor Сервис для динамического внедрения "личности" в промпты.
     * @param usageTracker        Сервис для асинхронной записи использования токенов.
     * @return Полностью сконфигурированный и готовый к использованию {@link LlmClient}.
     */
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
