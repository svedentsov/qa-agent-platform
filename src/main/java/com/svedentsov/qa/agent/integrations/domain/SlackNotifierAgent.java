package com.svedentsov.qa.agent.integrations.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.integrations.model.SlackMessage;
import com.svedentsov.qa.agent.integrations.tools.SlackApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * L2 Tool Agent для отправки уведомлений в Slack.
 * Отправляет личные сообщения пользователям через Slack API.
 */
@Slf4j
@Component
@Toolbox(name = "CommunicationTools", description = "Инструменты для коммуникации и уведомлений: Slack, email и др.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INTEGRATIONS, tags = {"slack", "notifications", "messaging", "communication"})
@RequiredArgsConstructor
public class SlackNotifierAgent implements ToolAgent {

    public static final String USER_ID_KEY = "userId";
    public static final String MESSAGE_KEY = "message";
    public static final String CHANNEL_KEY = "channel";
    public static final String BLOCKS_KEY = "blocks";

    private final SlackApiClient slackApiClient;

    @Override
    public String getName() {
        return "slack-notifier";
    }

    @Override
    public String getDescription() {
        return "Отправляет личное сообщение пользователю в Slack.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey(USER_ID_KEY) && payload.containsKey(MESSAGE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String userId = (String) payload.get(USER_ID_KEY);
        String message = (String) payload.get(MESSAGE_KEY);
        String channel = (String) payload.get(CHANNEL_KEY);

        if (isDryRun(payload)) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: Slack notification was not sent.",
                    Map.of(
                            "dryRun", true,
                            "userId", userId,
                            "channel", channel != null ? channel : "",
                            "messagePreview", message
                    )
            ));
        }

        log.info("SlackNotifierAgent: отправка сообщения пользователю {} в канал {}", userId, channel);

        SlackMessage slackMessage = SlackMessage.builder()
                .userId(userId)
                .channel(channel)
                .text(message)
                .blocks((String) payload.get(BLOCKS_KEY))
                .build();

        String source = slackApiClient.resolveDeliverySource(slackMessage);
        return slackApiClient.sendMessage(slackMessage)
                .map(result -> {
                    if (!result.isSuccess()) {
                        String error = result.getErrorMessage() == null ? "Slack API returned success=false" : result.getErrorMessage();
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.FAILURE,
                                "Slack notification failed: source=" + source + ", error=" + error,
                                Map.of("source", source, "error", error, "userId", userId)
                        );
                    }
                    String deliveredChannel = result.getChannel() == null ? "" : result.getChannel();
                    String summary = String.format("Slack notification delivered: source=%s, userId=%s, channel=%s, messageId=%s, timestamp=%s",
                            source, userId, deliveredChannel, result.getMessageId(), result.getTimestamp());
                    log.info(summary);

                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("source", source);
                    details.put("userId", userId);
                    details.put("channel", deliveredChannel);
                    details.put("messageId", result.getMessageId());
                    details.put("timestamp", result.getTimestamp());
                    details.put("messagePreview", message);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            details
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка отправки Slack сообщения: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка отправки сообщения: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
