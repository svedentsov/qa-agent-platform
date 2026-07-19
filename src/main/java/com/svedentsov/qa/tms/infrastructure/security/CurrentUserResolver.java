package com.svedentsov.qa.tms.infrastructure.security;

import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Resolves the stable subject identifier exclusively from an authenticated principal.
 * Browser-supplied identity headers and annotation defaults are deliberately unsupported.
 */
@Component
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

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

        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .cast(Authentication.class)
                .filter(Authentication::isAuthenticated)
                .map(this::stableSubject)
                .filter(value -> value != null && !value.isBlank())
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Authenticated current user is required"
                )))
                .cast(Object.class);
    }

    private String stableSubject(Authentication authentication) {
        if (authentication.getPrincipal() instanceof IamUserPrincipal principal) {
            return principal.userId().toString();
        }
        return authentication.getName();
    }
}
