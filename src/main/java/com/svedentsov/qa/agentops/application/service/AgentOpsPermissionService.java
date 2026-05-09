package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AgentOpsPermissionService {

    private static final Set<String> ADMIN_AUTHORITIES = Set.of("ROLE_ADMIN", "ROLE_DEV", "AGENTOPS_ADMIN", "ROLE_AGENTOPS_ADMIN");
    private static final Map<String, Set<String>> IMPLIED_PERMISSIONS = Map.of(
            "AGENTOPS_MANAGE", Set.of(
                    "AGENTOPS_VIEW",
                    "AGENTOPS_MODEL_EDIT",
                    "AGENTOPS_MODEL_PUBLISH",
                    "AGENTOPS_TEMPLATE_APPLY",
                    "AGENTOPS_SOURCE_HEALTH_VIEW",
                    "AGENTOPS_SOURCE_HEALTH_ADMIN"
            ),
            "AGENTOPS_MODEL_PUBLISH", Set.of("AGENTOPS_VIEW", "AGENTOPS_MODEL_EDIT"),
            "AGENTOPS_MODEL_EDIT", Set.of("AGENTOPS_VIEW"),
            "AGENTOPS_SOURCE_HEALTH_ADMIN", Set.of("AGENTOPS_SOURCE_HEALTH_VIEW")
    );

    private final SecurityContextAccessor securityContextAccessor;

    public Mono<Void> require(String permission) {
        String required = normalize(permission);
        return securityContextAccessor.getCurrentAuthorities()
                .flatMap(authorities -> isAllowed(authorities, required)
                        ? Mono.empty()
                        : Mono.error(new AccessDeniedException("Недостаточно прав AgentOps: " + required)));
    }

    private boolean isAllowed(List<String> authorities, String required) {
        if (authorities == null || authorities.isEmpty()) {
            return false;
        }
        Set<String> normalized = authorities.stream()
                .map(this::normalize)
                .collect(java.util.stream.Collectors.toSet());
        if (normalized.stream().anyMatch(ADMIN_AUTHORITIES::contains)) {
            return true;
        }
        if (normalized.contains(required)) {
            return true;
        }
        return normalized.stream()
                .map(IMPLIED_PERMISSIONS::get)
                .filter(java.util.Objects::nonNull)
                .anyMatch(implied -> implied.contains(required));
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
