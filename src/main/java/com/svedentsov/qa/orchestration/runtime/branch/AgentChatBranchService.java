package com.svedentsov.qa.orchestration.runtime.branch;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Server-authoritative lifecycle for normal, regenerated and explicitly selected chat branches. */
@Service
public class AgentChatBranchService {

    private static final String BRANCH_NOT_FOUND = "Chat branch selection was not found.";

    private final AgentChatBranchRepository repository;
    private final ChatSessionRepository chatSessionRepository;
    private final SecurityContextAccessor securityContextAccessor;

    public AgentChatBranchService(
            AgentChatBranchRepository repository,
            ChatSessionRepository chatSessionRepository,
            SecurityContextAccessor securityContextAccessor
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.chatSessionRepository = Objects.requireNonNull(chatSessionRepository, "chatSessionRepository");
        this.securityContextAccessor = Objects.requireNonNull(securityContextAccessor, "securityContextAccessor");
    }

    /** Resolves and locks the session's single active branch, creating its canonical default once. */
    @Transactional
    public Mono<UUID> resolveActiveBranch(UUID sessionId, String actorId) {
        Objects.requireNonNull(sessionId, "sessionId");
        return verifyOwnedSession(sessionId, actorId)
                .then(Mono.defer(() -> repository.lockSession(sessionId)))
                .then(Mono.defer(() -> repository.ensureDefaultBranch(sessionId, safeActor(actorId))))
                .then(Mono.defer(() -> repository.lockActiveBranch(sessionId)))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Owned chat session has no active durable branch"
                )))
                .map(AgentChatBranch::branchId);
    }

    /**
     * Creates a durable fork at an exact USER turn and copies the parent's exact active source
     * coordinates before any runtime work can start on the fork.
     */
    @Transactional
    public Mono<UUID> forkForRegeneration(UUID sessionId, UUID forkPointTurnId, String actorId) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(forkPointTurnId, "forkPointTurnId");
        String actor = safeActor(actorId);
        return verifyOwnedSession(sessionId, actorId)
                .then(Mono.defer(() -> repository.lockSession(sessionId)))
                .then(Mono.defer(() -> repository.ensureDefaultBranch(sessionId, actor)))
                .then(Mono.defer(() -> repository.lockUserTurn(sessionId, forkPointTurnId)))
                .flatMap(valid -> valid
                        ? repository.lockActiveBranch(sessionId)
                        : Mono.error(new ResourceNotFoundException(BRANCH_NOT_FOUND)))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(BRANCH_NOT_FOUND)))
                .flatMap(parent -> {
                    UUID forkId = UUID.randomUUID();
                    return repository.insertFork(
                                    forkId,
                                    sessionId,
                                    parent.branchId(),
                                    forkPointTurnId,
                                    actor
                            )
                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                    "Durable fork insert returned no row"
                            )))
                            .flatMap(fork -> repository.deactivate(parent)
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Active branch changed during fork CAS"
                                    )))
                                    .then(repository.activate(fork)
                                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                                    "Fork activation failed CAS"
                                            )))
                                    )
                                    .flatMap(activeFork -> repository.copyActiveBindings(
                                                    sessionId,
                                                    parent.branchId(),
                                                    activeFork.branchId(),
                                                    forkPointTurnId,
                                                    actor
                                            )
                                            .thenReturn(activeFork.branchId())));
                });
    }

    /** Selects the durable branch recorded on an owned-session ASSISTANT message. */
    @Transactional
    public Mono<UUID> switchToAssistant(UUID sessionId, UUID assistantMessageId) {
        return switchToAssistant(sessionId, assistantMessageId, null);
    }

    /**
     * The actor is supplied by the authenticated caller before crossing the Flow compatibility
     * boundary. It is used only if that boundary has no Reactor request context; ownership is
     * still checked against the durable chat session before any branch is changed.
     */
    @Transactional
    public Mono<UUID> switchToAssistant(UUID sessionId, UUID assistantMessageId, String actorId) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        return verifyOwnedSession(sessionId, actorId)
                .then(Mono.defer(() -> repository.lockSession(sessionId)))
                .then(Mono.defer(() -> repository.lockActiveBranch(sessionId)))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(BRANCH_NOT_FOUND)))
                .flatMap(current -> repository.lockAssistantBranch(sessionId, assistantMessageId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(BRANCH_NOT_FOUND)))
                        .flatMap(target -> {
                            if (current.branchId().equals(target.branchId())) {
                                return Mono.just(target.branchId());
                            }
                            return repository.deactivate(current)
                                    .switchIfEmpty(Mono.error(new IllegalStateException(
                                            "Active branch changed during switch CAS"
                                    )))
                                    .then(repository.activate(target)
                                            .switchIfEmpty(Mono.error(new IllegalStateException(
                                                    "Selected branch changed during switch CAS"
                                            )))
                                    )
                                    .map(AgentChatBranch::branchId);
                        }));
    }

    @Transactional(readOnly = true)
    public Mono<UUID> findActiveBranchId(UUID sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        return repository.findActiveBranchId(sessionId);
    }

    private Mono<ChatSession> verifyOwnedSession(UUID sessionId) {
        return verifyOwnedSession(sessionId, null);
    }

    private Mono<ChatSession> verifyOwnedSession(UUID sessionId, String carriedActorId) {
        return currentUsername(carriedActorId)
                .flatMap(username -> chatSessionRepository.findById(sessionId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Chat session was not found."
                        )))
                        .flatMap(session -> Objects.equals(username, session.getUserName())
                                ? Mono.just(session)
                                : Mono.error(new ResourceNotFoundException(
                                        "Chat session was not found."
                                ))));
    }

    private Mono<String> currentUsername(String carriedActorId) {
        return securityContextAccessor.getCurrentUsername()
                .onErrorResume(IllegalStateException.class, error -> hasText(carriedActorId)
                        ? Mono.just(carriedActorId.trim())
                        : Mono.error(error));
    }

    private static String safeActor(String actorId) {
        return actorId == null || actorId.isBlank() ? "authenticated-user" : actorId.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
