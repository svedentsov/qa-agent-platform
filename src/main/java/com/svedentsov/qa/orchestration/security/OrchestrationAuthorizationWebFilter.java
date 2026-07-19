package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(1)
@RequiredArgsConstructor
public class OrchestrationAuthorizationWebFilter implements WebFilter {

    private final OrchestrationEndpointPermissionPolicy permissionPolicy;
    private final AgentOpsPermissionService permissionService;
    private final OrchestrationRequestScopeGuard scopeGuard;

    @Override
    @NonNull
    public Mono<Void> filter(@NonNull ServerWebExchange exchange, @NonNull WebFilterChain chain) {
        return permissionPolicy.requiredPermission(
                        exchange.getRequest().getMethod(),
                        exchange.getRequest().getPath().pathWithinApplication().value()
                )
                .map(permission -> permissionService.require(permission)
                        .then(scopeGuard.verify(exchange))
                        .then(chain.filter(exchange)))
                .orElseGet(() -> chain.filter(exchange));
    }
}
