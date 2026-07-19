package com.svedentsov.qa.orchestration.security;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OrchestrationResourceScopeAuthorizerTest {

    private final ChatSessionRepository sessions = mock(ChatSessionRepository.class);
    private final OrchestrationResourceScopeAuthorizer authorizer = new OrchestrationResourceScopeAuthorizer(
            new SecurityContextAccessor(""), sessions
    );

    @Test
    void nonAdminCannotCreateUnscopedResource() {
        RequestIdentity identity = trusted("alice", List.of(), List.of());

        StepVerifier.create(authorizer.verifyAtLeastOneScope(null, null, null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void allowsCanonicalProjectSlugScope() {
        RequestIdentity identity = trusted("alice", List.of("qa-agent-platform"), List.of());

        StepVerifier.create(authorizer.verifyStringScopes(null, "qa-agent-platform", null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .verifyComplete();
    }

    @Test
    void deniesStoredResourceFromAnotherProject() {
        RequestIdentity identity = trusted("alice", List.of("project-a"), List.of("tenant-a"));

        StepVerifier.create(authorizer.verify("tenant-a", UUID.fromString("00000000-0000-0000-0000-000000000002"), null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void deniesStoredResourceFromAnotherSessionOwner() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("bob")
                .build()));

        StepVerifier.create(authorizer.verify(null, null, sessionId)
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                trusted("alice", List.of(), List.of())
                        )))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void trustedAdministratorMayAccessGlobalAndScopedResources() {
        RequestIdentity admin = identity(
                "admin", List.of(), List.of(), List.of("ORCHESTRATION_ADMIN")
        );

        StepVerifier.create(authorizer.verify("another-tenant", UUID.randomUUID(), UUID.randomUUID())
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, admin)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyOwner("another-owner")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, admin)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyStringScopes("tenant-x", "project-x", "not-a-uuid")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, admin)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyGlobalScopeAllowed(true)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, admin)))
                .verifyComplete();
    }

    @Test
    void ownerChecksAcceptOnlyTheTrustedUserOrUsername() {
        RequestIdentity alice = trusted("alice", List.of(), List.of());

        StepVerifier.create(authorizer.verifyOwner("alice")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyOwner(" ")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyOwner("bob")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyOwner("alice"))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    @Test
    void stringAndRequiredSessionScopesRejectMalformedOrForeignValues() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("alice")
                .build()));
        RequestIdentity alice = trusted("alice", List.of("project-a"), List.of("tenant-a"));

        StepVerifier.create(authorizer.verifyStringScopes("tenant-b", "project-a", null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyStringScopes("tenant-a", "project-b", null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyStringScopes("tenant-a", "project-a", "not-a-uuid")
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyStringScopes("tenant-a", "project-a", sessionId.toString())
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyRequiredSession(null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyRequiredSession(sessionId)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .verifyComplete();
    }

    @Test
    void globalScopeAndAtLeastOneScopeAreBothFailClosedForNonAdministrators() {
        RequestIdentity alice = trusted("alice", List.of("project-a"), List.of("tenant-a"));

        StepVerifier.create(authorizer.verifyGlobalScopeAllowed(false)).verifyComplete();
        StepVerifier.create(authorizer.verifyGlobalScopeAllowed(true)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
        StepVerifier.create(authorizer.verifyAtLeastOneScope("tenant-a", null, null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .verifyComplete();
        StepVerifier.create(authorizer.verifyAtLeastOneScope("tenant-b", null, null)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, alice)))
                .expectError(AccessDeniedException.class)
                .verify();
    }

    private RequestIdentity trusted(String username, List<String> projects, List<String> tenants) {
        return identity(username, projects, tenants, List.of("ORCHESTRATION_VIEW"));
    }

    private RequestIdentity identity(
            String username,
            List<String> projects,
            List<String> tenants,
            List<String> authorities
    ) {
        return RequestIdentity.authenticated(
                username,
                username,
                List.of(),
                authorities,
                projects,
                tenants
        );
    }
}
