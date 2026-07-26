package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AlertNotification;
import com.svedentsov.qa.agentops.domain.alerting.repository.AlertNotificationRepository;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOpsAlertNotificationService {

    private final AlertNotificationRepository notificationRepository;
    private final WebClient.Builder webClientBuilder;
    private final OutboundUriPolicy outboundUriPolicy;

    public Mono<Void> notifyInitial(AgentAlert alert) {
        return notifyTargets(alert, targets(alert.getNotificationChannels()), "initial");
    }

    public Mono<Void> notifyTargets(AgentAlert alert, Collection<String> targets, String reason) {
        List<String> normalizedTargets = targets == null
                ? List.of()
                : targets.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
        if (normalizedTargets.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(normalizedTargets)
                .concatMap(target -> dispatch(alert, target, reason))
                .then();
    }

    private Mono<AlertNotification> dispatch(AgentAlert alert, String target, String reason) {
        String channel = channelType(target);
        if ("webhook".equals(channel)) {
            return dispatchWebhook(alert, target, reason);
        }
        if ("in_app".equals(channel)) {
            return saveNotification(alert, channel, target, "sent", null);
        }
        return saveNotification(alert, channel, target, "failed", "Канал не настроен в runtime: " + channel);
    }

    private Mono<AlertNotification> dispatchWebhook(AgentAlert alert, String target, String reason) {
        return outboundUriPolicy.requireAllowed(target, "AgentOps alert webhook")
                .flatMap(uri -> sendWebhook(alert, uri, reason))
                .onErrorResume(error -> {
                    log.warn(
                            "AgentOps webhook delivery failed for alert {}: {}",
                            alert.getId(),
                            error.getClass().getSimpleName()
                    );
                    return saveNotification(
                            alert,
                            "webhook",
                            "webhook:rejected",
                            "failed",
                            deliveryFailureCode(error)
                    );
                });
    }

    private Mono<AlertNotification> sendWebhook(AgentAlert alert, URI target, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reason", reason);
        payload.put("alertId", alert.getId());
        payload.put("alertType", alert.getAlertType());
        payload.put("severity", alert.getSeverity());
        payload.put("status", alert.getStatus());
        payload.put("title", alert.getTitle());
        payload.put("message", alert.getMessage());
        payload.put("agentName", alert.getAgentName());
        payload.put("metricName", alert.getMetricName());
        payload.put("metricValue", alert.getMetricValue());
        payload.put("thresholdValue", alert.getThresholdValue());
        payload.put("triggeredAt", alert.getTriggeredAt());

        return webClientBuilder.build()
                .post()
                .uri(target)
                .bodyValue(payload)
                .retrieve()
                .toBodilessEntity()
                .then(saveNotification(alert, "webhook", safeWebhookRecipient(target), "sent", null));
    }

    private String safeWebhookRecipient(URI target) {
        int port = target.getPort();
        return "webhook:" + target.getScheme() + "://" + target.getHost()
                + (port == -1 || port == 443 ? "" : ":" + port);
    }

    private String deliveryFailureCode(Throwable error) {
        if (error instanceof IllegalArgumentException) {
            return "outbound_policy_rejected";
        }
        if (error instanceof WebClientResponseException responseError) {
            return "http_" + responseError.getStatusCode().value();
        }
        return "delivery_failed";
    }

    private Mono<AlertNotification> saveNotification(
            AgentAlert alert,
            String channel,
            String recipient,
            String status,
            String errorMessage
    ) {
        AlertNotification notification = AlertNotification.builder()
                .alertId(alert.getId())
                .channel(channel)
                .recipient(recipient)
                .status(status)
                .errorMessage(errorMessage)
                .sentAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
        return notificationRepository.save(notification);
    }

    private List<String> targets(io.r2dbc.postgresql.codec.Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return List.of();
        }
        try {
            String raw = json.asString().trim();
            if (!raw.startsWith("[")) {
                return List.of(raw);
            }
            return com.fasterxml.jackson.databind.json.JsonMapper.builder()
                    .build()
                    .readValue(raw, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                    });
        } catch (Exception e) {
            return List.of();
        }
    }

    private String channelType(String target) {
        String normalized = target == null ? "" : target.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("http://") || normalized.startsWith("https://")) {
            return "webhook";
        }
        if (normalized.startsWith("in-app:") || normalized.equals("in_app") || normalized.equals("web")) {
            return "in_app";
        }
        if (normalized.startsWith("mailto:") || normalized.contains("@")) {
            return "email";
        }
        if (normalized.startsWith("teams:")) {
            return "teams";
        }
        if (normalized.startsWith("slack:") || normalized.startsWith("#")) {
            return "slack";
        }
        return "in_app";
    }
}
