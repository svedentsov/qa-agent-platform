package com.svedentsov.qa.orchestration.runtime.branch;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentChatBranchServiceTest {

    private AgentChatBranchRepository repository;
    private ChatSessionRepository sessions;
    private SecurityContextAccessor security;
    private AgentChatBranchService service;

    @BeforeEach
    void setUp() {
        repository = mock(AgentChatBranchRepository.class);
        sessions = mock(ChatSessionRepository.class);
        security = mock(SecurityContextAccessor.class);
        service = new AgentChatBranchService(repository, sessions, security);
        when(security.getCurrentUsername()).thenReturn(Mono.just("alice"));
    }

    @Test
    void normalTurnResolvesExactlyOneLockedServerBranch() {
        UUID sessionId = ownedSession();
        AgentChatBranch active = branch(sessionId, UUID.randomUUID(), true, 4);
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.ensureDefaultBranch(sessionId, "alice")).thenReturn(Mono.empty());
        when(repository.lockActiveBranch(sessionId)).thenReturn(Mono.just(active));

        StepVerifier.create(service.resolveActiveBranch(sessionId, "alice"))
                .expectNext(active.branchId())
                .verifyComplete();

        InOrder order = inOrder(repository);
        order.verify(repository).lockSession(sessionId);
        order.verify(repository).ensureDefaultBranch(sessionId, "alice");
        order.verify(repository).lockActiveBranch(sessionId);
    }

    @Test
    void carriedAuthenticatedActorKeepsOwnershipVerificationAcrossAFlowBoundary() {
        UUID sessionId = ownedSession();
        AgentChatBranch active = branch(sessionId, UUID.randomUUID(), true, 1);
        when(security.getCurrentUsername()).thenReturn(Mono.error(new IllegalStateException("request context is absent")));
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.ensureDefaultBranch(sessionId, "alice")).thenReturn(Mono.empty());
        when(repository.lockActiveBranch(sessionId)).thenReturn(Mono.just(active));

        StepVerifier.create(service.resolveActiveBranch(sessionId, "alice"))
                .expectNext(active.branchId())
                .verifyComplete();
    }

    @Test
    void regenerationForksCurrentTranscriptAndCopiesExactParentBindingsAfterCasSwitch() {
        UUID sessionId = ownedSession();
        UUID turnId = UUID.randomUUID();
        AgentChatBranch parent = branch(sessionId, UUID.randomUUID(), true, 7);
        AgentChatBranch insertedFork = new AgentChatBranch(
                UUID.randomUUID(), sessionId, "FORK", parent.branchId(), turnId, false, 0
        );
        AgentChatBranch activeFork = new AgentChatBranch(
                insertedFork.branchId(), sessionId, "FORK", parent.branchId(), turnId, true, 1
        );
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.ensureDefaultBranch(sessionId, "alice")).thenReturn(Mono.empty());
        when(repository.lockUserTurn(sessionId, turnId)).thenReturn(Mono.just(true));
        when(repository.lockActiveBranch(sessionId)).thenReturn(Mono.just(parent));
        when(repository.insertFork(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(sessionId),
                org.mockito.ArgumentMatchers.eq(parent.branchId()),
                org.mockito.ArgumentMatchers.eq(turnId),
                org.mockito.ArgumentMatchers.eq("alice")
        )).thenReturn(Mono.just(insertedFork));
        when(repository.deactivate(parent)).thenReturn(Mono.just(new AgentChatBranch(
                parent.branchId(), sessionId, "DEFAULT", null, null, false, 8
        )));
        when(repository.activate(insertedFork)).thenReturn(Mono.just(activeFork));
        when(repository.copyActiveBindings(
                sessionId, parent.branchId(), activeFork.branchId(), turnId, "alice"
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.forkForRegeneration(sessionId, turnId, "alice"))
                .expectNext(activeFork.branchId())
                .verifyComplete();

        InOrder order = inOrder(repository);
        order.verify(repository).lockSession(sessionId);
        order.verify(repository).ensureDefaultBranch(sessionId, "alice");
        order.verify(repository).lockUserTurn(sessionId, turnId);
        order.verify(repository).lockActiveBranch(sessionId);
        order.verify(repository).insertFork(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(sessionId),
                org.mockito.ArgumentMatchers.eq(parent.branchId()),
                org.mockito.ArgumentMatchers.eq(turnId),
                org.mockito.ArgumentMatchers.eq("alice")
        );
        order.verify(repository).deactivate(parent);
        order.verify(repository).activate(insertedFork);
        order.verify(repository).copyActiveBindings(
                sessionId, parent.branchId(), activeFork.branchId(), turnId, "alice"
        );
    }

    @Test
    void editedPromptForkIsExclusiveAndDoesNotCopyParentSourceBindings() {
        UUID sessionId = ownedSession();
        UUID turnId = UUID.randomUUID();
        AgentChatBranch parent = branch(sessionId, UUID.randomUUID(), true, 3);
        AgentChatBranch insertedFork = new AgentChatBranch(
                UUID.randomUUID(), sessionId, "FORK", parent.branchId(), turnId, false, 0
        );
        AgentChatBranch activeFork = new AgentChatBranch(
                insertedFork.branchId(), sessionId, "FORK", parent.branchId(), turnId, true, 1
        );
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.ensureDefaultBranch(sessionId, "alice")).thenReturn(Mono.empty());
        when(repository.lockUserTurn(sessionId, turnId)).thenReturn(Mono.just(true));
        when(repository.lockActiveBranch(sessionId)).thenReturn(Mono.just(parent));
        when(repository.insertEditedFork(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(sessionId),
                org.mockito.ArgumentMatchers.eq(parent.branchId()),
                org.mockito.ArgumentMatchers.eq(turnId),
                org.mockito.ArgumentMatchers.eq("alice")
        )).thenReturn(Mono.just(insertedFork));
        when(repository.deactivate(parent)).thenReturn(Mono.just(new AgentChatBranch(
                parent.branchId(), sessionId, "DEFAULT", null, null, false, 4
        )));
        when(repository.activate(insertedFork)).thenReturn(Mono.just(activeFork));

        StepVerifier.create(service.forkForEditedTurn(sessionId, turnId, "alice"))
                .expectNext(activeFork.branchId())
                .verifyComplete();

        verify(repository).insertEditedFork(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(sessionId),
                org.mockito.ArgumentMatchers.eq(parent.branchId()),
                org.mockito.ArgumentMatchers.eq(turnId),
                org.mockito.ArgumentMatchers.eq("alice")
        );
        verify(repository, never()).copyActiveBindings(any(), any(), any(), any(), any());
    }

    @Test
    void regenerateRejectsUserTurnOutsideCurrentServerTranscript() {
        UUID sessionId = ownedSession();
        UUID craftedInactiveTurn = UUID.randomUUID();
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.ensureDefaultBranch(sessionId, "alice")).thenReturn(Mono.empty());
        when(repository.lockUserTurn(sessionId, craftedInactiveTurn)).thenReturn(Mono.just(false));

        StepVerifier.create(service.forkForRegeneration(sessionId, craftedInactiveTurn, "alice"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResourceNotFoundException.class);
                    assertThat(error.getMessage()).doesNotContain(craftedInactiveTurn.toString());
                })
                .verify();

        verify(repository, never()).lockActiveBranch(sessionId);
    }

    @Test
    void assistantSelectorRejectsCrossSessionMessageWithoutDisclosingIt() {
        UUID sessionId = ownedSession();
        UUID foreignAssistant = UUID.randomUUID();
        AgentChatBranch current = branch(sessionId, UUID.randomUUID(), true, 2);
        when(repository.lockSession(sessionId)).thenReturn(Mono.empty());
        when(repository.lockActiveBranch(sessionId)).thenReturn(Mono.just(current));
        when(repository.lockAssistantBranch(sessionId, foreignAssistant)).thenReturn(Mono.empty());

        StepVerifier.create(service.switchToAssistant(sessionId, foreignAssistant))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResourceNotFoundException.class);
                    assertThat(error.getMessage()).doesNotContain(foreignAssistant.toString());
                })
                .verify();

        verify(repository, never()).deactivate(current);
    }

    @Test
    void foreignOwnedSessionIsMaskedAsNotFoundBeforeBranchLookup() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("bob")
                .build()));

        StepVerifier.create(service.resolveActiveBranch(sessionId, "alice"))
                .expectError(ResourceNotFoundException.class)
                .verify();

        verify(repository, never()).lockSession(sessionId);
    }

    private UUID ownedSession() {
        UUID sessionId = UUID.randomUUID();
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("alice")
                .build()));
        return sessionId;
    }

    private static AgentChatBranch branch(UUID sessionId, UUID branchId, boolean active, long version) {
        return new AgentChatBranch(branchId, sessionId, "DEFAULT", null, null, active, version);
    }
}
