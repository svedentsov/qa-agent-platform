package com.svedentsov.qa.shared.security;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/** Applies the credentialed HTTP origin allowlist to WebSocket handshakes. */
public final class WebSocketOriginGuard implements WebSocketHandler {

    private final WebSocketHandler delegate;
    private final CorsConfiguration cors;

    public WebSocketOriginGuard(WebSocketHandler delegate, List<String> allowedOriginPatterns) {
        this.delegate = delegate;
        this.cors = new CorsConfiguration();
        this.cors.setAllowedOriginPatterns(allowedOriginPatterns);
        this.cors.setAllowCredentials(true);
    }

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        String origin = session.getHandshakeInfo().getHeaders().getOrigin();
        if (!allowed(session, origin)) {
            return session.close(CloseStatus.POLICY_VIOLATION);
        }
        return delegate.handle(session);
    }

    @Override
    public List<String> getSubProtocols() {
        return delegate.getSubProtocols();
    }

    private boolean allowed(WebSocketSession session, String origin) {
        if (origin == null || origin.isBlank()) {
            return false;
        }
        if (cors.checkOrigin(origin) != null) {
            return true;
        }
        try {
            URI originUri = URI.create(origin);
            String scheme = originUri.getScheme() == null
                    ? "" : originUri.getScheme().toLowerCase(Locale.ROOT);
            if (!("https".equals(scheme) || "http".equals(scheme)) || originUri.getHost() == null) {
                return false;
            }
            URI requestUri = session.getHandshakeInfo().getUri();
            String requestOriginScheme = requestOriginScheme(requestUri);
            if (!scheme.equals(requestOriginScheme)) {
                return false;
            }
            InetSocketAddress requestHost = session.getHandshakeInfo().getHeaders().getHost();
            String requestHostName = requestHost == null ? null : requestHost.getHostString();
            if (requestHostName == null && requestUri != null) {
                requestHostName = requestUri.getHost();
            }
            if (requestHostName == null) {
                return false;
            }
            if (!originUri.getHost().equalsIgnoreCase(requestHostName)) {
                return false;
            }
            int originPort = effectivePort(originUri);
            int requestPort = requestHost != null && requestHost.getPort() > 0
                    ? requestHost.getPort() : effectivePort(requestUri);
            return requestPort == originPort;
        } catch (IllegalArgumentException invalidOrigin) {
            return false;
        }
    }

    private String requestOriginScheme(URI requestUri) {
        if (requestUri == null || requestUri.getScheme() == null) {
            return "";
        }
        return switch (requestUri.getScheme().toLowerCase(Locale.ROOT)) {
            case "wss", "https" -> "https";
            case "ws", "http" -> "http";
            default -> "";
        };
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) || "wss".equalsIgnoreCase(uri.getScheme())
                ? 443 : 80;
    }
}
