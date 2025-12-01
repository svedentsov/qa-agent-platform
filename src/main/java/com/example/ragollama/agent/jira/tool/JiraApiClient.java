package com.example.ragollama.agent.jira.tool;

import com.example.ragollama.agent.config.JiraProperties;
import com.example.ragollama.agent.jira.tool.dto.JiraIssueDto;
import com.example.ragollama.shared.resilience.ResilientExternalClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Клиент для взаимодействия с Jira Cloud REST API.
 * <p>
 * Инкапсулирует логику HTTP-запросов к Jira, используя неблокирующий
 * {@link WebClient}. Все публичные методы защищены механизмами
 * отказоустойчивости Resilience4j (Retry, Circuit Breaker, Timeout).
 */
@Slf4j
@Service
public class JiraApiClient {

    private static final String SERVICE_NAME = "jira";
    private final WebClient webClient;
    private final ResilientExternalClient resilientClient;

    public JiraApiClient(WebClient.Builder webClientBuilder,
                         JiraProperties properties,
                         ResilientExternalClient resilientClient) {
        this.webClient = webClientBuilder
                .baseUrl(properties.baseUrl())
                .defaultHeaders(h -> h.setBasicAuth(properties.apiUser(), properties.apiToken()))
                .build();
        this.resilientClient = resilientClient;
    }

    public Mono<JiraIssueDto> getIssueDetails(String issueKey) {
        log.debug("Запрос деталей для задачи Jira: {}", issueKey);
        Mono<JiraIssueDto> request = webClient.get()
                .uri("/rest/api/3/issue/{issueKey}", issueKey)
                .retrieve()
                .bodyToMono(JiraIssueDto.class);

        return resilientClient.execute(SERVICE_NAME, request)
                .doOnError(e -> log.error("Ошибка при запросе деталей задачи {}: {}", issueKey, e.getMessage()));
    }

    public Mono<Void> postCommentToIssue(String issueKey, String comment) {
        log.info("Публикация комментария в задачу Jira: {}", issueKey);
        Map<String, Object> body = Map.of(
                "body", Map.of(
                        "type", "doc",
                        "version", 1,
                        "content", List.of(Map.of(
                                "type", "paragraph",
                                "content", List.of(Map.of("type", "text", "text", comment))
                        ))
                )
        );

        Mono<Void> request = webClient.post()
                .uri("/rest/api/3/issue/{issueKey}/comment", issueKey)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Void.class);

        return resilientClient.execute(SERVICE_NAME, request)
                .doOnSuccess(v -> log.info("Комментарий успешно опубликован в задаче {}", issueKey))
                .doOnError(e -> log.error("Ошибка публикации комментария: {}", e.getMessage()));
    }
}
