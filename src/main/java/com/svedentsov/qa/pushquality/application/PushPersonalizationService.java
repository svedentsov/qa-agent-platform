package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicy;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicyPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadiness;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadinessStatus;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .IncrementalLiftReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationRequest;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationActionSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishBanditPolicyCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishExperimentCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PublishUserContextCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordOutcomeCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RecordSendEventCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .RegisterActionCommand;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEventType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ShuffleTestReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSummary;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts.DecisionScope;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationIdentity;
import com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .PersonalizationDecisionScope;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain
        .PushPersonalizationContracts.NO_SEND_ACTION_REF;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationKind.PERSONALIZATION_DECISION;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationKind.PERSONALIZATION_OUTCOME;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .OperationKind.PERSONALIZATION_SEND;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .framedFingerprint;
import static com.svedentsov.qa.pushquality.domain.PushOperationContracts
        .identity;

/**
 * Authorized application service for personalization evidence and analysis.
 */
@Service
public final class PushPersonalizationService {

    private static final Duration MAXIMUM_CONTEXT_LIFETIME =
            Duration.ofDays(90);
    private static final Duration OUTCOME_MATURITY_WINDOW =
            Duration.ofDays(7);
    private static final int MAXIMUM_LIST_LIMIT = 200;
    private static final int MAXIMUM_ANALYSIS_SAMPLES = 100_000;

    private final PushProjectScopeAuthorizer authorizer;
    private final PushPersonalizationPort persistence;
    private final PushPersonalizationEvaluationEngine evaluation;
    private final PushPersonalizationAnalyticsEngine analytics;
    private final ObjectMapper canonicalMapper;
    private final Clock clock;

    public PushPersonalizationService(
            PushProjectScopeAuthorizer authorizer,
            PushPersonalizationPort persistence,
            PushPersonalizationEvaluationEngine evaluation,
            PushPersonalizationAnalyticsEngine analytics,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.authorizer = authorizer;
        this.persistence = persistence;
        this.evaluation = evaluation;
        this.analytics = analytics;
        this.canonicalMapper = objectMapper.copy()
                .configure(
                        MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                        true
                )
                .configure(
                        SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                        true
                );
        this.clock = clock;
    }

    public Mono<UserContextSnapshot> publishContext(
            UUID projectId,
            String subjectKeyHash,
            UserContextPayload payload,
            Instant expiresAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(payload, "payload");
        return authorizer.requireProjectAccess(projectId)
                .flatMap(identity -> {
                    Instant now = clock.instant();
                    if (expiresAt == null
                            || expiresAt.isAfter(
                            now.plus(MAXIMUM_CONTEXT_LIFETIME)
                    )) {
                        return Mono.error(new PushQualityFailure(
                                FailureKind.BAD_REQUEST,
                                "CONTEXT_LIFETIME_EXCEEDS_90_DAYS"
                        ));
                    }
                    return persistence.publishContext(
                            new PublishUserContextCommand(
                                    UUID.randomUUID(),
                                    projectId,
                                    subjectKeyHash,
                                    payload,
                                    fingerprint(Map.of(
                                            "payload",
                                            payload,
                                            "expiresAt",
                                            expiresAt
                                    )),
                                    actor(identity),
                                    now,
                                    expiresAt
                            )
                    );
                });
    }

    public Mono<UserContextSnapshot> getContext(
            UUID projectId,
            UUID contextId
    ) {
        return authorize(projectId)
                .then(requiredContext(projectId, contextId));
    }

    public Flux<UserContextSummary> listContexts(
            UUID projectId,
            int limit
    ) {
        return authorize(projectId).thenMany(
                persistence.listContexts(
                        projectId,
                        boundedLimit(limit)
                )
        );
    }

    public Mono<PersonalizationAction> registerAction(
            UUID projectId,
            String actionRef,
            UUID rowEvaluationId,
            ActionMetadata metadata
    ) {
        Objects.requireNonNull(metadata, "metadata");
        return authorizer.requireProjectAccess(projectId)
                .flatMap(identity -> persistence.registerAction(
                        new RegisterActionCommand(
                                UUID.randomUUID(),
                                projectId,
                                actionRef,
                                rowEvaluationId,
                                metadata,
                                fingerprint(metadata),
                                actor(identity),
                                clock.instant()
                        )
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "ACTION_SOURCE_MUST_BE_AVAILABLE_COMPLETED_PASS"
                )));
    }

    public Mono<PersonalizationAction> getAction(
            UUID projectId,
            UUID actionId
    ) {
        return authorize(projectId)
                .then(requiredAction(projectId, actionId));
    }

    public Flux<PersonalizationActionSummary> listActions(
            UUID projectId,
            int limit
    ) {
        return authorize(projectId).thenMany(
                persistence.listActions(
                        projectId,
                        boundedLimit(limit)
                )
        );
    }

    public Mono<Experiment> publishExperiment(
            UUID projectId,
            ExperimentPayload payload
    ) {
        Objects.requireNonNull(payload, "payload");
        Set<UUID> actionIds = payload.arms().stream()
                .map(arm -> arm.actionId())
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        return authorizer.requireProjectAccess(projectId)
                .flatMap(identity -> persistence.findActions(
                                projectId,
                                actionIds
                        )
                        .flatMap(actions -> {
                            requireExactActions(actionIds, actions);
                            Instant now = clock.instant();
                            return persistence.publishExperiment(
                                    new PublishExperimentCommand(
                                            UUID.randomUUID(),
                                            projectId,
                                            payload,
                                            fingerprint(payload),
                                            actor(identity),
                                            now
                                    )
                            );
                        }));
    }

    public Mono<Experiment> getExperiment(
            UUID projectId,
            UUID experimentId
    ) {
        return authorize(projectId)
                .then(requiredExperiment(projectId, experimentId));
    }

    public Flux<ExperimentSummary> listExperiments(
            UUID projectId,
            int limit
    ) {
        return authorize(projectId).thenMany(
                persistence.listExperiments(
                        projectId,
                        boundedLimit(limit)
                )
        );
    }

    public Mono<PersonalizationDecision> decide(
            UUID projectId,
            UUID contextSnapshotId,
            UUID experimentId,
            String idempotencyKey
    ) {
        String idempotencyHash = idempotencyHash(
                projectId,
                idempotencyKey
        );
        String requestFingerprint = framedFingerprint(
                "push-personalization-decision-v1",
                projectId.toString(),
                contextSnapshotId.toString(),
                experimentId.toString()
        );
        OperationIdentity operation = identity(
                PERSONALIZATION_DECISION,
                new PersonalizationDecisionScope(
                        projectId,
                        contextSnapshotId,
                        experimentId
                ),
                idempotencyKey,
                idempotencyHash,
                requestFingerprint
        );
        return authorize(projectId)
                .then(Mono.zip(
                        requiredContext(projectId, contextSnapshotId),
                        requiredExperiment(projectId, experimentId)
                ))
                .flatMap(tuple -> {
                    UserContextSnapshot context = tuple.getT1();
                    Experiment experiment = tuple.getT2();
                    Set<UUID> actionIds = experiment.payload().arms()
                            .stream()
                            .map(arm -> arm.actionId())
                            .filter(Objects::nonNull)
                            .collect(Collectors.toUnmodifiableSet());
                    Mono<Optional<BanditPolicy>> policy =
                            effectiveBanditPolicy(
                                    projectId,
                                    experiment
                            );
                    return Mono.zip(
                            persistence.findActions(
                                    projectId,
                                    actionIds
                            ),
                            policy
                    ).flatMap(values -> {
                        requireExactActions(
                                actionIds,
                                values.getT1()
                        );
                        PersonalizationDecision decision =
                                evaluation.decide(
                                        UUID.randomUUID(),
                                        context,
                                        experiment,
                                        values.getT1(),
                                        values.getT2().orElse(null),
                                        idempotencyHash,
                                        clock.instant()
                                );
                        Mono<PersonalizationDecision> saved =
                                operation.generation() == 0L
                                        ? persistence.saveDecision(decision)
                                        : persistence.saveDecision(
                                                decision,
                                                operation.generation(),
                                                operation.requestFingerprint()
                                        );
                        return saved
                                .flatMap(persisted ->
                                        sameDecisionCommand(
                                                decision,
                                                persisted
                                        )
                                                ? Mono.just(persisted)
                                                : idempotencyConflict());
                    });
                });
    }

    public Mono<PersonalizationDecision> getDecision(
            UUID projectId,
            UUID decisionId
    ) {
        return authorize(projectId)
                .then(persistence.findDecision(projectId, decisionId))
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push personalization decision not found"
                )));
    }

    public Mono<SendEvent> recordSendEvent(
            UUID projectId,
            UUID decisionId,
            SendEventType eventType,
            String providerReferenceHash,
            String idempotencyKey,
            Instant occurredAt
    ) {
        Instant now = clock.instant();
        return authorize(projectId)
                .then(Mono.defer(() -> {
                    String keyHash = idempotencyHash(
                            projectId,
                            idempotencyKey
                    );
                    String requestFingerprint = framedFingerprint(
                            "push-personalization-send-v1",
                            projectId.toString(),
                            decisionId.toString(),
                            eventType.name(),
                            Objects.toString(providerReferenceHash, ""),
                            occurredAt.toString()
                    );
                    OperationIdentity operation = identity(
                            PERSONALIZATION_SEND,
                            new DecisionScope(projectId, decisionId),
                            idempotencyKey,
                            keyHash,
                            requestFingerprint
                    );
                    RecordSendEventCommand command =
                            new RecordSendEventCommand(
                                    UUID.randomUUID(),
                                    projectId,
                                    decisionId,
                                    eventType,
                                    providerReferenceHash,
                                    operation.idempotencyKeyHash(),
                                    operation.generation(),
                                    operation.requestFingerprint(),
                                    occurredAt,
                                    now
                            );
                    return persistence.recordSendEvent(command)
                            .flatMap(persisted ->
                                    sameSendCommand(command, persisted)
                                            ? Mono.just(persisted)
                                            : idempotencyConflict());
                }))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "SEND_EVENT_DECISION_BINDING_REJECTED"
                )));
    }

    public Mono<OutcomeEvent> recordOutcome(
            UUID projectId,
            UUID decisionId,
            UUID sendEventId,
            OutcomeType outcomeType,
            java.math.BigDecimal value,
            String idempotencyKey,
            Instant occurredAt
    ) {
        Instant now = clock.instant();
        return authorize(projectId)
                .then(Mono.defer(() -> {
                    String keyHash = idempotencyHash(
                            projectId,
                            idempotencyKey
                    );
                    String requestFingerprint = framedFingerprint(
                            "push-personalization-outcome-v1",
                            projectId.toString(),
                            decisionId.toString(),
                            Objects.toString(sendEventId, ""),
                            outcomeType.name(),
                            value == null
                                    ? "1"
                                    : value.stripTrailingZeros().toPlainString(),
                            occurredAt.toString()
                    );
                    OperationIdentity operation = identity(
                            PERSONALIZATION_OUTCOME,
                            new DecisionScope(projectId, decisionId),
                            idempotencyKey,
                            keyHash,
                            requestFingerprint
                    );
                    RecordOutcomeCommand command =
                            new RecordOutcomeCommand(
                                    UUID.randomUUID(),
                                    projectId,
                                    decisionId,
                                    sendEventId,
                                    outcomeType,
                                    value,
                                    operation.idempotencyKeyHash(),
                                    operation.generation(),
                                    operation.requestFingerprint(),
                                    occurredAt,
                                    now
                            );
                    return persistence.recordOutcome(command)
                            .flatMap(persisted ->
                                    sameOutcomeCommand(command, persisted)
                                            ? Mono.just(persisted)
                                            : idempotencyConflict());
                }))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "OUTCOME_DECISION_SEND_BINDING_REJECTED"
                )));
    }

    public Mono<ShuffleTestReport> shuffleTest(
            UUID projectId,
            UUID experimentId,
            int permutations
    ) {
        return authorize(projectId)
                .then(requiredExperiment(projectId, experimentId))
                .flatMap(experiment -> persistence
                        .relevanceObservations(
                                projectId,
                                experimentId,
                                MAXIMUM_ANALYSIS_SAMPLES
                        )
                        .collectList()
                        .map(observations -> evaluation.shuffleTest(
                                observations,
                                permutations,
                                stableSeed(experiment.payloadHash()),
                                clock.instant()
                        )));
    }

    public Mono<IncrementalLiftReport> lift(
            UUID projectId,
            UUID experimentId,
            OutcomeType outcomeType
    ) {
        return authorize(projectId)
                .then(requiredExperiment(projectId, experimentId))
                .flatMap(experiment -> persistence.aggregateOutcomes(
                                projectId,
                                experimentId,
                                outcomeType,
                                maturityCutoff()
                        )
                        .collectList()
                        .map(aggregates -> analytics.lift(
                                experiment,
                                outcomeType,
                                aggregates,
                                clock.instant()
                        )));
    }

    public Mono<OfflinePolicyEvaluationReport> evaluatePolicy(
            UUID projectId,
            OfflinePolicyEvaluationRequest request
    ) {
        return authorize(projectId)
                .then(requiredExperiment(
                        projectId,
                        request.experimentId()
                ))
                .flatMap(experiment -> {
                    Set<UUID> actionIds = experiment.payload().arms()
                            .stream()
                            .map(arm -> arm.actionId())
                            .filter(Objects::nonNull)
                            .collect(Collectors.toUnmodifiableSet());
                    return findStoredActions(projectId, actionIds)
                            .flatMap(actions -> {
                                requireExactActions(actionIds, actions);
                                validateTargetPolicy(request, actions);
                                return persistence.outcomeSamples(
                                                projectId,
                                                request.experimentId(),
                                                request.outcomeType(),
                                                maturityCutoff(),
                                                MAXIMUM_ANALYSIS_SAMPLES
                                        )
                                        .collectList()
                                        .map(samples ->
                                                analytics.evaluatePolicy(
                                                        request,
                                                        samples,
                                                        clock.instant()
                                                ));
                            });
                });
    }

    public Mono<BanditReadiness> banditReadiness(
            UUID projectId,
            UUID experimentId
    ) {
        return authorize(projectId)
                .then(requiredExperiment(projectId, experimentId))
                .flatMap(experiment -> persistence
                        .banditReadinessFacts(
                                projectId,
                                experimentId,
                                experiment.payload().primaryOutcome(),
                                maturityCutoff()
                        )
                        .map(facts -> analytics.readiness(
                                experiment,
                                facts,
                                clock.instant()
                        )));
    }

    public Mono<BanditPolicy> publishBanditPolicy(
            UUID projectId,
            UUID experimentId,
            BanditPolicyPayload payload
    ) {
        Objects.requireNonNull(payload, "payload");
        return authorizer.requireProjectAccess(projectId)
                .flatMap(identity -> requiredExperiment(
                                projectId,
                                experimentId
                        )
                        .flatMap(experiment -> banditReadiness(
                                        projectId,
                                        experimentId
                                )
                                .flatMap(readiness -> {
                                    if (readiness.status()
                                            == BanditReadinessStatus
                                            .NOT_READY) {
                                        return Mono.error(
                                                new PushQualityFailure(
                                                        FailureKind.CONFLICT,
                                                        "CONTEXTUAL_BANDIT_"
                                                                + "NOT_READY"
                                                )
                                        );
                                    }
                                    validateBanditModels(
                                            experiment,
                                            payload
                                    );
                                    return persistence
                                            .publishBanditPolicy(
                                                    new PublishBanditPolicyCommand(
                                                            UUID.randomUUID(),
                                                            projectId,
                                                            experimentId,
                                                            payload,
                                                            fingerprint(
                                                                    payload
                                                            ),
                                                            actor(identity),
                                                            clock.instant()
                                                    )
                                            );
                                })));
    }

    private Mono<Void> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return authorizer.requireProjectAccess(projectId).then();
    }

    private Mono<UserContextSnapshot> requiredContext(
            UUID projectId,
            UUID contextId
    ) {
        return persistence.findContext(projectId, contextId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push user context snapshot not found"
                )));
    }

    private Mono<PersonalizationAction> requiredAction(
            UUID projectId,
            UUID actionId
    ) {
        return persistence.findAction(projectId, actionId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push personalization action not found"
                )));
    }

    private Mono<Experiment> requiredExperiment(
            UUID projectId,
            UUID experimentId
    ) {
        return persistence.findExperiment(projectId, experimentId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        "Push personalization experiment not found"
                )));
    }

    private Mono<Optional<BanditPolicy>> effectiveBanditPolicy(
            UUID projectId,
            Experiment experiment
    ) {
        return persistence.findActiveBanditPolicy(
                        projectId,
                        experiment.id()
                )
                .flatMap(policy -> persistence.banditReadinessFacts(
                                projectId,
                                experiment.id(),
                                experiment.payload().primaryOutcome(),
                                maturityCutoff()
                        )
                        .map(facts -> analytics.readiness(
                                experiment,
                                facts,
                                clock.instant()
                        ))
                        .map(readiness -> readiness.status()
                                == BanditReadinessStatus.ACTIVE
                                ? Optional.of(policy)
                                : Optional.<BanditPolicy>empty()))
                .defaultIfEmpty(Optional.empty());
    }

    private void requireExactActions(
            Collection<UUID> expected,
            Map<UUID, PersonalizationAction> actual
    ) {
        if (!actual.keySet().equals(Set.copyOf(expected))) {
            throw new PushQualityFailure(
                    FailureKind.CONFLICT,
                    "EXPERIMENT_ACTION_SNAPSHOT_INCOMPLETE"
            );
        }
    }

    private Mono<Map<UUID, PersonalizationAction>> findStoredActions(
            UUID projectId,
            Collection<UUID> actionIds
    ) {
        if (actionIds.isEmpty()) {
            return Mono.just(Map.of());
        }
        return Flux.fromIterable(actionIds)
                .flatMap(actionId -> persistence
                        .findAction(projectId, actionId))
                .collectMap(
                        PersonalizationAction::id,
                        action -> action
                )
                .map(Map::copyOf);
    }

    private static void validateTargetPolicy(
            OfflinePolicyEvaluationRequest request,
            Map<UUID, PersonalizationAction> actions
    ) {
        Set<String> expected = new java.util.HashSet<>();
        expected.add(NO_SEND_ACTION_REF);
        actions.values().stream()
                .map(PersonalizationAction::actionRef)
                .forEach(expected::add);
        Set<String> actual = request.targetPolicy().stream()
                .map(weight -> weight.actionRef())
                .collect(Collectors.toUnmodifiableSet());
        if (!actual.equals(Set.copyOf(expected))) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "TARGET_POLICY_MUST_COVER_EXPERIMENT_ACTIONS"
            );
        }
    }

    private static void validateBanditModels(
            Experiment experiment,
            BanditPolicyPayload payload
    ) {
        Set<UUID> expected = experiment.payload().arms().stream()
                .map(arm -> arm.actionId())
                .filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
        Set<UUID> actual = payload.actionModels().stream()
                .map(model -> model.actionId())
                .collect(Collectors.toUnmodifiableSet());
        if (!expected.equals(actual)) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "BANDIT_MODELS_MUST_COVER_EVERY_SEND_ACTION"
            );
        }
    }

    private static boolean sameDecisionCommand(
            PersonalizationDecision requested,
            PersonalizationDecision persisted
    ) {
        return requested.projectId().equals(persisted.projectId())
                && requested.contextSnapshotId().equals(
                persisted.contextSnapshotId()
        )
                && requested.experimentId().equals(
                persisted.experimentId()
        );
    }

    private static boolean sameSendCommand(
            RecordSendEventCommand requested,
            SendEvent persisted
    ) {
        return requested.projectId().equals(persisted.projectId())
                && requested.decisionId().equals(
                persisted.decisionId()
        )
                && requested.eventType() == persisted.eventType()
                && Objects.equals(
                requested.providerReferenceHash(),
                persisted.providerReferenceHash()
        )
                && requested.occurredAt().equals(persisted.occurredAt());
    }

    private static boolean sameOutcomeCommand(
            RecordOutcomeCommand requested,
            OutcomeEvent persisted
    ) {
        return requested.projectId().equals(persisted.projectId())
                && requested.decisionId().equals(
                persisted.decisionId()
        )
                && Objects.equals(
                requested.sendEventId(),
                persisted.sendEventId()
        )
                && requested.outcomeType() == persisted.outcomeType()
                && requested.value().compareTo(persisted.value()) == 0
                && requested.occurredAt().equals(persisted.occurredAt());
    }

    private static <T> Mono<T> idempotencyConflict() {
        return Mono.error(new PushQualityFailure(
                FailureKind.CONFLICT,
                "IDEMPOTENCY_KEY_REUSED_WITH_DIFFERENT_PAYLOAD"
        ));
    }

    private String fingerprint(Object value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            canonicalMapper.writeValueAsBytes(value)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint Push personalization value",
                    error
            );
        }
    }

    private static String idempotencyHash(
            UUID projectId,
            String value
    ) {
        if (value == null
                || value.isBlank()
                || value.length() < 8
                || value.length() > 200
                || value.codePoints().anyMatch(
                Character::isISOControl
        )) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "INVALID_IDEMPOTENCY_KEY"
            );
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : new String[]{
                    projectId.toString(),
                    value.trim()
            }) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not hash idempotency key",
                    error
            );
        }
    }

    private static long stableSeed(String hash) {
        byte[] bytes = HexFormat.of().parseHex(hash.substring(0, 16));
        return ByteBuffer.wrap(bytes).getLong();
    }

    private Instant maturityCutoff() {
        return clock.instant().minus(OUTCOME_MATURITY_WINDOW);
    }

    private static int boundedLimit(int limit) {
        if (limit < 1 || limit > MAXIMUM_LIST_LIMIT) {
            throw new PushQualityFailure(
                    FailureKind.BAD_REQUEST,
                    "LIMIT_MUST_BE_BETWEEN_1_AND_200"
            );
        }
        return limit;
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null
                && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null
                && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }
}
