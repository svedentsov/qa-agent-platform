package com.svedentsov.qa.agent.events.api;

import com.svedentsov.qa.agent.events.EventProcessingService;
import com.svedentsov.qa.agent.events.security.WebhookEnvelopeSecurityService;
import com.svedentsov.qa.agent.events.security.WebhookSecurityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
public class WebhookController {

    private final WebhookSecurityService securityService;
    private final WebhookEnvelopeSecurityService envelopeSecurityService;
    private final EventProcessingService eventProcessingService;

    @PostMapping("/github")
    public Mono<ResponseEntity<Void>> handleGitHubWebhook(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            ServerHttpRequest request,
            @RequestBody Mono<String> payloadMono
    ) {
        envelopeSecurityService.requireHeader(signature, "X-Hub-Signature-256");
        envelopeSecurityService.requireHeader(eventType, "X-GitHub-Event");
        envelopeSecurityService.requireDeclaredBodyWithinLimit(request);
        envelopeSecurityService.requireLoopbackWhenInsecureMode(request, securityService.usesDefaultWebhookSecret(), "github");

        return payloadMono.defaultIfEmpty("")
                .flatMap(payload -> {
                    envelopeSecurityService.requireBodyWithinLimit(payload);
                    if (!securityService.isValidGitHubSignature(payload, signature)) {
                        log.warn("Получен webhook GitHub с невалидной подписью.");
                        return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).<Void>build());
                    }
                    log.info("Получен валидный webhook GitHub, событие: '{}'. Обработка включена в HTTP-цепочку.", eventType);
                    if (!envelopeSecurityService.markFirstDelivery("github", eventType, signature, payload)) {
                        return Mono.just(ResponseEntity.status(HttpStatus.CONFLICT).<Void>build());
                    }
                    return eventProcessingService.processGitHubEvent(eventType, payload)
                            .thenReturn(ResponseEntity.noContent().<Void>build())
                            .doOnError(error -> envelopeSecurityService.releaseDelivery(
                                    "github", eventType, signature, payload))
                            .doOnCancel(() -> envelopeSecurityService.releaseDelivery(
                                    "github", eventType, signature, payload));
                });
    }

    @PostMapping("/jira")
    public Mono<ResponseEntity<Void>> handleJiraWebhook(
            @RequestHeader(value = "X-QA-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-QA-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-QA-Delivery", required = false) String deliveryId,
            ServerHttpRequest request,
            @RequestBody Mono<String> payloadMono
    ) {
        envelopeSecurityService.requireHeader(signature, "X-QA-Signature-256");
        envelopeSecurityService.requireHeader(timestamp, "X-QA-Timestamp");
        envelopeSecurityService.requireHeader(deliveryId, "X-QA-Delivery");
        envelopeSecurityService.requireDeclaredBodyWithinLimit(request);
        envelopeSecurityService.requireLoopbackWhenInsecureMode(
                request,
                securityService.usesDefaultJiraSecret(),
                "jira"
        );
        return payloadMono.defaultIfEmpty("")
                .flatMap(payload -> {
                    envelopeSecurityService.requireBodyWithinLimit(payload);
                    if (!securityService.isValidJiraSignature(payload, signature, timestamp, deliveryId)) {
                        log.warn("Получен webhook Jira с невалидной подписью.");
                        return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).<Void>build());
                    }
                    if (!envelopeSecurityService.markFirstDelivery("jira", "jira", deliveryId, payload)) {
                        return Mono.just(ResponseEntity.status(HttpStatus.CONFLICT).<Void>build());
                    }
                    log.info("Получен валидный webhook Jira. Обработка включена в HTTP-цепочку.");
                    return eventProcessingService.processJiraEvent(payload)
                            .thenReturn(ResponseEntity.noContent().<Void>build())
                            .doOnError(error -> envelopeSecurityService.releaseDelivery(
                                    "jira", "jira", deliveryId, payload))
                            .doOnCancel(() -> envelopeSecurityService.releaseDelivery(
                                    "jira", "jira", deliveryId, payload));
                });
    }
}
