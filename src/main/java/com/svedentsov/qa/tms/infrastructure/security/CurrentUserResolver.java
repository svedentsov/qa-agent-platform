package com.svedentsov.qa.tms.infrastructure.security;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.Principal;
import java.util.Objects;

/**
 * Resolves {@link CurrentUser} values for handler method arguments.
 * Resolution order:
 * 1) configured header,
 * 2) authenticated principal name,
 * 3) annotation defaultValue (fallback to "system" when configured),
 * and throws 401 when required and nothing can be resolved.
 */
@Component
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

    private static final String HEADER_FALLBACK = "X-User-Name";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && parameter.getParameterType().equals(String.class);
    }

    @Override
    public Mono<Object> resolveArgument(
            MethodParameter parameter,
            BindingContext bindingContext,
            ServerWebExchange exchange) {

        CurrentUser annotation = parameter.getParameterAnnotation(CurrentUser.class);
        String configuredHeader = annotation != null && annotation.header() != null && !annotation.header().isBlank()
                ? annotation.header().trim()
                : HEADER_FALLBACK;
        String defaultValue = annotation != null ? annotation.defaultValue() : "system";
        boolean required = annotation != null && annotation.required();

        Mono<String> fromHeader = Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst(configuredHeader))
                .map(String::trim)
                .filter(value -> !value.isBlank());

        Mono<String> fromPrincipal = exchange.getPrincipal()
                .filter(Objects::nonNull)
                .cast(Principal.class)
                .map(Principal::getName)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .onErrorResume(Exception.class, ex -> Mono.empty());

        return fromHeader
                .switchIfEmpty(fromPrincipal)
                .switchIfEmpty(Mono.defer(() -> {
                    String normalizedDefault = defaultValue == null ? null : defaultValue.trim();
                    if (required && (normalizedDefault == null || normalizedDefault.isBlank())) {
                        return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing required current user"));
                    }
                    return Mono.justOrEmpty(normalizedDefault);
                }))
                .defaultIfEmpty("")
                .cast(Object.class);
    }
}
