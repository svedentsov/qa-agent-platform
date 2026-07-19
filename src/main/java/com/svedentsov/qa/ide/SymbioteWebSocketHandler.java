package com.svedentsov.qa.ide;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import com.svedentsov.qa.ide.dto.AdherenceAnalysisRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Slf4j
@Component
@RequiredArgsConstructor
public class SymbioteWebSocketHandler implements WebSocketHandler {

    private static final int MAX_MESSAGE_BYTES = 64 * 1024;
    private static final long MAX_MESSAGES_PER_CONNECTION = 1_000;
    private static final int MAX_MESSAGES_PER_SECOND = 20;

    private final ArchitecturalAdherenceService adherenceService;
    private final ObjectMapper objectMapper;
    private final BackgroundAuthorizationService authorizations;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        return authorizations.captureLease(
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("websocket:symbiote")
                )
                .flatMap(lease -> session.send(authorizations.authorizeStreamingSideEffect(
                        lease,
                        () -> authorizedResponses(session, lease)
                )))
                .onErrorResume(StaleBackgroundAuthorizationException.class,
                        ignored -> session.close(CloseStatus.POLICY_VIOLATION))
                .onErrorResume(WebSocketPolicyViolation.class,
                        ignored -> session.close(CloseStatus.POLICY_VIOLATION));
    }

    private Flux<WebSocketMessage> authorizedResponses(
            WebSocketSession session,
            BackgroundAuthorizationLease lease
    ) {
        MessageRateLimiter rateLimiter = new MessageRateLimiter();
        return session.receive()
                .index()
                .handle((indexedMessage, sink) -> {
                    if (indexedMessage.getT1() >= MAX_MESSAGES_PER_CONNECTION) {
                        sink.error(new WebSocketPolicyViolation("WebSocket message limit exceeded"));
                        return;
                    }
                    WebSocketMessage message = indexedMessage.getT2();
                    if (message.getPayload().readableByteCount() > MAX_MESSAGE_BYTES) {
                        sink.error(new WebSocketPolicyViolation("WebSocket message is too large"));
                        return;
                    }
                    if (!rateLimiter.tryAcquire()) {
                        sink.error(new WebSocketPolicyViolation("WebSocket message rate exceeded"));
                        return;
                    }
                    sink.next(message.getPayloadAsText());
                })
                .cast(String.class)
                .concatMap(payload -> analyze(lease, payload))
                .map(this::serializeResponse)
                .map(session::textMessage);
    }

    private Flux<?> analyze(BackgroundAuthorizationLease lease, String payload) {
        final AdherenceAnalysisRequest request;
        try {
            request = objectMapper.readValue(payload, AdherenceAnalysisRequest.class);
        } catch (JsonProcessingException invalidPayload) {
            log.warn("Rejected malformed Symbiote WebSocket message");
            return Flux.error(new WebSocketPolicyViolation("Malformed WebSocket message"));
        }
        return authorizations.authorizeStreamingSideEffect(
                lease,
                () -> adherenceService.analyze(request)
        );
    }

    private String serializeResponse(Object response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JsonProcessingException serializationFailure) {
            throw new IllegalStateException("Could not serialize Symbiote WebSocket response", serializationFailure);
        }
    }

    private static final class MessageRateLimiter {
        private long windowStartedAt = System.nanoTime();
        private int messagesInWindow;

        private boolean tryAcquire() {
            long now = System.nanoTime();
            if (now - windowStartedAt >= Duration.ofSeconds(1).toNanos()) {
                windowStartedAt = now;
                messagesInWindow = 0;
            }
            messagesInWindow++;
            return messagesInWindow <= MAX_MESSAGES_PER_SECOND;
        }
    }

    private static final class WebSocketPolicyViolation extends RuntimeException {
        private WebSocketPolicyViolation(String message) {
            super(message);
        }
    }
}
