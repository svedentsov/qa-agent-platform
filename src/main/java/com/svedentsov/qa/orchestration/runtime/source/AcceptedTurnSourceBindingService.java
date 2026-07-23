package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Atomic Source Registry side of accepting a USER turn. Explicit legacy ids resolve to the
 * current immutable version under current ACL, while attachment-free turns copy the prior branch
 * selection as pinned INHERITED rows. Pre-READY versions are bound durably so the accepted turn is
 * not lost; execution reports typed SOURCE_NOT_READY until ingestion completes. UI attachment JSON
 * is never read here.
 */
@Service
public class AcceptedTurnSourceBindingService {

    private final SourceRegistryRepository repository;
    private final AgentWorkflowProperties properties;
    private final ChatSessionService chatSessionService;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final SourceAclEvaluator aclEvaluator = new SourceAclEvaluator();
    private final SourceContinuationPolicy continuationPolicy = new SourceContinuationPolicy();

    public AcceptedTurnSourceBindingService(
            SourceRegistryRepository repository,
            AgentWorkflowProperties properties,
            ChatSessionService chatSessionService
    ) {
        this(repository, properties, chatSessionService,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    public AcceptedTurnSourceBindingService(
            SourceRegistryRepository repository,
            AgentWorkflowProperties properties,
            ChatSessionService chatSessionService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.chatSessionService = Objects.requireNonNull(chatSessionService, "chatSessionService");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    /** Participates in TurnAcceptanceService's transaction; any failure rolls back the USER turn. */
    @Transactional
    public Mono<AcceptedTurnSourceContext> bindAcceptedTurn(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds
    ) {
        return bindAcceptedTurn(
                sessionId,
                branchId,
                turnId,
                fileIds,
                knowledgePageIds,
                "?",
                AssistantInteractionMode.AGENT
        );
    }

    /** Participates in TurnAcceptanceService's transaction and applies continuation semantics. */
    @Transactional
    public Mono<AcceptedTurnSourceContext> bindAcceptedTurn(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            String userContent,
            AssistantInteractionMode interactionMode
    ) {
        return Mono.defer(() -> {
            validateExplicitIds(fileIds, knowledgePageIds);
            if (!properties.isSourceRegistryEnabled()) {
                return Mono.just(AcceptedTurnSourceContext.disabled(fileIds, knowledgePageIds));
            }
            requireCoordinates(sessionId, branchId, turnId);
            return withCurrentIdentity(identity -> verifyOwnedSession(sessionId)
                    .then(Mono.defer(() -> prepareRegisteredBranch(
                            sessionId,
                            branchId,
                            actorId(identity)
                    )))
                    .then(Mono.defer(() -> repository.registeredActiveBranch(sessionId, branchId)))
                    .flatMap(registered -> registered
                            ? repository.userMessageBelongsToSession(sessionId, turnId)
                                    .flatMap(accepted -> accepted
                                            ? Mono.<Void>empty()
                                            : Mono.error(new SourceBindingValidationException(
                                                    SourceBindingValidationException.Code.TURN_NOT_IN_SESSION
                                            )))
                            : Mono.error(new SourceBindingValidationException(
                                    SourceBindingValidationException.Code.BRANCH_NOT_IN_SESSION
                            )))
                    .then(Mono.defer(() -> repository
                            .lockActiveBranchBindings(sessionId, branchId)
                            .collectList()
                            .flatMap(active -> repository
                                    .lockBranchBindingsForTurn(sessionId, branchId, turnId)
                                    .collectList()
                                    .map(existing -> new BindingSnapshot(active, existing)))))
                    .flatMap(bindings -> hasExplicit(fileIds, knowledgePageIds)
                            ? bindExplicit(
                                    sessionId,
                                    branchId,
                                    turnId,
                                    fileIds,
                                    knowledgePageIds,
                                    bindings.existingTurn(),
                                    identity
                            )
                            : inherit(
                                    sessionId,
                                    branchId,
                                    turnId,
                                    bindings.active(),
                                    bindings.existingTurn(),
                                    identity,
                                    userContent,
                                    interactionMode
                            )));
        });
    }

    private Mono<AcceptedTurnSourceContext> bindExplicit(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds,
            List<AgentSourceBindingRecord> existingTurnBindings,
            RequestIdentity identity
    ) {
        return resolveExplicitTargets(fileIds, knowledgePageIds, identity)
                .map(ExplicitTargetResolution::resolved)
                .onErrorResume(
                        SourceResolutionException.class,
                        failure -> Mono.just(ExplicitTargetResolution.rejected(failure))
                )
                .flatMap(resolution -> {
                    if (resolution.failure() != null) {
                        return repository.deactivateActiveBranchBindings(
                                        sessionId,
                                        branchId,
                                        timeSource.now()
                                )
                                .thenReturn(AcceptedTurnSourceContext.rejected(
                                        fileIds,
                                        knowledgePageIds,
                                        resolution.failure()
                                ));
                    }
                    List<AuthorizedTarget> explicitTargets = resolution.targets();
                    return authorizeUniqueBindings(existingTurnBindings, identity)
                        .flatMap(existingTurnTargets -> {
                            if (!existingTurnTargets.isEmpty()) {
                                if (!keys(existingTurnTargets).equals(keys(explicitTargets))) {
                                    return Mono.error(new SourceBindingValidationException(
                                            SourceBindingValidationException.Code.TURN_BINDING_CONFLICT
                                    ));
                                }
                                return context(existingTurnTargets, true);
                            }
                            Instant now = timeSource.now();
                            return repository.deactivateActiveBranchBindings(sessionId, branchId, now)
                                    .thenMany(Flux.fromIterable(explicitTargets)
                                            .concatMap(target -> persist(
                                                    sessionId,
                                                    branchId,
                                                    turnId,
                                                    target,
                                                    SourceBindingType.EXPLICIT,
                                                    SourceBindingActor.USER,
                                                    actorId(identity),
                                                    now
                                            )))
                                    .collectList()
                                    .flatMap(targets -> context(targets, true));
                        });
                });
    }

    private Mono<AcceptedTurnSourceContext> inherit(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            List<AgentSourceBindingRecord> active,
            List<AgentSourceBindingRecord> existingTurnBindings,
            RequestIdentity identity,
            String userContent,
            AssistantInteractionMode interactionMode
    ) {
        return authorizeUniqueBindings(existingTurnBindings, identity)
                .flatMap(existing -> {
                    if (!existing.isEmpty()) {
                        return context(existing, true);
                    }
                    if (!continuationPolicy.shouldInherit(userContent, interactionMode)) {
                        return breakContext(sessionId, branchId);
                    }
                    return authorizeUniqueBindings(active, identity)
                            .flatMap(targets -> {
                                if (targets.isEmpty()) {
                                    return Mono.just(AcceptedTurnSourceContext.empty(true));
                                }
                                String mentionedName = continuationPolicy.mentionedSourceName(userContent);
                                if (mentionedName != null && targets.stream().noneMatch(
                                        target -> continuationPolicy.matches(mentionedName, target.source()))) {
                                    return repository.deactivateActiveBranchBindings(
                                                    sessionId,
                                                    branchId,
                                                    timeSource.now()
                                            )
                                            .thenReturn(AcceptedTurnSourceContext.rejected(
                                                    List.of(),
                                                    List.of(),
                                                    failure(SourceFailureCode.SOURCE_NOT_FOUND, null)
                                            ));
                                }
                                Instant now = timeSource.now();
                                return Flux.fromIterable(targets)
                                        .concatMap(target -> persist(
                                                sessionId,
                                                branchId,
                                                turnId,
                                                target,
                                                SourceBindingType.INHERITED,
                                                SourceBindingActor.SYSTEM,
                                                actorId(identity),
                                                now
                                        ))
                                        .collectList()
                                        .flatMap(this::inheritedContext);
                            });
                })
                // A follow-up is already an accepted user action. If the previously selected
                // source was revoked, deleted or otherwise became unreadable, preserve that turn
                // and carry the typed failure into runtime persistence. Propagating the lookup
                // error from this transactional boundary rolls the USER row back and leaves the
                // browser with a terminal task that can never be reconstructed from chat history.
                .onErrorResume(
                        SourceResolutionException.class,
                        failure -> Mono.just(AcceptedTurnSourceContext.rejected(
                                List.of(),
                                List.of(),
                                failure
                        ))
                );
    }

    private Mono<AcceptedTurnSourceContext> breakContext(UUID sessionId, UUID branchId) {
        return repository.deactivateActiveBranchBindings(sessionId, branchId, timeSource.now())
                .thenReturn(AcceptedTurnSourceContext.empty(true));
    }

    /**
     * Keep the immutable version pinned for lineage, but fail the new turn when the source has
     * moved on. Rebinding silently to the current version would destroy reproducibility, while
     * reading the old chunk would violate the stale-version fail-closed contract.
     */
    private Mono<AcceptedTurnSourceContext> inheritedContext(List<AuthorizedTarget> targets) {
        SourceResolutionException stale = targets.stream()
                .filter(target -> target.source().currentVersionId() != null)
                .filter(target -> !target.source().currentVersionId().equals(target.version().versionId()))
                .findFirst()
                .map(target -> failure(
                        SourceFailureCode.STALE_SOURCE_VERSION,
                        target.source().sourceId()
                ))
                .orElse(null);
        return context(targets, true).map(context -> stale == null
                ? context
                : new AcceptedTurnSourceContext(
                        context.fileIds(),
                        context.knowledgePageIds(),
                        context.sourceHandles(),
                        true,
                        stale
                ));
    }

    private Mono<List<AuthorizedTarget>> resolveExplicitTargets(
            List<UUID> fileIds,
            List<UUID> pageIds,
            RequestIdentity identity
    ) {
        List<OriginRequest> requests = new ArrayList<>();
        distinct(fileIds).forEach(id -> requests.add(new OriginRequest(SourceOriginType.FILE_METADATA, id)));
        distinct(pageIds).forEach(id -> requests.add(new OriginRequest(SourceOriginType.KNOWLEDGE_PAGE, id)));
        return Flux.fromIterable(requests)
                .concatMap(request -> resolveExplicitOrigin(request, identity))
                .collectList()
                .map(AcceptedTurnSourceBindingService::mergeTargets);
    }

    private Mono<AuthorizedTarget> resolveExplicitOrigin(OriginRequest request, RequestIdentity identity) {
        return repository.findLegacyOrigin(request.type(), request.id())
                .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_FOUND, request.id())))
                .flatMap(origin -> {
                    if (origin.versionId() == null || !isReconciled(origin)) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_NOT_READY, origin.sourceId()));
                    }
                    return authorize(origin.sourceId(), origin.versionId(), identity, true)
                            .map(target -> target.withOrigins(List.of(origin)));
                });
    }

    private Mono<List<AuthorizedTarget>> authorizeUniqueBindings(
            List<AgentSourceBindingRecord> bindings,
            RequestIdentity identity
    ) {
        Map<TargetKey, AgentSourceBindingRecord> unique = new LinkedHashMap<>();
        for (AgentSourceBindingRecord binding : bindings) {
            unique.putIfAbsent(new TargetKey(binding.sourceId(), binding.versionId()), binding);
        }
        return Flux.fromIterable(unique.values())
                .concatMap(binding -> authorize(binding.sourceId(), binding.versionId(), identity, false)
                        .flatMap(target -> origins(binding, target)
                                .map(target::withOrigins)))
                .collectList();
    }

    private Mono<List<SourceOriginLink>> origins(
            AgentSourceBindingRecord binding,
            AuthorizedTarget target
    ) {
        return repository.findBindingOrigins(binding.bindingId())
                .collectList()
                .flatMap(origins -> origins.isEmpty()
                        ? repository.findOrigins(target.source().sourceId(), target.version().versionId()).collectList()
                        : Mono.just(origins));
    }

    private Mono<AuthorizedTarget> authorize(
            UUID sourceId,
            UUID versionId,
            RequestIdentity identity,
            boolean requireCurrentVersion
    ) {
        return repository.lockSourceById(sourceId)
                .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_FOUND, sourceId)))
                .flatMap(source -> {
                    if (!aclEvaluator.canRead(identity, source)) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, sourceId));
                    }
                    if (source.deletedAt() != null) {
                        return Mono.error(failure(SourceFailureCode.SOURCE_GONE, sourceId));
                    }
                    if (requireCurrentVersion && !versionId.equals(source.currentVersionId())) {
                        return Mono.error(failure(SourceFailureCode.STALE_SOURCE_VERSION, sourceId));
                    }
                    return repository.lockVersion(sourceId, versionId)
                            .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_FOUND, sourceId)))
                            .flatMap(version -> {
                                if (version.status() == SourceLifecycleStatus.DELETED || version.deletedAt() != null) {
                                    return Mono.error(failure(SourceFailureCode.SOURCE_GONE, sourceId));
                                }
                                return Mono.just(new AuthorizedTarget(source, version, List.of()));
                            });
                });
    }

    private Mono<AuthorizedTarget> persist(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            AuthorizedTarget target,
            SourceBindingType type,
            SourceBindingActor actor,
            String actorId,
            Instant now
    ) {
        TrustedSourceBindingRequest request = new TrustedSourceBindingRequest(
                sessionId,
                branchId,
                turnId,
                target.source().sourceId(),
                target.version().versionId(),
                type,
                target.source().displayName(),
                actor,
                actorId
        );
        SourceBindingInsert insert = SourceBindingInsert.from(
                request,
                target.source(),
                target.version(),
                idSource.next("accepted-turn-source-binding"),
                now
        );
        return repository.upsertBinding(insert)
                .switchIfEmpty(Mono.error(failure(SourceFailureCode.SOURCE_NOT_READY, target.source().sourceId())))
                .flatMap(binding -> Flux.fromIterable(target.origins())
                        .concatMap(origin -> repository.insertBindingOrigin(binding.bindingId(), origin))
                        .then(Mono.just(target)));
    }

    private Mono<AcceptedTurnSourceContext> context(List<AuthorizedTarget> targets, boolean registryApplied) {
        List<UUID> fileIds = new ArrayList<>();
        List<UUID> pageIds = new ArrayList<>();
        List<SourceHandle> handles = new ArrayList<>();
        for (AuthorizedTarget target : targets) {
            handles.add(target.version().toHandle(target.source()));
            for (SourceOriginLink origin : target.origins()) {
                if (origin.originType() == SourceOriginType.FILE_METADATA) {
                    fileIds.add(origin.originId());
                } else if (origin.originType() == SourceOriginType.KNOWLEDGE_PAGE) {
                    pageIds.add(origin.originId());
                }
            }
        }
        return Mono.just(new AcceptedTurnSourceContext(fileIds, pageIds, handles, registryApplied));
    }

    private Mono<Void> verifyOwnedSession(UUID sessionId) {
        return chatSessionService.findAndVerifyOwnership(sessionId)
                .then()
                .onErrorMap(AccessDeniedException.class,
                        error -> failure(SourceFailureCode.SOURCE_FORBIDDEN, null))
                .onErrorMap(ResourceNotFoundException.class,
                        error -> failure(SourceFailureCode.SOURCE_NOT_FOUND, null));
    }

    private Mono<Void> prepareRegisteredBranch(UUID sessionId, UUID branchId, String actorId) {
        UUID canonical = AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId);
        return canonical.equals(branchId)
                ? repository.ensureDefaultBranch(sessionId, branchId, actorId)
                : Mono.empty();
    }

    private <T> Mono<T> withCurrentIdentity(Function<RequestIdentity, Mono<T>> operation) {
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, null));
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            return identity == null
                    ? Mono.error(failure(SourceFailureCode.SOURCE_FORBIDDEN, null))
                    : operation.apply(identity);
        });
    }

    private static void requireCoordinates(UUID sessionId, UUID branchId, UUID turnId) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(branchId, "branchId");
        Objects.requireNonNull(turnId, "turnId");
    }

    private static void validateExplicitIds(List<UUID> fileIds, List<UUID> pageIds) {
        if ((fileIds != null && fileIds.stream().anyMatch(Objects::isNull))
                || (pageIds != null && pageIds.stream().anyMatch(Objects::isNull))) {
            throw failure(SourceFailureCode.SOURCE_NOT_FOUND, null);
        }
    }

    private static boolean hasExplicit(List<UUID> fileIds, List<UUID> pageIds) {
        return !distinct(fileIds).isEmpty() || !distinct(pageIds).isEmpty();
    }

    private static boolean isReconciled(SourceOriginLink origin) {
        return switch (origin.originType()) {
            case FILE_METADATA -> "MIGRATED".equals(origin.state());
            case KNOWLEDGE_PAGE -> "RECONCILED".equals(origin.state());
        };
    }

    private static List<AuthorizedTarget> mergeTargets(List<AuthorizedTarget> targets) {
        Map<TargetKey, AuthorizedTarget> merged = new LinkedHashMap<>();
        Map<UUID, UUID> versionBySource = new LinkedHashMap<>();
        for (AuthorizedTarget target : targets) {
            UUID previousVersion = versionBySource.putIfAbsent(
                    target.source().sourceId(),
                    target.version().versionId()
            );
            if (previousVersion != null && !previousVersion.equals(target.version().versionId())) {
                throw failure(SourceFailureCode.STALE_SOURCE_VERSION, target.source().sourceId());
            }
            TargetKey key = new TargetKey(target.source().sourceId(), target.version().versionId());
            merged.merge(key, target, AuthorizedTarget::mergeOrigins);
        }
        return List.copyOf(merged.values());
    }

    private static Set<TargetKey> keys(Collection<AuthorizedTarget> targets) {
        Set<TargetKey> keys = new LinkedHashSet<>();
        targets.forEach(target -> keys.add(new TargetKey(
                target.source().sourceId(),
                target.version().versionId()
        )));
        return Set.copyOf(keys);
    }

    private static List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().distinct().toList();
    }

    private static String actorId(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId();
        }
        return identity.username() == null || identity.username().isBlank()
                ? "authenticated-user"
                : identity.username();
    }

    private static SourceResolutionException failure(SourceFailureCode code, UUID sourceId) {
        return new SourceResolutionException(code, sourceId);
    }

    private record OriginRequest(SourceOriginType type, UUID id) {
    }

    private record TargetKey(UUID sourceId, UUID versionId) {
    }

    private record BindingSnapshot(
            List<AgentSourceBindingRecord> active,
            List<AgentSourceBindingRecord> existingTurn
    ) {
    }

    private record ExplicitTargetResolution(
            List<AuthorizedTarget> targets,
            SourceResolutionException failure
    ) {
        private ExplicitTargetResolution {
            targets = List.copyOf(targets == null ? List.of() : targets);
        }

        private static ExplicitTargetResolution resolved(List<AuthorizedTarget> targets) {
            return new ExplicitTargetResolution(targets, null);
        }

        private static ExplicitTargetResolution rejected(SourceResolutionException failure) {
            return new ExplicitTargetResolution(
                    List.of(),
                    Objects.requireNonNull(failure, "failure")
            );
        }
    }

    private record AuthorizedTarget(
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            List<SourceOriginLink> origins
    ) {
        private AuthorizedTarget {
            source = Objects.requireNonNull(source, "source");
            version = Objects.requireNonNull(version, "version");
            origins = List.copyOf(origins == null ? List.of() : origins);
        }

        AuthorizedTarget withOrigins(List<SourceOriginLink> nextOrigins) {
            return new AuthorizedTarget(source, version, nextOrigins);
        }

        AuthorizedTarget mergeOrigins(AuthorizedTarget other) {
            List<SourceOriginLink> merged = new ArrayList<>(origins);
            other.origins.forEach(origin -> {
                if (!merged.contains(origin)) {
                    merged.add(origin);
                }
            });
            return new AuthorizedTarget(source, version, merged);
        }
    }
}
