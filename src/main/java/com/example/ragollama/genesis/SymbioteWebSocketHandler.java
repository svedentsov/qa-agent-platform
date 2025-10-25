package com.example.ragollama.genesis;

import com.example.ragollama.genesis.dto.AdherenceAnalysisRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

/**
 * Обработчик WebSocket-соединений для IDE-Симбиота.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SymbioteWebSocketHandler implements WebSocketHandler {

    private final ArchitecturalAdherenceService adherenceService;
    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        return session.receive()
                .map(WebSocketMessage::getPayloadAsText)
                .flatMap(payload -> {
                    try {
                        AdherenceAnalysisRequest request = objectMapper.readValue(payload, AdherenceAnalysisRequest.class);
                        return adherenceService.analyze(request);
                    } catch (JsonProcessingException e) {
                        log.error("Ошибка десериализации WebSocket-сообщения", e);
                        return Mono.empty();
                    }
                })
                .flatMap(response -> {
                    try {
                        String responsePayload = objectMapper.writeValueAsString(response);
                        return Mono.just(session.textMessage(responsePayload));
                    } catch (JsonProcessingException e) {
                        return Mono.error(e);
                    }
                })
                .as(session::send);
    }
}
