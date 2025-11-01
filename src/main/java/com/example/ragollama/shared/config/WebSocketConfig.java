package com.example.ragollama.shared.config;

import com.example.ragollama.genesis.SymbioteWebSocketHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;

import java.util.Map;

/**
 * Конфигурация для WebSocket-эндпоинтов.
 */
@Configuration
@RequiredArgsConstructor
public class WebSocketConfig {

    private final SymbioteWebSocketHandler symbioteWebSocketHandler;
    @Qualifier("systemStateWebSocketHandler")
    private final WebSocketHandler systemStateWebSocketHandler;

    /**
     * Регистрирует обработчики WebSocket и их пути.
     *
     * @return {@link HandlerMapping} для WebSocket.
     */
    @Bean
    public HandlerMapping handlerMapping() {
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setUrlMap(Map.of(
                "/api/v1/symbiote/analyze", symbioteWebSocketHandler,
                "/api/v1/state-stream", systemStateWebSocketHandler
        ));
        mapping.setOrder(1);
        return mapping;
    }

    /**
     * Адаптер, который позволяет Spring обрабатывать WebSocket-хендлеры.
     *
     * @return {@link WebSocketHandlerAdapter}.
     */
    @Bean
    public WebSocketHandlerAdapter handlerAdapter() {
        return new WebSocketHandlerAdapter();
    }
}
