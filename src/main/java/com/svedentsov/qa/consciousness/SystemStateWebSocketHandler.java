package com.svedentsov.qa.consciousness;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.consciousness.model.SystemStateEvent;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.StaleBackgroundAuthorizationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.CloseStatus;
import reactor.core.publisher.Mono;

@Slf4j
@Component("systemStateWebSocketHandler")
@RequiredArgsConstructor
public class SystemStateWebSocketHandler implements WebSocketHandler {

    private final SystemStateBroadcaster broadcaster;
    private final ObjectMapper objectMapper;
    private final BackgroundAuthorizationService authorizations;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        log.info("Новое WebSocket-соединение для мониторинга состояния: {}", session.getId());

        return authorizations.captureLease(
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("websocket:system-state")
                )
                .flatMap(lease -> session.send(authorizations.authorizeStreamingSideEffect(
                        lease,
                        () -> broadcaster.getEvents()
                                .map(this::serializeEvent)
                                .map(session::textMessage)
                )))
                .onErrorResume(StaleBackgroundAuthorizationException.class,
                        ignored -> session.close(CloseStatus.POLICY_VIOLATION));
    }

    private String serializeEvent(SystemStateEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            log.error("Не удалось сериализовать событие состояния: {}", event, e);
            return "{\"eventType\":\"ERROR\", \"message\":\"Serialization failed\"}";
        }
    }
}
