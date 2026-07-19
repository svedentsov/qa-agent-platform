package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrchestrationRequestScopeGuardTest {

    private final ChatSessionRepository sessions = mock(ChatSessionRepository.class);
    private final OrchestrationRequestScopeGuard guard = new OrchestrationRequestScopeGuard(
            new SecurityContextAccessor(""),
            sessions
    );

    @Test
    void deniesCrossTenantAndCrossProjectQueryScopes() {
        RequestIdentity identity = trusted("alice", List.of("project-a"), List.of("tenant-a"));

        StepVerifier.create(verify("?projectId=project-b", identity))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(verify("?tenantId=tenant-b", identity))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void deniesSessionOwnedByAnotherUser() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("bob")
                .build()));

        StepVerifier.create(verify("?sessionId=" + sessionId, trusted("alice", List.of(), List.of())))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void allowsOwnedSessionAndAuthorizedScopes() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("alice")
                .build()));

        StepVerifier.create(verify(
                        "?sessionId=" + sessionId + "&projectId=project-a&tenantId=tenant-a",
                        trusted("alice", List.of("project-a"), List.of("tenant-a"))
                ))
                .verifyComplete();
    }

    private Mono<Void> verify(String query, RequestIdentity identity) {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/orchestrator/agent-runtime/diagnostics" + query).build()
        );
        return guard.verify(exchange)
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private RequestIdentity trusted(String username, List<String> projects, List<String> tenants) {
        return RequestIdentity.authenticated(
                username,
                username,
                List.of(),
                List.of("ORCHESTRATION_VIEW"),
                projects,
                tenants
        );
    }
}
