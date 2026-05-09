package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;

class AgentOpsPermissionServiceTest {

    private final AgentOpsPermissionService service = new AgentOpsPermissionService(new SecurityContextAccessor("qa-test"));

    @Test
    void shouldDenyPermissionWhenIdentityHasNoAuthorities() {
        StepVerifier.create(service.require("AGENTOPS_VIEW"))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void shouldAllowExactPermission() {
        RequestIdentity identity = identity(List.of("ROLE_USER"), List.of("AGENTOPS_VIEW"));

        StepVerifier.create(service.require("AGENTOPS_VIEW")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .verifyComplete();
    }

    @Test
    void shouldAllowAdminRole() {
        RequestIdentity identity = identity(List.of("ROLE_ADMIN"), List.of());

        StepVerifier.create(service.require("AGENTOPS_MODEL_PUBLISH")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .verifyComplete();
    }

    @Test
    void shouldApplyAgentOpsPermissionHierarchy() {
        RequestIdentity identity = identity(List.of("ROLE_USER"), List.of("AGENTOPS_MANAGE"));

        StepVerifier.create(service.require("AGENTOPS_SOURCE_HEALTH_ADMIN")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .verifyComplete();
    }

    private RequestIdentity identity(List<String> roles, List<String> permissions) {
        return new RequestIdentity("qa.lead@example.test", "u-42", roles, permissions);
    }
}
