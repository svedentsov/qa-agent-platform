package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.Request;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Server-side Source Registry boundary. UI caches and binding ACL snapshots are never authority. */
@Service
public class SourceResolutionService implements SourceEvidenceResolution {

    private final SourceRegistryRepository repository;
    private final AgentWorkflowProperties properties;
    private final ChatSessionService chatSessionService;
    private final SourceRegistryResolver resolver;
    private final SourceAclEvaluator aclEvaluator;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    SourceResolutionService(
            SourceRegistryRepository repository,
            AgentWorkflowProperties properties,
            ChatSessionService chatSessionService
    ) {
        this(repository, properties, chatSessionService,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    SourceResolutionService(
            SourceRegistryRepository repository,
            AgentWorkflowProperties properties,
            ChatSessionService chatSessionService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.chatSessionService = Objects.requireNonNull(chatSessionService, "chatSessionService");
        this.resolver = new SourceRegistryResolver();
        this.aclEvaluator = new SourceAclEvaluator();
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Mono<SourceHandle> resolve(SourceResolutionRequest request) {
        Objects.requireNonNull(request, "request");
        return whenEnabled(() -> withCurrentIdentity(identity -> verifyOwnedSession(request.sessionId())
                .then(Mono.defer(() -> registeredResolutionBranch(request)))
                .flatMap(branchExists -> branchExists
                        ? resolutionSnapshot(request)
                        : Mono.error(new SourceBindingValidationException(
                                SourceBindingValidationException.Code.BRANCH_NOT_IN_SESSION
                        )))
                .flatMap(snapshot -> enrichExplicitTarget(snapshot, request))
                .map(snapshot -> resolver.resolve(
                                request,
                                identity,
                                snapshot.sources(),
                                snapshot.versions(),
                                snapshot.bindings()
                        ).handle())));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Override
    public Mono<AuthorizedSource> resolveForEvidence(Request request) {
        Objects.requireNonNull(request, "request");
        SourceResolutionRequest internalRequest = new SourceResolutionRequest(
                request.sessionId(),
                request.activeBranchId(),
                request.acceptedTurnId(),
                request.explicitSourceId(),
                request.explicitVersionId(),
                request.exactNameOrAlias()
        );
        return resolve(internalRequest).map(handle -> (AuthorizedSource) handle);
    }

    private Mono<Boolean> registeredResolutionBranch(SourceResolutionRequest request) {
        return request.acceptedTurnId() == null
                ? repository.registeredActiveBranchReadOnly(request.sessionId(), request.activeBranchId())
                : repository.registeredBranchReadOnly(request.sessionId(), request.activeBranchId());
    }

    private Mono<SourceRegistrySnapshot> resolutionSnapshot(SourceResolutionRequest request) {
        return request.acceptedTurnId() == null
                ? repository.loadActiveSessionSnapshot(request.sessionId())
                : repository.loadAcceptedTurnSnapshot(
                        request.sessionId(), request.activeBranchId(), request.acceptedTurnId()
                );
    }

    /** User-facing bind path. Actor and binding kind are derived server-side and cannot be spoofed. */
    @Transactional
    public Mono<SourceHandle> bind(SourceBindingRequest request) {
        Objects.requireNonNull(request, "request");
        return whenEnabled(() -> withCurrentIdentity(identity -> {
            TrustedSourceBindingRequest trustedRequest = TrustedSourceBindingRequest.fromUser(
                    request,
                    actorId(identity)
            );
            return verifyOwnedSession(request.sessionId())
                    .then(Mono.defer(() -> prepareRegisteredBranch(
                            request.sessionId(),
                            request.branchId(),
                            actorId(identity) == null ? "authenticated-user" : actorId(identity)
                    )))
                    .then(Mono.defer(() -> validateBindingCoordinates(trustedRequest)))
                    .then(Mono.defer(() -> bindAuthorized(trustedRequest, identity)));
        }));
    }

    /** Trusted package-local path for future ingestion/system/tool writers. */
    @Transactional
    Mono<SourceHandle> bindTrusted(TrustedSourceBindingRequest request) {
        Objects.requireNonNull(request, "request");
        return whenEnabled(() -> withCurrentIdentity(identity -> verifyOwnedSession(request.sessionId())
                .then(Mono.defer(() -> prepareRegisteredBranch(
                        request.sessionId(),
                        request.branchId(),
                        actorId(identity) == null ? "authenticated-user" : actorId(identity)
                )))
                .then(Mono.defer(() -> validateBindingCoordinates(request)))
                .then(Mono.defer(() -> bindAuthorized(request, identity)))));
    }

    private Mono<SourceHandle> bindAuthorized(TrustedSourceBindingRequest request, RequestIdentity identity) {
        return repository.lockSourceById(request.sourceId())
                .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_FOUND, request.sourceId())))
                .flatMap(source -> {
                    if (!aclEvaluator.canRead(identity, source)) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, source.sourceId()));
                    }
                    if (source.deletedAt() != null) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_GONE, source.sourceId()));
                    }
                    UUID selectedVersionId = request.versionId() == null
                            ? source.currentVersionId()
                            : request.versionId();
                    if (selectedVersionId == null) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_NOT_READY, source.sourceId()));
                    }
                    return repository.lockVersion(source.sourceId(), selectedVersionId)
                            .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_FOUND, source.sourceId())))
                            .flatMap(version -> bindVersion(request, source, version));
                });
    }

    private Mono<Void> validateBindingCoordinates(TrustedSourceBindingRequest request) {
        return repository.registeredActiveBranch(request.sessionId(), request.branchId())
                .flatMap(branchBelongs -> {
                    if (!branchBelongs) {
                        return Mono.error(new SourceBindingValidationException(
                                SourceBindingValidationException.Code.BRANCH_NOT_IN_SESSION
                        ));
                    }
                    return repository.userMessageBelongsToSession(request.sessionId(), request.turnId())
                            .flatMap(turnBelongs -> turnBelongs
                                    ? Mono.<Void>empty()
                                    : Mono.error(new SourceBindingValidationException(
                                            SourceBindingValidationException.Code.TURN_NOT_IN_SESSION
                                    )));
                });
    }

    private Mono<Void> prepareRegisteredBranch(UUID sessionId, UUID branchId, String actorId) {
        return AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId).equals(branchId)
                ? repository.ensureDefaultBranch(sessionId, branchId, actorId)
                : Mono.empty();
    }

    private Mono<Void> verifyOwnedSession(UUID sessionId) {
        return chatSessionService.findAndVerifyOwnership(sessionId)
                .then()
                .onErrorMap(
                        AccessDeniedException.class,
                        error -> failure(SourceFailureCode.SOURCE_FORBIDDEN, null)
                )
                .onErrorMap(
                        ResourceNotFoundException.class,
                        error -> failure(SourceFailureCode.SOURCE_NOT_FOUND, null)
                );
    }

    private Mono<SourceHandle> bindVersion(
            TrustedSourceBindingRequest request,
            AgentSourceRecord source,
            AgentSourceVersionRecord version
    ) {
        if (version.status() == SourceLifecycleStatus.DELETED || version.deletedAt() != null) {
            return Mono.error(failure(SourceFailureCode.SOURCE_GONE, source.sourceId()));
        }
        if (version.status() != SourceLifecycleStatus.READY) {
            return Mono.error(failure(SourceFailureCode.SOURCE_NOT_READY, source.sourceId()));
        }
        SourceBindingInsert insert = SourceBindingInsert.from(
                request,
                source,
                version,
                idSource.next("source-binding"),
                timeSource.now()
        );
        return repository.upsertBinding(insert)
                .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_READY, source.sourceId())))
                .map(ignored -> version.toHandle(source));
    }

    private Mono<SourceRegistrySnapshot> enrichExplicitTarget(
            SourceRegistrySnapshot snapshot,
            SourceResolutionRequest request
    ) {
        if (!request.hasExplicitTarget()) {
            return Mono.just(snapshot);
        }

        return findVersion(snapshot, request.explicitVersionId()).flatMap(explicitVersion -> {
            UUID referencedSourceId = request.explicitSourceId() != null
                    ? request.explicitSourceId()
                    : explicitVersion.map(AgentSourceVersionRecord::sourceId).orElse(null);
            return findSource(snapshot, referencedSourceId).flatMap(source -> {
                UUID currentVersionId = request.explicitVersionId() == null
                        ? source.map(AgentSourceRecord::currentVersionId).orElse(null)
                        : null;
                Mono<Optional<AgentSourceVersionRecord>> effectiveVersion = request.explicitVersionId() == null
                        ? findVersion(snapshot, currentVersionId)
                        : Mono.just(explicitVersion);
                return effectiveVersion.map(version -> snapshot.with(
                        source.orElse(null),
                        version.orElse(null)
                ));
            });
        });
    }

    private Mono<Optional<AgentSourceRecord>> findSource(SourceRegistrySnapshot snapshot, UUID sourceId) {
        if (sourceId == null) {
            return Mono.just(Optional.empty());
        }
        Optional<AgentSourceRecord> existing = snapshot.sources().stream()
                .filter(source -> sourceId.equals(source.sourceId()))
                .findFirst();
        return existing.isPresent()
                ? Mono.just(existing)
                : repository.findSourceById(sourceId).map(Optional::of).defaultIfEmpty(Optional.empty());
    }

    private Mono<Optional<AgentSourceVersionRecord>> findVersion(
            SourceRegistrySnapshot snapshot,
            UUID versionId
    ) {
        if (versionId == null) {
            return Mono.just(Optional.empty());
        }
        Optional<AgentSourceVersionRecord> existing = snapshot.versions().stream()
                .filter(version -> versionId.equals(version.versionId()))
                .findFirst();
        return existing.isPresent()
                ? Mono.just(existing)
                : repository.findVersionById(versionId).map(Optional::of).defaultIfEmpty(Optional.empty());
    }

    private <T> Mono<T> withCurrentIdentity(Function<RequestIdentity, Mono<T>> operation) {
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, null));
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            if (identity == null) {
                return Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, null));
            }
            return operation.apply(identity);
        });
    }

    private <T> Mono<T> whenEnabled(java.util.function.Supplier<Mono<T>> operation) {
        return Mono.defer(() -> properties.isSourceRegistryEnabled()
                ? operation.get()
                : Mono.error(new IllegalStateException("Source Registry is disabled")));
    }

    private static String actorId(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId();
        }
        return identity.username() == null || identity.username().isBlank() ? null : identity.username();
    }

    private static SourceResolutionException failure(SourceFailureCode code, UUID sourceId) {
        return new SourceResolutionException(code, sourceId);
    }
}
