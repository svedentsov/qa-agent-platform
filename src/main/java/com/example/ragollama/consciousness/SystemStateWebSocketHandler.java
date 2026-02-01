package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.SystemStateEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

@Slf4j
@Component("systemStateWebSocketHandler")
@RequiredArgsConstructor
public class SystemStateWebSocketHandler implements WebSocketHandler {

    private final SystemStateBroadcaster broadcaster;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        log.info("Новое WebSocket-соединение для мониторинга состояния: {}", session.getId());

        return session.send(broadcaster.getEvents()
                .map(this::serializeEvent)
                .map(session::textMessage)
        );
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
