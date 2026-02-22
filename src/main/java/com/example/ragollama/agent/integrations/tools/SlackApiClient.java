package com.example.ragollama.agent.integrations.tools;

import com.example.ragollama.agent.integrations.model.SlackMessage;
import com.example.ragollama.agent.integrations.model.SlackNotificationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Клиент для взаимодействия со Slack API.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SlackApiClient {

    @Value("${integrations.slack.bot-token:}")
    private String botToken;

    @Value("${integrations.slack.base-url:https://slack.com/api}")
    private String baseUrl;

    private final WebClient.Builder webClientBuilder;

    /**
     * Отправляет сообщение в Slack.
     *
     * @param message сообщение для отправки
     * @return результат отправки
     */
    public Mono<SlackNotificationResult> sendMessage(SlackMessage message) {
        log.debug("Отправка сообщения в Slack: userId={}, channel={}", message.getUserId(), message.getChannel());

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + botToken)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();

        Map<String, Object> requestBody = buildRequestBody(message);

        return webClient.post()
                .uri("/chat.postMessage")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(Map.class)
                .map(response -> parseResponse(response, message))
                .onErrorResume(error -> {
                    log.error("Ошибка при отправке сообщения в Slack: {}", error.getMessage());
                    return Mono.just(SlackNotificationResult.builder()
                            .success(false)
                            .errorMessage(error.getMessage())
                            .build());
                });
    }

    /**
     * Отправляет прямое сообщение пользователю.
     *
     * @param userId  ID пользователя
     * @param text    текст сообщения
     * @return результат отправки
     */
    public Mono<SlackNotificationResult> sendDirectMessage(String userId, String text) {
        return openConversation(userId)
                .flatMap(channel -> {
                    SlackMessage message = SlackMessage.builder()
                            .channel(channel)
                            .text(text)
                            .build();
                    return sendMessage(message);
                });
    }

    /**
     * Открывает conversation с пользователем для отправки прямого сообщения.
     *
     * @param userId ID пользователя
     * @return ID канала
     */
    private Mono<String> openConversation(String userId) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + botToken)
                .build();

        return webClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/conversations.open")
                        .queryParam("users", userId)
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .map(response -> {
                    Map<String, Object> channel = (Map<String, Object>) response.get("channel");
                    return (String) channel.get("id");
                });
    }

    /**
     * Получает информацию о пользователе.
     *
     * @param userId ID пользователя
     * @return информация о пользователе
     */
    public Mono<Map<String, Object>> getUserInfo(String userId) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + botToken)
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/users.info")
                        .queryParam("user", userId)
                        .build())
                .retrieve()
                .bodyToMono(Map.class)
                .map(response -> (Map<String, Object>) response.get("user"));
    }

    /**
     * Формирует тело запроса для отправки сообщения.
     */
    private Map<String, Object> buildRequestBody(SlackMessage message) {
        Map<String, Object> body = new java.util.HashMap<>();
        
        if (message.getChannel() != null) {
            body.put("channel", message.getChannel());
        } else if (message.getUserId() != null) {
            body.put("channel", message.getUserId());
        }
        
        body.put("text", message.getText());
        
        if (message.getBlocks() != null) {
            body.put("blocks", message.getBlocks());
        }
        
        if (message.getAttachments() != null) {
            body.put("attachments", message.getAttachments());
        }
        
        if (message.getUsername() != null) {
            body.put("username", message.getUsername());
        }
        
        if (message.getIconUrl() != null) {
            body.put("icon_url", message.getIconUrl());
        }
        
        if (message.getIconEmoji() != null) {
            body.put("icon_emoji", message.getIconEmoji());
        }
        
        if (message.getUnfurlLinks() != null) {
            body.put("unfurl_links", message.getUnfurlLinks());
        }
        
        if (message.getUnfurlMedia() != null) {
            body.put("unfurl_media", message.getUnfurlMedia());
        }
        
        return body;
    }

    /**
     * Парсит ответ от Slack API.
     */
    private SlackNotificationResult parseResponse(Map<String, Object> response, SlackMessage message) {
        boolean ok = Boolean.TRUE.equals(response.get("ok"));
        
        if (ok) {
            return SlackNotificationResult.builder()
                    .success(true)
                    .messageId((String) response.get("ts"))
                    .channel((String) response.get("channel"))
                    .timestamp((String) response.get("ts"))
                    .text(message.getText())
                    .build();
        } else {
            return SlackNotificationResult.builder()
                    .success(false)
                    .errorMessage((String) response.get("error"))
                    .build();
        }
    }
}