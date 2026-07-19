package com.svedentsov.qa.shared.security.auth;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

import java.net.URI;

@Component
public class ApiAwareAuthenticationEntryPoint implements ServerAuthenticationEntryPoint {

    private final SecurityJsonResponseWriter responseWriter;

    public ApiAwareAuthenticationEntryPoint(SecurityJsonResponseWriter responseWriter) {
        this.responseWriter = responseWriter;
    }

    @Override
    public Mono<Void> commence(ServerWebExchange exchange, AuthenticationException exception) {
        if (isHtmlNavigation(exchange)) {
            URI location = UriComponentsBuilder.fromPath("/login")
                    .queryParam("returnTo", localReturnTo(exchange))
                    .build()
                    .encode()
                    .toUri();
            exchange.getResponse().setStatusCode(HttpStatus.TEMPORARY_REDIRECT);
            exchange.getResponse().getHeaders().setLocation(location);
            return exchange.getResponse().setComplete();
        }
        return responseWriter.write(
                exchange,
                HttpStatus.UNAUTHORIZED,
                new AuthError("AUTHENTICATION_REQUIRED", "Authentication is required.")
        );
    }

    private boolean isHtmlNavigation(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().value();
        return exchange.getRequest().getMethod() == HttpMethod.GET
                && !path.startsWith("/api/")
                && exchange.getRequest().getHeaders().getAccept().stream()
                .anyMatch(mediaType -> mediaType.isCompatibleWith(MediaType.TEXT_HTML));
    }

    private String localReturnTo(ServerWebExchange exchange) {
        String path = exchange.getRequest().getURI().getRawPath();
        if (path == null || !path.startsWith("/") || path.startsWith("//")) {
            path = "/";
        }
        String query = exchange.getRequest().getURI().getRawQuery();
        return query == null || query.isBlank() ? path : path + "?" + query;
    }
}
