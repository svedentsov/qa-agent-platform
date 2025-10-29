package com.example.ragollama.shared.config;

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
     * Переопределяет стандартный бин OllamaApi, чтобы внедрить `RestClient` с
     * настроенными под долгие LLM-запросы таймаутами.
     *
     * @param ollamaBaseUrl URL-адрес Ollama из конфигурации.
     * @return Сконфигурированный {@link OllamaApi}.
     */
    @Bean
    @Primary
    public OllamaApi ollamaApi(@Value("${spring.ai.ollama.base-url}") String ollamaBaseUrl) {
        // Настраиваем таймауты. 30 минут - более чем достаточно для большинства моделей.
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

        // Создаем строитель RestClient, который будет передан в OllamaApi.Builder
        var restClientBuilder = RestClient.builder()
                .baseUrl(ollamaBaseUrl)
                .requestFactory(requestFactory)
                .defaultStatusHandler(new DefaultResponseErrorHandler());

        // Используем официальный Builder для OllamaApi и передаем ему наш кастомный строитель
        return OllamaApi.builder()
                .restClientBuilder(restClientBuilder)
                .build();
    }

    /**
     * Создает бин EmbeddingModel-декоратора, который добавляет L2-нормализацию
     * ко всем сгенерированным векторам для улучшения качества косинусного сходства.
     *
     * @param ollamaEmbeddingModel Стандартный бин, предоставляемый Spring AI.
     * @return Декоратор, который будет использоваться в приложении как основная EmbeddingModel.
     */
    @Bean
    @Primary
    public EmbeddingModel normalizingEmbeddingModel(OllamaEmbeddingModel ollamaEmbeddingModel) {
        return new NormalizingEmbeddingModel(ollamaEmbeddingModel);
    }

    /**
     * Предоставляет основной бин {@link ChatClient} для использования в приложении.
     *
     * @param ollamaChatModel Модель чата, автоматически сконфигурированная Spring AI.
     * @return Готовый к использованию {@link ChatClient}.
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
     * @return Полностью сконфигурированный и готовый к использованию {@link LlmClient}.
     */
    @Bean
    public LlmClient llmClient(
            LlmGateway llmGateway,
            LlmRouterService llmRouterService,
            ResilientLlmExecutor resilientExecutor,
            SystemPromptAdvisor systemPromptAdvisor
    ) {
        return new LlmClient(
                llmGateway,
                llmRouterService,
                resilientExecutor,
                systemPromptAdvisor
        );
    }
}
