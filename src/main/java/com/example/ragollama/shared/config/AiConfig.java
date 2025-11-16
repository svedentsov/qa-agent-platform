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
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

/**
 * Конфигурационный класс для централизованного создания и настройки бинов, связанных с AI.
 */
@Configuration
@RequiredArgsConstructor
public class AiConfig {
    private final AppProperties appProperties;

    /**
     * Создает и настраивает централизованный бин OllamaApi, используя полностью
     * неблокирующий WebClient с кастомными таймаутами. Этот бин является
     * фундаментом для всех взаимодействий с Ollama.
     *
     * @param ollamaBaseUrl    Базовый URL сервиса Ollama из конфигурации.
     * @param webClientBuilder Глобальный, предварительно настроенный строитель WebClient.
     * @return Сконфигурированный и готовый к работе экземпляр OllamaApi.
     */
    @Bean
    @Primary
    public OllamaApi ollamaApi(@Value("${spring.ai.ollama.base-url}") String ollamaBaseUrl, WebClient.Builder webClientBuilder) {
        var ollamaHttpClientProps = appProperties.httpClient().ollama();

        // 1. Клонируем глобальный builder, чтобы унаследовать общие настройки (например, кодеки).
        WebClient.Builder ollamaWebClientBuilder = webClientBuilder.clone();

        // 2. Применяем специфичные для Ollama настройки: URL и таймауты.
        HttpClient httpClient = HttpClient.create()
                .responseTimeout(ollamaHttpClientProps.responseTimeout())
                .doOnConnected(conn -> conn
                        .addHandlerLast(new io.netty.handler.timeout.ReadTimeoutHandler(
                                (int) ollamaHttpClientProps.readWriteTimeout().toSeconds(), java.util.concurrent.TimeUnit.SECONDS))
                        .addHandlerLast(new io.netty.handler.timeout.WriteTimeoutHandler(
                                (int) ollamaHttpClientProps.readWriteTimeout().toSeconds(), java.util.concurrent.TimeUnit.SECONDS))
                );

        ollamaWebClientBuilder
                .baseUrl(ollamaBaseUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient));

        // 3. Используем официальный builder OllamaApi, передавая ему настроенный WebClient.Builder.
        return OllamaApi.builder()
                .webClientBuilder(ollamaWebClientBuilder)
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
