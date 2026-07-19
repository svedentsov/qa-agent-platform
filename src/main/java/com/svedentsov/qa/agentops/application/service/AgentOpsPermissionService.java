package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class AgentOpsPermissionService {

    private final PermissionDecisionService permissionDecisionService;

    @Autowired
    public AgentOpsPermissionService(PermissionDecisionService permissionDecisionService) {
        this.permissionDecisionService = permissionDecisionService;
    }

    public AgentOpsPermissionService(SecurityContextAccessor securityContextAccessor) {
        this(new PermissionDecisionService(securityContextAccessor));
    }

    public Mono<Void> require(String permission) {
        return permissionDecisionService.require(permission);
    }
}
