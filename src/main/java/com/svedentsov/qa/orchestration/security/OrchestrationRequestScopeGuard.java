package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class OrchestrationRequestScopeGuard {

    private static final Set<String> GLOBAL_ADMIN_AUTHORITIES = Set.of(
            "ROLE_ADMIN", "AGENTOPS_ADMIN", "ROLE_AGENTOPS_ADMIN", "ORCHESTRATION_ADMIN"
    );

    private final SecurityContextAccessor securityContextAccessor;
    private final ChatSessionRepository chatSessionRepository;

    public Mono<Void> verify(ServerWebExchange exchange) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> verify(identity, exchange));
    }

    private Mono<Void> verify(RequestIdentity identity, ServerWebExchange exchange) {
        if (isGlobalAdmin(identity)) {
            return Mono.empty();
        }
        String tenantId = query(exchange, "tenantId");
        String projectId = query(exchange, "projectId");
        String sessionId = query(exchange, "sessionId");
        if (hasText(tenantId) && !identity.tenantIds().contains(tenantId)) {
            return denied("tenant", tenantId);
        }
        if (hasText(projectId) && !identity.projectIds().contains(projectId)) {
            return denied("project", projectId);
        }
        if (!hasText(sessionId)) {
            return Mono.empty();
        }
        UUID parsedSessionId;
        try {
            parsedSessionId = UUID.fromString(sessionId);
        } catch (IllegalArgumentException invalid) {
            return Mono.error(new AccessDeniedException("Invalid orchestration session scope"));
        }
        return chatSessionRepository.findById(parsedSessionId)
                .filter(session -> identity.username() != null && identity.username().equals(session.getUserName()))
                .switchIfEmpty(Mono.error(new AccessDeniedException("Orchestration session is outside the current identity scope")))
                .then();
    }

    private boolean isGlobalAdmin(RequestIdentity identity) {
        Set<String> authorities = identity.authorities().stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        return authorities.stream().anyMatch(GLOBAL_ADMIN_AUTHORITIES::contains);
    }

    private String query(ServerWebExchange exchange, String name) {
        return exchange.getRequest().getQueryParams().getFirst(name);
    }

    private Mono<Void> denied(String scope, String value) {
        return Mono.error(new AccessDeniedException(
                "Requested orchestration " + scope + " scope is not authorized: " + value
        ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
