package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.J7ReleaseContextContracts.*;

@Service
public final class J7ReleaseContextService {

    private final J7ReleaseContextRepository repository;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;

    public J7ReleaseContextService(
            J7ReleaseContextRepository repository,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
    }

    public Flux<SourceRunOption> eligibleRuns(AssistantScope scope) {
        return repository.eligibleRuns(Objects.requireNonNull(scope, "scope"));
    }

    public Mono<CaptureView> create(
            AssistantScope scope,
            J7ReleaseContextApiDtos.CreateRequest request
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        J7ReleaseContextApiDtos.CreateRequest body = Objects.requireNonNull(request, "request");
        return trustedActor().flatMap(actor -> repository.create(new CreateCommand(
                ids.next("j7-release-context-capture"),
                ids.next("j7-release-context-run"),
                ids.next("j7-release-candidate-step"),
                ids.next("j7-release-candidate-task"),
                ids.next("j7-release-candidate-artifact"),
                ids.next("j7-release-candidate-receipt"),
                ids.next("j7-release-candidate-evidence"),
                ids.next("j7-quality-evidence-step"),
                ids.next("j7-quality-evidence-task"),
                ids.next("j7-quality-evidence-artifact"),
                ids.next("j7-quality-evidence-receipt"),
                ids.next("j7-quality-evidence-evidence"),
                exactScope, body.releaseId(), body.releaseVersion(), body.candidateId(),
                body.environment(), body.sourceRuns(), actor, body.idempotencyKey())));
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    public Mono<CaptureView> findByAssistantRun(AssistantScope scope, UUID assistantRunId) {
        return repository.findByAssistantRun(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(assistantRunId, "assistantRunId"));
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId()) ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.strip()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J7_RELEASE_CONTEXT_TRUSTED_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
