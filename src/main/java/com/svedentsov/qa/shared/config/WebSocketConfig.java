package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.ide.SymbioteWebSocketHandler;
import com.svedentsov.qa.shared.security.WebSocketOriginGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;

import java.util.Map;
import java.util.Arrays;
import java.util.List;

@Configuration
@RequiredArgsConstructor
public class WebSocketConfig {

    private final SymbioteWebSocketHandler symbioteWebSocketHandler;
    @Qualifier("systemStateWebSocketHandler")
    private final WebSocketHandler systemStateWebSocketHandler;
    @Qualifier("agentCollaborationWebSocketHandler")
    private final WebSocketHandler agentCollaborationWebSocketHandler;

    @Value("${app.security.cors.allowed-origin-patterns:http://localhost:*,http://127.0.0.1:*}")
    private String allowedOriginPatterns;

    @Bean
    public HandlerMapping handlerMapping() {
        SimpleUrlHandlerMapping mapping = new SimpleUrlHandlerMapping();
        mapping.setUrlMap(Map.of(
                "/api/v1/symbiote/analyze", guarded(symbioteWebSocketHandler),
                "/api/v1/state-stream", guarded(systemStateWebSocketHandler),
                "/api/v1/testcases/collaboration/ws", guarded(agentCollaborationWebSocketHandler)
        ));
        mapping.setOrder(1);
        return mapping;
    }

    @Bean
    public WebSocketHandlerAdapter handlerAdapter() {
        return new WebSocketHandlerAdapter();
    }

    private WebSocketHandler guarded(WebSocketHandler delegate) {
        List<String> patterns = Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.endsWith(":*")
                        ? value.substring(0, value.length() - 2) + ":[*]"
                        : value)
                .toList();
        return new WebSocketOriginGuard(delegate, patterns);
    }
}
