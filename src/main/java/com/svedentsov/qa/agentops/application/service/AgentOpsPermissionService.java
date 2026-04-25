package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Set;

@Service
@RequiredArgsConstructor
public class AgentOpsPermissionService {

    private static final Set<String> ADMIN_ROLES = Set.of("ROLE_ADMIN", "ROLE_DEV", "AGENTOPS_ADMIN");

    private final SecurityContextAccessor securityContextAccessor;

    public Mono<Void> require(String permission) {
        return securityContextAccessor.getCurrentRoles()
                .flatMap(roles -> roles.stream().anyMatch(role -> ADMIN_ROLES.contains(role) || permission.equals(role))
                        ? Mono.empty()
                        : Mono.error(new SecurityException("Missing permission: " + permission)));
    }
}
