package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OrchestrationResourceScopeAuthorizer {

    private static final Set<String> GLOBAL_AUTHORITIES = Set.of(
            "ROLE_ADMIN", "AGENTOPS_ADMIN", "ROLE_AGENTOPS_ADMIN", "ORCHESTRATION_ADMIN"
    );

    private final SecurityContextAccessor securityContextAccessor;
    private final ChatSessionRepository chatSessionRepository;

    public Mono<Void> verify(String tenantId, UUID projectId, UUID sessionId) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> verify(identity, tenantId, projectId, sessionId));
    }

    public Mono<Void> verifyOwner(String owner) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> {
                    if (isGlobal(identity)) {
                        return Mono.empty();
                    }
                    if (!hasText(owner) || (!owner.equalsIgnoreCase(String.valueOf(identity.userId()))
                            && !owner.equalsIgnoreCase(String.valueOf(identity.username())))) {
                        return Mono.error(new AccessDeniedException(
                                "Stored orchestration resource belongs to another owner"
                        ));
                    }
                    return Mono.empty();
                });
    }

    public Mono<Void> verifyStringScopes(String tenantId, String projectId, String sessionId) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> {
                    if (isGlobal(identity)) {
                        return Mono.empty();
                    }
                    if (hasText(tenantId) && !identity.tenantIds().contains(tenantId)) {
                        return denied("tenant");
                    }
                    if (hasText(projectId) && !identity.projectIds().contains(projectId)) {
                        return denied("project");
                    }
                    if (!hasText(sessionId)) {
                        return Mono.empty();
                    }
                    UUID parsedSession;
                    try {
                        parsedSession = UUID.fromString(sessionId);
                    } catch (IllegalArgumentException invalidStoredScope) {
                        return Mono.error(new AccessDeniedException(
                                "Stored orchestration resource has invalid session scope"
                        ));
                    }
                    return verify(identity, null, null, parsedSession);
                });
    }

    public Mono<Void> verifyRequiredSession(UUID sessionId) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> {
                    if (isGlobal(identity)) {
                        return Mono.empty();
                    }
                    if (sessionId == null) {
                        return Mono.error(new AccessDeniedException(
                                "Stored orchestration resource has no session ownership scope"
                        ));
                    }
                    return verify(identity, null, null, sessionId);
                });
    }

    public Mono<Void> verifyGlobalScopeAllowed(boolean globalScope) {
        if (!globalScope) {
            return Mono.empty();
        }
        return securityContextAccessor.getCurrentTrustedIdentity()
                .filter(this::isGlobal)
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "Global orchestration scope requires ORCHESTRATION_ADMIN"
                )))
                .then();
    }

    public Mono<Void> verifyAtLeastOneScope(String tenantId, UUID projectId, UUID sessionId) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new AccessDeniedException("Trusted orchestration identity is required")))
                .flatMap(identity -> {
                    if (isGlobal(identity)) {
                        return Mono.empty();
                    }
                    if (!hasText(tenantId) && projectId == null && sessionId == null) {
                        return Mono.error(new AccessDeniedException(
                                "Non-admin orchestration resources require tenant, project or session scope"
                        ));
                    }
                    return verify(identity, tenantId, projectId, sessionId);
                });
    }

    private Mono<Void> verify(RequestIdentity identity, String tenantId, UUID projectId, UUID sessionId) {
        if (isGlobal(identity)) {
            return Mono.empty();
        }
        if (hasText(tenantId) && !identity.tenantIds().contains(tenantId)) {
            return denied("tenant");
        }
        if (projectId != null && !identity.projectIds().contains(projectId.toString())) {
            return denied("project");
        }
        if (sessionId == null) {
            return Mono.empty();
        }
        return chatSessionRepository.findById(sessionId)
                .filter(session -> identity.username() != null && identity.username().equals(session.getUserName()))
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "Stored orchestration resource belongs to another session owner"
                )))
                .then();
    }

    private boolean isGlobal(RequestIdentity identity) {
        return identity.authorities().stream()
                .map(value -> value.toUpperCase(Locale.ROOT))
                .anyMatch(GLOBAL_AUTHORITIES::contains);
    }

    private Mono<Void> denied(String dimension) {
        return Mono.error(new AccessDeniedException(
                "Stored orchestration resource is outside the current " + dimension + " scope"
        ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
