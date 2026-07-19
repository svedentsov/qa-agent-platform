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

    @Test
    void shouldDenyClientAssertedPermissionEvenWhenAuthorityIsPresent() {
        RequestIdentity identity = new RequestIdentity(
                "attacker@example.test",
                "attacker",
                List.of("ROLE_ADMIN"),
                List.of("AGENTOPS_MANAGE"),
                List.of("all-projects"),
                List.of("all-tenants"),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );

        StepVerifier.create(service.require("AGENTOPS_VIEW")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void humanOrchestrationAdminMustNotImplyServiceWorkerCapability() {
        RequestIdentity identity = identity(List.of(), List.of("ORCHESTRATION_ADMIN"));

        StepVerifier.create(service.require("ORCHESTRATION_WORKER")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    private RequestIdentity identity(List<String> roles, List<String> permissions) {
        return RequestIdentity.authenticated(
                "qa.lead@example.test", "u-42", roles, permissions, List.of(), List.of()
        );
    }
}
