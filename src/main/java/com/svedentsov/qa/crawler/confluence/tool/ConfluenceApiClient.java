package com.svedentsov.qa.crawler.confluence.tool;

import com.svedentsov.qa.crawler.confluence.tool.dto.ConfluencePageDto;
import com.svedentsov.qa.crawler.confluence.tool.dto.ConfluenceSearchResponse;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.github.resilience4j.reactor.retry.RetryOperator;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Slf4j
@Service
public class ConfluenceApiClient {

    private final WebClient.Builder webClientBuilder;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryRegistry retryRegistry;
    private final OutboundUriPolicy outboundUriPolicy;

    private CircuitBreaker circuitBreaker;
    private Retry retry;

    private static final int MAX_IN_MEMORY_SIZE = 16 * 1024 * 1024;

    public ConfluenceApiClient(WebClient.Builder webClientBuilder,
                               CircuitBreakerRegistry circuitBreakerRegistry,
                               RetryRegistry retryRegistry,
                               OutboundUriPolicy outboundUriPolicy) {
        this.webClientBuilder = webClientBuilder;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
        this.retryRegistry = retryRegistry;
        this.outboundUriPolicy = outboundUriPolicy;
    }

    @PostConstruct
    public void init() {
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("confluence");
        this.retry = retryRegistry.retry("confluence");
    }

    private WebClient createClient(URI baseUri, String username, String token) {
        String cleanBaseUrl = baseUri.toString();
        if (cleanBaseUrl.endsWith("/")) {
            cleanBaseUrl = cleanBaseUrl.substring(0, cleanBaseUrl.length() - 1);
        }
        if (cleanBaseUrl.endsWith("/wiki")) {
            cleanBaseUrl = cleanBaseUrl.substring(0, cleanBaseUrl.length() - 5);
        }

        String authString = username + ":" + token;
        String authHeader = "Basic " + Base64.getEncoder().encodeToString(authString.getBytes(StandardCharsets.UTF_8));

        return webClientBuilder
                .baseUrl(cleanBaseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.AUTHORIZATION, authHeader)
                .defaultHeader(HttpHeaders.USER_AGENT, "RAG-Crawler/1.0")
                .defaultHeader("X-Atlassian-Token", "no-check")
                .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(MAX_IN_MEMORY_SIZE))
                .build();
    }

    public Flux<ConfluencePageDto> searchPages(String baseUrl, String username, String token, String cql) {
        return outboundUriPolicy.requireAllowed(baseUrl, "Confluence base URL")
                .flatMapMany(baseUri -> {
                    WebClient client = createClient(baseUri, username, token);
                    return fetchPaginated(client, baseUri, uriBuilder -> uriBuilder
                            .path("/wiki/rest/api/content/search")
                            .queryParam("cql", cql)
                            .queryParam("expand", "body.storage,version,space,ancestors")
                            .queryParam("limit", 25)
                            .build());
                });
    }

    public Flux<ConfluencePageDto> fetchPagesInSpace(String baseUrl, String username, String token, String spaceKey) {
        String cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);
        return searchPages(baseUrl, username, token, cql);
    }

    public Mono<ConfluencePageDto> getPage(String baseUrl, String username, String token, String pageId) {
        return outboundUriPolicy.requireAllowed(baseUrl, "Confluence base URL")
                .flatMap(baseUri -> createClient(baseUri, username, token)
                        .get()
                        .uri(uriBuilder -> uriBuilder
                                .path("/wiki/rest/api/content/{id}")
                                .queryParam("expand", "body.storage,version,space,ancestors")
                                .build(pageId))
                        .retrieve()
                        .bodyToMono(ConfluencePageDto.class)
                        .transformDeferred(RetryOperator.of(retry))
                        .transformDeferred(CircuitBreakerOperator.of(circuitBreaker)));
    }

    public Flux<String> getAllPageIds(String baseUrl, String username, String token, String spaceKey) {
        String cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);

        return outboundUriPolicy.requireAllowed(baseUrl, "Confluence base URL")
                .flatMapMany(baseUri -> fetchPaginated(
                        createClient(baseUri, username, token),
                        baseUri,
                        uriBuilder -> uriBuilder
                                .path("/wiki/rest/api/content/search")
                                .queryParam("cql", cql)
                                .queryParam("limit", 100)
                                .queryParam("expand", "version")
                                .build()
                ))
                .map(ConfluencePageDto::id);
    }

    private Flux<ConfluencePageDto> fetchPaginated(
            WebClient client,
            URI baseUri,
            java.util.function.Function<org.springframework.web.util.UriBuilder, URI> uriFunction
    ) {
        return client.get()
                .uri(uriFunction)
                .exchangeToMono(response -> {
                    if (response.statusCode().isError()) {
                        if (response.statusCode().value() == 403) {
                            return response.releaseBody().then(Mono.error(new RuntimeException("403 Forbidden. Проверьте Email и API Token.")));
                        }
                        if (response.statusCode().value() == 400) {
                            return response.bodyToMono(String.class).flatMap(body ->
                                    Mono.error(new RuntimeException("400 Bad Request от Confluence. Тело ответа: " + body))
                            );
                        }
                        return response.createException().flatMap(Mono::error);
                    }
                    return response.bodyToMono(ConfluenceSearchResponse.class);
                })
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker))
                .flatMapMany(response -> {
                    Flux<ConfluencePageDto> currentBatch = Flux.fromIterable(response.results());

                    if (response.links() != null && response.links().next() != null) {
                        String nextUrl = response.links().next();

                        return Flux.concat(currentBatch, fetchPaginatedUrlString(client, baseUri, nextUrl));
                    }
                    return currentBatch;
                });
    }

    private Flux<ConfluencePageDto> fetchPaginatedUrlString(WebClient client, URI baseUri, String uriStr) {
        return Mono.fromCallable(() -> outboundUriPolicy.requireSameOrigin(
                        baseUri,
                        uriStr,
                        "Confluence pagination"
                ))
                .flatMap(uri -> client.get()
                .uri(uri)
                .retrieve()
                .bodyToMono(ConfluenceSearchResponse.class)
                .transformDeferred(RetryOperator.of(retry))
                .transformDeferred(CircuitBreakerOperator.of(circuitBreaker)))
                .flatMapMany(response -> {
                    Flux<ConfluencePageDto> currentBatch = Flux.fromIterable(response.results());
                    if (response.links() != null && response.links().next() != null) {
                        return Flux.concat(
                                currentBatch,
                                fetchPaginatedUrlString(client, baseUri, response.links().next())
                        );
                    }
                    return currentBatch;
                });
    }
}
