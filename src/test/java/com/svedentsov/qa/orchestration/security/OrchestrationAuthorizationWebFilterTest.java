package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.agentops.application.service.AgentOpsPermissionService;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.mockito.Mockito.mock;

class OrchestrationAuthorizationWebFilterTest {

    private final SecurityContextAccessor securityContextAccessor = new SecurityContextAccessor("");
    private final OrchestrationAuthorizationWebFilter filter = new OrchestrationAuthorizationWebFilter(
            new OrchestrationEndpointPermissionPolicy(),
            new AgentOpsPermissionService(securityContextAccessor),
            new OrchestrationRequestScopeGuard(securityContextAccessor, mock(ChatSessionRepository.class))
    );

    @Test
    void deniesSpoofedClientAdminAuthority() {
        RequestIdentity spoofed = new RequestIdentity(
                "attacker",
                "attacker",
                List.of("ROLE_ADMIN"),
                List.of("ORCHESTRATION_ADMIN"),
                List.of(),
                List.of(),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/orchestrator/agent-runtime/control").build()
        );

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.empty())
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, spoofed)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void allowsTrustedLeastPrivilegeExecutionPermission() {
        RequestIdentity trusted = RequestIdentity.authenticated(
                "qa-user",
                "u-42",
                List.of(),
                List.of("ORCHESTRATION_EXECUTE"),
                List.of(),
                List.of()
        );
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/orchestrator/ask").build()
        );

        StepVerifier.create(filter.filter(exchange, ignored -> Mono.empty())
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, trusted)))
                .verifyComplete();
    }
}
