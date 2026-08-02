package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Maps typed application failures to the established WebFlux envelope. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class PushQualityFailureApiMapper implements WebFilter {

    @Override
    public Mono<Void> filter(
            ServerWebExchange exchange,
            WebFilterChain chain
    ) {
        return chain.filter(exchange).onErrorMap(
                PushQualityFailure.class,
                PushQualityFailureApiMapper::toResponseStatus
        );
    }

    static ResponseStatusException toResponseStatus(
            PushQualityFailure failure
    ) {
        HttpStatus status = switch (failure.kind()) {
            case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case GONE -> HttpStatus.GONE;
            case PRECONDITION_REQUIRED ->
                    HttpStatus.PRECONDITION_REQUIRED;
            case PRECONDITION_FAILED ->
                    HttpStatus.PRECONDITION_FAILED;
            case TOO_MANY_REQUESTS ->
                    HttpStatus.TOO_MANY_REQUESTS;
            case UNPROCESSABLE_ENTITY ->
                    HttpStatus.UNPROCESSABLE_ENTITY;
            case SERVICE_UNAVAILABLE ->
                    HttpStatus.SERVICE_UNAVAILABLE;
        };
        return new ResponseStatusException(
                status,
                failure.getMessage(),
                failure
        );
    }
}
