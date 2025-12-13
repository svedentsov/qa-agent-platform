package com.example.ragollama.crawler.confluence.tool;

import com.example.ragollama.crawler.confluence.tool.dto.ConfluencePageDto;
import com.example.ragollama.crawler.confluence.tool.dto.ConfluenceSearchResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Реактивный клиент для Confluence Cloud REST API v1.
 * Поддерживает пагинацию, CQL-поиск и Resilience-паттерны.
 */
@Slf4j
@Service
public class ConfluenceApiClient {

    private final WebClient.Builder webClientBuilder;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;

    private CircuitBreaker circuitBreaker;
    private Retry retry;

    public ConfluenceApiClient(WebClient.Builder webClientBuilder,
                               CircuitBreakerRegistry circuitBreakerRegistry,
                               RetryRegistry retryRegistry) {
        this.webClientBuilder = webClientBuilder;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
    }

    @PostConstruct
    public void init() {
        // Загружаем настройки из application.yml (resilience4j.instances.confluence)
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("confluence");
        this.retry = retryRegistry.retry("confluence");
    }

    /**
     * Создает WebClient с базовой аутентификацией для конкретного запроса.
     */
    private WebClient createClient(String baseUrl, String username, String token) {
        return webClientBuilder
                .baseUrl(baseUrl)
                .defaultHeaders(h -> h.setBasicAuth(username, token))
                .build();
    }

    /**
     * Выполняет поиск страниц с использованием Confluence Query Language (CQL).
     * Используется для инкрементальной синхронизации.
     *
     * @param cql Строка запроса CQL (например: "space = 'DS' AND lastModified > '2023-01-01'").
     */
    public Flux<ConfluencePageDto> searchPages(String baseUrl, String username, String token, String cql) {
        WebClient client = createClient(baseUrl, username, token);
        String encodedCql = URLEncoder.encode(cql, StandardCharsets.UTF_8);

        // expand:
        // - body.storage: для получения контента в формате XHTML
        // - version: для метаданных версии
        // - space: для информации о пространстве
        // - ancestors: для построения хлебных крошек
        String uri = String.format("/wiki/rest/api/content/search?cql=%s&expand=body.storage,version,space,ancestors&limit=25", encodedCql);

        return fetchPaginated(client, uri, baseUrl);
    }

    /**
     * Скачивает все страницы из пространства (Legacy метод, лучше использовать searchPages).
     */
    public Flux<ConfluencePageDto> fetchPagesInSpace(String baseUrl, String username, String token, String spaceKey) {
        // Конвертируем в CQL для унификации
        String cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);
        return searchPages(baseUrl, username, token, cql);
    }

    /**
     * Получает детальный контент одной страницы по ID.
     */
    public Mono<ConfluencePageDto> getPage(String baseUrl, String username, String token, String pageId) {
        WebClient client = createClient(baseUrl, username, token);
        return client.get()
                .uri("/wiki/rest/api/content/{id}?expand=body.storage,version,space,ancestors", pageId)
                .retrieve()
                .bodyToMono(ConfluencePageDto.class)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker));
    }

    /**
     * Получает список ID всех страниц в пространстве.
     * Используется для Garbage Collection (обнаружения удаленных страниц).
     * Запрашивает минимальный набор полей для скорости.
     */
    public Flux<String> getAllPageIds(String baseUrl, String username, String token, String spaceKey) {
        WebClient client = createClient(baseUrl, username, token);
        String cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);
        String encodedCql = URLEncoder.encode(cql, StandardCharsets.UTF_8);

        // Запрашиваем только id и version (минимальный payload)
        String uri = String.format("/wiki/rest/api/content/search?cql=%s&limit=100&expand=version", encodedCql);

        return fetchPaginated(client, uri, baseUrl)
                .map(ConfluencePageDto::id);
    }

    /**
     * Универсальный метод для обработки пагинации Confluence API.
     * Рекурсивно переходит по ссылкам `_links.next`.
     */
    private Flux<ConfluencePageDto> fetchPaginated(WebClient client, String uri, String baseUrl) {
        return client.get()
                .uri(uri)
                .retrieve()
                .bodyToMono(ConfluenceSearchResponse.class)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .flatMapMany(response -> {
                    Flux<ConfluencePageDto> currentBatch = Flux.fromIterable(response.results());

                    if (response.links() != null && response.links().next() != null) {
                        String nextUrl = response.links().next();
                        log.debug("Confluence API: загрузка следующей страницы: {}", nextUrl);
                        return Flux.concat(currentBatch, fetchPaginated(client, nextUrl, baseUrl));
                    }
                    return currentBatch;
                });
    }
}
