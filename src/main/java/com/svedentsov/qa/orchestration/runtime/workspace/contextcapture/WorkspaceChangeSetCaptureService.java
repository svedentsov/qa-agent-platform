package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskDispatcher;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureContracts.*;

@Service
public final class WorkspaceChangeSetCaptureService {

    static final int RECOVERY_BATCH_SIZE = 20;
    static final Duration LEASE_TTL = Duration.ofMinutes(2);

    private final WorkspaceChangeSetCaptureRepository repository;
    private final SecurityContextAccessor securityContextAccessor;
    private final OrchestrationIdSource idSource;
    private final AgentTaskBoardService taskBoardService;
    private final AgentTaskDispatcher taskDispatcher;
    private final String workerId = "workspace-context-capture-" + UUID.randomUUID();

    public WorkspaceChangeSetCaptureService(
            WorkspaceChangeSetCaptureRepository repository,
            SecurityContextAccessor securityContextAccessor,
            OrchestrationIdSource idSource,
            AgentTaskBoardService taskBoardService,
            AgentTaskDispatcher taskDispatcher
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.securityContextAccessor = Objects.requireNonNull(
                securityContextAccessor, "securityContextAccessor");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.taskBoardService = Objects.requireNonNull(taskBoardService, "taskBoardService");
        this.taskDispatcher = Objects.requireNonNull(taskDispatcher, "taskDispatcher");
    }

    public Mono<CaptureView> create(
            AssistantScope scope,
            String baseRef,
            String headRef,
            String idempotencyKey
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        String exactBase = safeRef(baseRef, "baseRef");
        String exactHead = safeRef(headRef, "headRef");
        if (exactBase.equals(exactHead)) {
            return Mono.error(new IllegalArgumentException("baseRef and headRef must differ"));
        }
        return trustedActor().flatMap(actor -> repository.start(new StartCommand(
                        idSource.next("workspace-change-set-capture"),
                        idSource.next("workspace-change-set-capture-run"),
                        idSource.next("workspace-change-set-capture-step"),
                        idSource.next("workspace-change-set-capture-task"),
                        exactScope, exactBase, exactHead, actor, idempotencyKey))
                .flatMap(started -> dispatch(started.taskId())
                        .then(Mono.defer(() -> repository.find(
                                exactScope, started.captureId())))));
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    Mono<Void> recoverQueued() {
        return repository.recoverStaleTaskIds(RECOVERY_BATCH_SIZE)
                .thenMany(repository.findQueuedTaskIds(RECOVERY_BATCH_SIZE))
                .concatMap(this::dispatch)
                .then();
    }

    private Mono<Void> dispatch(UUID taskId) {
        UUID exactTaskId = Objects.requireNonNull(taskId, "taskId");
        return taskBoardService.getTask(exactTaskId)
                .flatMap(task -> task.getStatus() == AgentTaskStatus.QUEUED
                        ? taskBoardService.claimTask(task, workerId, LEASE_TTL)
                                .flatMap(claim -> taskDispatcher.runClaim(claim, LEASE_TTL))
                        : Mono.empty())
                .then();
    }

    private Mono<String> trustedActor() {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId()) ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.trim()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_TRUSTED_CONTEXT_CAPTURE_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
