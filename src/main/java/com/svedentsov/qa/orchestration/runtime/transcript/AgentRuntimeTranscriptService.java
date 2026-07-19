package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import io.r2dbc.spi.R2dbcException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Fail-closed checkpoint boundary for the model-native decide/tool/observe loop.
 */
@Service
public class AgentRuntimeTranscriptService {

    private static final String RECOVERY_LEASE_CONTEXT_KEY =
        AgentRuntimeTranscriptService.class.getName() + ".recoveryLeaseToken";

    private final AgentRuntimeTranscriptRepository repository;
    private final AgentRuntimeTranscriptCodec codec;
    private final AgentWorkflowProperties properties;
    private final OrchestrationTimeSource timeSource;
    private OrchestrationTelemetry telemetry = OrchestrationTelemetry.noop();
    private DurableQueueMetrics durableQueueMetrics;
    private final AgentContextPacketService contextPacketService;

    @Autowired(required = false)
    void configureTelemetry(OrchestrationTelemetry telemetry) {
        this.telemetry = telemetry == null ? OrchestrationTelemetry.noop() : telemetry;
    }

    @Autowired(required = false)
    void configureDurableQueueMetrics(DurableQueueMetrics durableQueueMetrics) {
        this.durableQueueMetrics = durableQueueMetrics;
    }

    @Autowired
    AgentRuntimeTranscriptService(
        AgentRuntimeTranscriptRepository repository,
        AgentRuntimeTranscriptCodec codec,
        AgentWorkflowProperties properties,
        OrchestrationTimeSource timeSource,
        AgentContextPacketService contextPacketService
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
    }

    public boolean enabled() {
        return properties.isNativeToolTranscriptEnabled();
    }

    /**
     * Persists the immutable run seed before the planner is allowed to execute.
     */
    @Transactional
    public Mono<AgentRuntimeState> begin(AgentRuntimeState state) {
        if (!enabled()) {
            return Mono.just(state);
        }
        return Mono.defer(() -> {
            AgentRuntimeState value = Objects.requireNonNull(state, "state");
            AgentRuntimeCorrelationIds correlation = requireRunCorrelation(value);
            AgentCapabilityCatalog catalog = Objects.requireNonNull(value.catalog(), "catalog");
            String packetFreeSeed = codec.encodeSeed(value);
            Mono<String> durableSeed;
            if (!contextPacketService.enabled()) {
                durableSeed = Mono.error(new AgentRuntimeTranscriptException(
                        AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                        "Native transcript persistence requires signed ContextPacket support."
                ));
            } else {
                durableSeed = contextPacketService.issueForRecovery(
                        value,
                        codec.recoverySeedDigest(packetFreeSeed)
                    )
                    .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Signed recovery ContextPacket issuance returned no packet while enabled")))
                    .map(contextPacketService::durableSnapshot)
                    .map(snapshot -> codec.attachRecoveryPacket(packetFreeSeed, snapshot));
            }
            return durableSeed.flatMap(seed -> repository.insertRun(
                    correlation,
                    catalog.profile().name(),
                    catalog.toolsetFingerprint(),
                    seed
                )
                .flatMap(inserted -> repository.appendRunStarted(
                        correlation,
                        codec.encodeTerminal("", "RUNNING", null)
                    )
                    .switchIfEmpty(conflict("Run start event was not appended."))
                    .thenReturn(inserted))
                .switchIfEmpty(repository.findRun(correlation.runId())
                    .switchIfEmpty(conflict("Native run id exists without a readable checkpoint."))
                    .flatMap(existing -> validateReplay(existing, correlation, catalog, seed)))
                .thenReturn(value));
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Persists DECISION_PENDING before any executable capability is invoked.
     */
    public Mono<AgentRuntimeDecision> checkpointDecision(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeDecision decision,
        int iteration
    ) {
        if (!enabled()) {
            return Mono.just(decision);
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
            AgentRuntimeDecision value = Objects.requireNonNull(decision, "decision");
            AgentRuntimeActionSafety safety = AgentRuntimeActionSafety.classify(value);
            if (safety == AgentRuntimeActionSafety.TERMINAL) {
                return Mono.error(new AgentRuntimeTranscriptException(
                    AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                    "Terminal planner decisions are not executable tool checkpoints."
                ));
            }
            String payload = codec.encodeDecision(value, iteration);
            String usage = codec.encodeProviderUsage(value.providerUsage());
            String idempotencyKey = codec.idempotencyKey(ids, value, iteration);
            return repository.appendDecision(
                    ids,
                    value.type().name(),
                    safety,
                    idempotencyKey,
                    payload,
                    usage
                )
                .onErrorResume(this::isUniqueViolation, ignored -> Mono.empty())
                .switchIfEmpty(repository.findToolEvent(
                        ids.runId(), ids.toolCallId(), AgentRuntimeNativeEventType.DECISION_PENDING
                    )
                    .switchIfEmpty(conflict("Pending decision was not durably appended."))
                    .flatMap(existing -> validateDecisionReplay(
                        existing, value, safety, idempotencyKey, payload
                    )))
                .thenReturn(value);
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Atomically commits an observation and advances iteration/call-budget checkpoint.
     */
    public Mono<AgentRuntimeObservation> checkpointObservation(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeDecision decision,
        AgentRuntimeObservation observation,
        int expectedIteration,
        int nextAgentCallCount
    ) {
        if (!enabled()) {
            return Mono.just(observation);
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
            AgentRuntimeObservation value = Objects.requireNonNull(observation, "observation");
            String payload = codec.encodeObservation(value, expectedIteration);
            List<UUID> evidenceIds = codec.evidenceIds(value);
            String failureCode = observationFailureCode(value);
            return repository.appendObservation(
                    ids,
                    expectedIteration,
                    nextAgentCallCount,
                    value.status().name(),
                    failureCode,
                    payload,
                    codec.encodeProviderUsage(decision == null ? null : decision.providerUsage()),
                    evidenceIds,
                    value.status() == AgentRuntimeObservation.Status.PENDING_APPROVAL
                )
                .onErrorResume(this::isUniqueViolation, ignored -> Mono.empty())
                .switchIfEmpty(repository.findToolEvent(
                        ids.runId(), ids.toolCallId(), AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
                    )
                    .switchIfEmpty(conflict("Observation has no matching durable pending decision."))
                    .flatMap(existing -> validateObservationReplay(
                        existing, value, payload, evidenceIds
                    )))
                .thenReturn(value);
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Persists invalid-provider output/repair as an observable iteration; there is no hidden retry.
     */
    public Mono<AgentRuntimeObservation> checkpointPlannerFailure(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeObservation observation,
        int expectedIteration,
        AgentRuntimeProviderUsage usage,
        boolean providerFailure
    ) {
        if (!enabled()) {
            return Mono.just(observation);
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation")
                .withoutToolCallId();
            AgentRuntimeObservation value = Objects.requireNonNull(observation, "observation");
            String payload = codec.encodeObservation(value, expectedIteration);
            AgentRuntimeNativeEventType type = providerFailure
                ? AgentRuntimeNativeEventType.PROVIDER_FAILURE_COMMITTED
                : AgentRuntimeNativeEventType.PLANNER_REPAIR_COMMITTED;
            return repository.appendPlannerRepair(
                    ids,
                    expectedIteration,
                    type.name(),
                    observationFailureCode(value),
                    payload,
                    codec.encodeProviderUsage(usage)
                )
                .switchIfEmpty(findPlannerReplay(ids.runId(), type, payload))
                .thenReturn(value);
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Persists the terminal status before the result leaves the loop. PENDING_APPROVAL stays resumable.
     */
    public Mono<AgentRuntimeResult> complete(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeResult result
    ) {
        return Mono.deferContextual(context -> telemetry.observeMono(
            OrchestrationTelemetry.Operation.TERMINALIZATION,
            correlation == null || correlation.runId() == null ? null : correlation.runId().toString(),
            completeInternal(correlation, result, context.getOrDefault(RECOVERY_LEASE_CONTEXT_KEY, null))
        ));
    }

    private Mono<AgentRuntimeResult> completeInternal(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeResult result,
        UUID recoveryLeaseToken
    ) {
        if (!enabled() || result.status() == AgentRuntimeStatus.PENDING_APPROVAL) {
            return Mono.just(result);
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation")
                .withoutToolCallId();
            AgentRuntimeResult value = Objects.requireNonNull(result, "result");
            if (!value.status().successful()) {
                return findUnobservedDecision(ids.runId())
                    .flatMap(pending -> {
                        if (pending.actionSafety() != null
                            && pending.actionSafety().automaticallyResumable()) {
                            // A process crash may replay an idempotent read, but an explicit runtime
                            // deadline is terminal and must never grant that read a fresh recovery budget.
                            return value.status() == AgentRuntimeStatus.TIMEOUT
                                ? persistTerminal(ids, value, recoveryLeaseToken)
                                : Mono.just(value);
                        }
                        String payload = codec.encodeTerminal(
                            value.finalAnswer(),
                            AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED.name(),
                            AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()
                        );
                        return repository.markAmbiguousRecoveryAction(
                                ids.runId(), pending.toolCallId(),
                                AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name(),
                                payload,
                                recoveryLeaseToken
                            )
                            .onErrorResume(this::isUniqueViolation, ignored -> Mono.empty())
                            .switchIfEmpty(recoveryLeaseToken == null
                                ? conflict("Ambiguous side effect was not moved to manual recovery.")
                                : recoveryLeaseUnavailable(
                                    "Recovery lease expired before the ambiguous action was fenced."
                                ))
                            .thenReturn(value);
                    })
                    .switchIfEmpty(Mono.defer(() -> persistTerminal(ids, value, recoveryLeaseToken)));
            }
            return persistTerminal(ids, value, recoveryLeaseToken);
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Atomically closes an explicitly cancelled run and appends its single terminal event.
     */
    public Mono<Void> cancel(
        AgentRuntimeCorrelationIds correlation,
        String finalAnswer
    ) {
        if (!enabled()) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation")
                .withoutToolCallId();
            String failureCode = AgentRuntimeStatus.CANCELLED.name();
            String payload = codec.encodeTerminal(
                finalAnswer,
                AgentRuntimeNativeRunStatus.CANCELLED.name(),
                failureCode
            );
            return repository.completeRun(
                    ids,
                    AgentRuntimeNativeRunStatus.CANCELLED,
                    finalAnswer,
                    failureCode,
                    payload
                )
                .hasElement()
                .flatMap(appended -> appended
                    ? Mono.<Void>empty()
                    : repository.findRun(ids.runId())
                    .switchIfEmpty(this.<AgentRuntimeNativeRunRecord>conflict(
                        "Cancelled native run checkpoint is missing."
                    ))
                    .flatMap(existing -> matchesRunCorrelation(existing, ids)
                        && existing.status() == AgentRuntimeNativeRunStatus.CANCELLED
                                         ? Mono.<Void>empty()
                                         : this.<Void>conflict(
                        "Native run already closed with a different status."
                    )));
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Closes every still-active native run owned by one durable UI task.
     */
    public Mono<Void> cancelByTaskId(UUID taskId, String finalAnswer) {
        if (!enabled()) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            UUID id = Objects.requireNonNull(taskId, "taskId");
            String failureCode = AgentRuntimeStatus.CANCELLED.name();
            String payload = codec.encodeTerminal(
                finalAnswer,
                AgentRuntimeNativeRunStatus.CANCELLED.name(),
                failureCode
            );
            return repository.completeRunsForTask(
                    id,
                    AgentRuntimeNativeRunStatus.CANCELLED,
                    finalAnswer,
                    failureCode,
                    payload
                )
                .hasElements()
                .flatMap(appended -> appended
                    ? Mono.<Void>empty()
                    : verifyTaskRunsAlreadyCancelled(id));
        }).onErrorMap(this::repositoryFailure);
    }

    private Mono<Void> verifyTaskRunsAlreadyCancelled(UUID taskId) {
        return repository.findRunsByTask(taskId)
            .collectList()
            .flatMap(runs -> {
                if (runs.isEmpty()) {
                    return this.<Void>conflict(
                        "Native run checkpoint for cancelled task is missing."
                    );
                }
                if (runs.stream().allMatch(run -> run.status() == AgentRuntimeNativeRunStatus.CANCELLED)) {
                    return Mono.<Void>empty();
                }
                if (runs.stream().anyMatch(run -> !run.status().terminal())) {
                    return this.<Void>conflict("Active native run was not closed by task cancellation.");
                }
                return this.<Void>conflict("Native run already closed with a different status.");
            });
    }

    /**
     * Closes a PENDING_APPROVAL run only after the signed approval path produced its observation.
     */
    public Mono<AgentRuntimeObservation> completeApprovedAction(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeObservation observation
    ) {
        if (!enabled()) {
            return Mono.just(observation);
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
            AgentRuntimeObservation value = Objects.requireNonNull(observation, "observation");
            AgentRuntimeNativeRunStatus status = value.status() == AgentRuntimeObservation.Status.SUCCESS
                ? AgentRuntimeNativeRunStatus.COMPLETED
                : AgentRuntimeNativeRunStatus.FAILED;
            String failureCode = status == AgentRuntimeNativeRunStatus.COMPLETED
                ? null
                : observationFailureCode(value);
            String payload = codec.encodeTerminal(value.summary(), status.name(), failureCode);
            return completePendingApprovalRun(ids, status, value.summary(), failureCode, payload)
                .thenReturn(value);
        }).onErrorMap(this::repositoryFailure);
    }

    /**
     * Closes a rejected approval as a typed, terminal controlled stop.
     */
    public Mono<Void> completeRejectedAction(
        AgentRuntimeCorrelationIds correlation,
        String finalAnswer
    ) {
        if (!enabled()) {
            return Mono.empty();
        }
        return Mono.defer(() -> {
            AgentRuntimeCorrelationIds ids = requireToolCorrelation(correlation);
            String answer = finalAnswer == null ? "Approval rejected." : finalAnswer;
            String failureCode = AgentRuntimeStatus.CONTROLLED_STOP.name();
            String payload = codec.encodeTerminal(
                answer,
                AgentRuntimeNativeRunStatus.CONTROLLED_STOP.name(),
                failureCode
            );
            return completePendingApprovalRun(
                ids,
                AgentRuntimeNativeRunStatus.CONTROLLED_STOP,
                answer,
                failureCode,
                payload
            );
        }).onErrorMap(this::repositoryFailure);
    }

    private Mono<Void> completePendingApprovalRun(
        AgentRuntimeCorrelationIds ids,
        AgentRuntimeNativeRunStatus status,
        String finalAnswer,
        String failureCode,
        String payload
    ) {
        return repository.completePendingApprovalRun(ids, status, finalAnswer, failureCode, payload)
            .onErrorResume(this::isUniqueViolation, ignored -> Mono.empty())
            .hasElement()
            .flatMap(appended -> appended
                ? Mono.<Void>empty()
                : repository.findRun(ids.runId())
                .switchIfEmpty(this.<AgentRuntimeNativeRunRecord>conflict(
                    "Approval native run checkpoint is missing."
                ))
                .flatMap(existing -> validateApprovalTerminalReplay(
                    existing,
                    ids,
                    status
                )));
    }

    private Mono<AgentRuntimeResult> persistTerminal(
        AgentRuntimeCorrelationIds ids,
        AgentRuntimeResult value,
        UUID recoveryLeaseToken
    ) {
        AgentRuntimeNativeRunStatus status = AgentRuntimeNativeRunStatus.fromRuntime(value.status());
        if (!status.terminal()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "A non-terminal runtime result cannot close the native transcript."
            ));
        }
        String failureCode = value.status().successful() ? null : value.status().name();
        String payload = codec.encodeTerminal(value.finalAnswer(), status.name(), failureCode);
        return repository.completeRunFenced(
                ids, status, value.finalAnswer(), failureCode, payload, recoveryLeaseToken
            )
            .onErrorResume(this::isUniqueViolation, ignored -> Mono.empty())
            .hasElement()
            .flatMap(appended -> appended
                ? Mono.just(value)
                : recoveryLeaseToken != null
                    ? recoveryLeaseUnavailable(
                        "Recovery lease expired or was replaced before terminal persistence."
                    )
                : repository.findRun(ids.runId())
                .switchIfEmpty(conflict("Terminal native run checkpoint is missing."))
                .flatMap(existing -> matchesRunCorrelation(existing, ids)
                    && existing.status() == status
                                     ? Mono.just(value)
                                     : conflict("Native run already closed with a different status.")));
    }

    private Mono<Void> validateApprovalTerminalReplay(
        AgentRuntimeNativeRunRecord existing,
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeNativeRunStatus status
    ) {
        if (!matchesRunCorrelation(existing, correlation) || existing.status() != status) {
            return conflict("Approval native run already closed with a different outcome or correlation.");
        }
        return repository.findToolEvent(
                correlation.runId(),
                correlation.toolCallId(),
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
            )
            .filter(event -> AgentRuntimeObservation.Status.PENDING_APPROVAL.name()
                .equals(event.outcomeStatus()))
            .switchIfEmpty(conflict(
                "Approval correlation does not reference the durable pending-approval observation."
            ))
            .then(repository.findEvents(correlation.runId())
                .filter(event -> event.eventType() == AgentRuntimeNativeEventType.RUN_TERMINAL)
                .filter(event -> status.name().equals(event.outcomeStatus()))
                .filter(event -> correlation.toolCallId().equals(event.toolCallId()))
                .next()
                .switchIfEmpty(conflict(
                    "Approval terminal replay has no matching terminal event."
                )))
            .then();
    }

    private boolean matchesRunCorrelation(
        AgentRuntimeNativeRunRecord run,
        AgentRuntimeCorrelationIds correlation
    ) {
        return run != null
            && correlation != null
            && run.runId().equals(correlation.runId())
            && run.sessionId().equals(correlation.sessionId())
            && run.branchId().equals(correlation.branchId())
            && run.turnId().equals(correlation.turnId())
            && run.taskId().equals(correlation.taskId());
    }

    public Flux<AgentRuntimeNativeRunRecord> findRecoverable(int limit) {
        return enabled()
            ? repository.findRecoverable(limit, recoveryStaleBefore()).onErrorMap(this::repositoryFailure)
            : Flux.empty();
    }

    public Flux<AgentRuntimeNativeRunRecord> findRunsByTask(UUID taskId) {
        if (!enabled()) {
            return Flux.empty();
        }
        return repository.findRunsByTask(Objects.requireNonNull(taskId, "taskId"))
            .onErrorMap(this::repositoryFailure);
    }

    public Mono<AgentRuntimeNativeRunRecord> claimRecovery(
        UUID runId,
        String owner,
        UUID leaseToken
    ) {
        if (!enabled()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED,
                "Native transcript recovery is disabled."
            ));
        }
        Instant now = timeSource.now();
        long startedNanos = System.nanoTime();
        return repository.claimRecovery(
                Objects.requireNonNull(runId, "runId"),
                Objects.requireNonNull(owner, "owner"),
                Objects.requireNonNull(leaseToken, "leaseToken"),
                recoveryStaleBefore(now),
                now.plus(recoveryLeaseDuration())
            )
            .switchIfEmpty(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "Native run recovery lease is unavailable."
            )))
            .onErrorMap(this::repositoryFailure)
            .doOnNext(ignored -> recordRecoveryClaim(DurableQueueOutcome.SUCCEEDED, startedNanos))
            .doOnError(ignored -> recordRecoveryClaim(DurableQueueOutcome.FAILED, startedNanos));
    }

    public Mono<AgentRuntimeNativeRunRecord> resumeClaimed(UUID runId, UUID leaseToken) {
        return repository.resumeClaimedRun(runId, leaseToken)
            .switchIfEmpty(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "Native recovery lease expired before resume."
            )))
            .onErrorMap(this::repositoryFailure);
    }

    /**
     * Keeps the database fencing token attached to the resumed subscription until it settles.
     * Terminal checkpoints read the token from Reactor context and therefore cannot be committed
     * by a worker whose expired lease has already been replaced by another instance.
     */
    <T> Mono<T> underRecoveryLease(UUID runId, UUID leaseToken, Mono<T> work) {
        UUID id = Objects.requireNonNull(runId, "runId");
        UUID token = Objects.requireNonNull(leaseToken, "leaseToken");
        Mono<T> guarded = Objects.requireNonNull(work, "work")
            .contextWrite(context -> context.put(RECOVERY_LEASE_CONTEXT_KEY, token));
        return Mono.usingWhen(
            Mono.just(token),
            ignored -> guarded,
            ignored -> releaseRecoveryLease(id, token),
            (ignored, error) -> releaseRecoveryLease(id, token),
            ignored -> releaseRecoveryLease(id, token)
        );
    }

    public Mono<AgentRuntimeRecoverySnapshot> reconstruct(
        UUID runId,
        AgentCapabilityCatalog catalog
    ) {
        if (!enabled()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED,
                "Native transcript recovery is disabled."
            ));
        }
        return repository.findRun(runId)
            .switchIfEmpty(Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native recovery run does not exist."
            )))
            .flatMap(run -> {
                if (!run.toolsetFingerprint().equals(catalog.toolsetFingerprint())
                    || !run.capabilityProfile().equals(catalog.profile().name())) {
                    return Mono.error(new AgentRuntimeTranscriptException(
                        AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED,
                        "The durable run toolset differs from the current capability catalog."
                    ));
                }
                return repository.findEvents(runId).collectList()
                    .map(events -> reconstruct(run, catalog, events));
            })
            .onErrorMap(this::repositoryFailure);
    }

    public Mono<Void> requireRecoveryAction(
        AgentRuntimeNativeRunRecord claimedRun,
        AgentRuntimeRecoverySnapshot snapshot
    ) {
        if (claimedRun.leaseToken() == null || !snapshot.hasPendingDecision()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Recovery action requires a claimed run with a pending decision."
            ));
        }
        String payload = codec.encodeTerminal(
            "",
            AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED.name(),
            AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()
        );
        return repository.requireRecoveryAction(
                claimedRun.runId(),
                claimedRun.leaseToken(),
                snapshot.pendingToolCallId(),
                AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name(),
                payload
            )
            .switchIfEmpty(recoveryLeaseUnavailable(
                "Recovery lease expired before the manual recovery checkpoint was persisted."
            ))
            .then()
            .onErrorMap(this::repositoryFailure);
    }

    public Mono<Void> requireRecoveryAction(
        AgentRuntimeNativeRunRecord claimedRun,
        AgentRuntimeTranscriptFailureCode reason
    ) {
        if (claimedRun == null || claimedRun.leaseToken() == null) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "A claimed native run is required before manual recovery can be requested."
            ));
        }
        AgentRuntimeTranscriptFailureCode failure = reason == null
            ? AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED
            : reason;
        return repository.findEvents(claimedRun.runId()).collectList()
            .flatMap(events -> {
                Set<UUID> observed = new HashSet<>();
                events.stream()
                    .filter(event -> event.eventType() == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED)
                    .map(AgentRuntimeNativeEventRecord::toolCallId)
                    .forEach(observed::add);
                UUID pendingToolCallId = events.stream()
                    .filter(event -> event.eventType() == AgentRuntimeNativeEventType.DECISION_PENDING)
                    .filter(event -> !observed.contains(event.toolCallId()))
                    .reduce((left, right) -> right)
                    .map(AgentRuntimeNativeEventRecord::toolCallId)
                    .orElse(null);
                String payload = codec.encodeTerminal(
                    "",
                    AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED.name(),
                    failure.name()
                );
                return repository.requireRecoveryAction(
                    claimedRun.runId(), claimedRun.leaseToken(), pendingToolCallId,
                    failure.name(), payload
                );
            })
            .switchIfEmpty(recoveryLeaseUnavailable(
                "Recovery lease expired before the manual recovery checkpoint was persisted."
            ))
            .then()
            .onErrorMap(this::repositoryFailure);
    }

    public Mono<Long> deleteTerminalBefore(Instant cutoff) {
        if (!enabled()) {
            return Mono.just(0L);
        }
        return repository.deleteTerminalBefore(
                cutoff,
                Math.max(1, properties.getNativeToolTranscriptCleanupBatchSize())
            )
            .onErrorMap(this::repositoryFailure);
    }

    public Mono<Long> count(AgentRuntimeNativeRunStatus status) {
        return enabled() ? repository.countByStatus(status) : Mono.just(0L);
    }

    private Mono<Void> releaseRecoveryLease(UUID runId, UUID leaseToken) {
        return repository.releaseRecoveryLease(runId, leaseToken)
            .then()
            .onErrorMap(this::repositoryFailure);
    }

    private Duration recoveryLeaseDuration() {
        return Duration.ofSeconds(effectiveRecoveryLeaseSeconds());
    }

    long effectiveRecoveryLeaseSeconds() {
        long configured = Math.max(1L, properties.getNativeToolTranscriptRecoveryLeaseSeconds());
        // A bounded runtime must not outlive its own recovery lease under normal execution.
        long runtimeWindow = Math.max(1L, properties.getRuntimeMaxDurationSeconds())
            + Math.max(1L, (properties.getRuntimeTerminalPersistenceGraceMillis() + 999L) / 1_000L)
            + 30L;
        return Math.max(configured, runtimeWindow);
    }

    long effectiveRecoveryStaleSeconds() {
        return Math.max(
            Math.max(1L, properties.getNativeToolTranscriptRecoveryStaleSeconds()),
            effectiveRecoveryLeaseSeconds()
        );
    }

    private Instant recoveryStaleBefore() {
        return recoveryStaleBefore(timeSource.now());
    }

    private Instant recoveryStaleBefore(Instant now) {
        return Objects.requireNonNull(now, "now").minusSeconds(
            effectiveRecoveryStaleSeconds()
        );
    }

    private <T> Mono<T> recoveryLeaseUnavailable(String message) {
        return Mono.error(new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
            message
        ));
    }

    private AgentRuntimeRecoverySnapshot reconstruct(
        AgentRuntimeNativeRunRecord run,
        AgentCapabilityCatalog catalog,
        List<AgentRuntimeNativeEventRecord> events
    ) {
        validateOrderedTranscript(run, events);
        Set<UUID> observed = new HashSet<>();
        for (AgentRuntimeNativeEventRecord event : events) {
            if (event.eventType() == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED) {
                observed.add(event.toolCallId());
            }
        }
        List<AgentRuntimeNativeEventRecord> pending = events.stream()
            .filter(event -> event.eventType() == AgentRuntimeNativeEventType.DECISION_PENDING)
            .filter(event -> !observed.contains(event.toolCallId()))
            .toList();
        if (pending.size() > 1) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native transcript contains more than one unobserved decision."
            );
        }
        AgentRuntimeNativeEventRecord pendingEvent = pending.isEmpty() ? null : pending.getFirst();
        AgentRuntimeDecision pendingDecision = codec.decodeDecision(pendingEvent);
        return new AgentRuntimeRecoverySnapshot(
            run,
            codec.reconstructState(run, catalog, events),
            run.agentCallCount(),
            pendingDecision,
            pendingEvent == null ? null : pendingEvent.toolCallId(),
            pendingEvent == null ? null : pendingEvent.idempotencyKey(),
            pendingEvent == null ? null : pendingEvent.actionSafety()
        );
    }

    private void validateOrderedTranscript(
        AgentRuntimeNativeRunRecord run,
        List<AgentRuntimeNativeEventRecord> events
    ) {
        long expected = 1;
        Set<UUID> decisions = new HashSet<>();
        for (AgentRuntimeNativeEventRecord event : events) {
            if (event.sequence() != expected++
                || !event.runId().equals(run.runId())
                || !event.sessionId().equals(run.sessionId())
                || !event.branchId().equals(run.branchId())
                || !event.turnId().equals(run.turnId())
                || !event.taskId().equals(run.taskId())) {
                throw new AgentRuntimeTranscriptException(
                    AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                    "Native transcript sequence or coordinates are inconsistent."
                );
            }
            if (event.eventType() == AgentRuntimeNativeEventType.DECISION_PENDING) {
                decisions.add(event.toolCallId());
            }
            if (event.eventType() == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
                && !decisions.contains(event.toolCallId())) {
                throw new AgentRuntimeTranscriptException(
                    AgentRuntimeTranscriptFailureCode.TOOL_PAIR_MISSING,
                    "Observation has no earlier decision for the same tool call."
                );
            }
        }
        if (run.nextSequence() != events.size()) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native run checkpoint and append-only event sequence differ."
            );
        }
        if (!events.isEmpty() && events.getFirst().eventType() != AgentRuntimeNativeEventType.RUN_STARTED) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native transcript does not start with RUN_STARTED."
            );
        }
        boolean hasTerminalEvent = !events.isEmpty()
            && events.getLast().eventType() == AgentRuntimeNativeEventType.RUN_TERMINAL;
        if (run.status().terminal() != hasTerminalEvent
            && run.status() != AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native run status and terminal event disagree."
            );
        }
    }

    private Mono<AgentRuntimeNativeRunRecord> validateReplay(
        AgentRuntimeNativeRunRecord existing,
        AgentRuntimeCorrelationIds correlation,
        AgentCapabilityCatalog catalog,
        String seed
    ) {
        boolean matches = existing.sessionId().equals(correlation.sessionId())
            && existing.branchId().equals(correlation.branchId())
            && existing.turnId().equals(correlation.turnId())
            && existing.taskId().equals(correlation.taskId())
            && existing.capabilityProfile().equals(catalog.profile().name())
            && existing.toolsetFingerprint().equals(catalog.toolsetFingerprint())
            && codec.recoverySeedDigest(existing.seedPayloadJson()).equals(codec.recoverySeedDigest(seed));
        return matches ? Mono.just(existing) : conflict("Native run id was replayed with different immutable input.");
    }

    private Mono<AgentRuntimeNativeEventRecord> validateDecisionReplay(
        AgentRuntimeNativeEventRecord existing,
        AgentRuntimeDecision decision,
        AgentRuntimeActionSafety safety,
        String idempotencyKey,
        String payload
    ) {
        boolean matches = existing.decisionType().equals(decision.type().name())
            && existing.actionSafety() == safety
            && idempotencyKey.equals(existing.idempotencyKey())
            && samePayload(existing.payloadJson(), payload);
        return matches ? Mono.just(existing) : conflict("Tool call id was reused for a different decision.");
    }

    private Mono<AgentRuntimeNativeEventRecord> validateObservationReplay(
        AgentRuntimeNativeEventRecord existing,
        AgentRuntimeObservation observation,
        String payload,
        List<UUID> evidenceIds
    ) {
        boolean matches = observation.status().name().equals(existing.outcomeStatus())
            && samePayload(existing.payloadJson(), payload)
            && existing.evidenceIds().equals(evidenceIds);
        return matches ? Mono.just(existing) : conflict("Tool call observation replay differs from its checkpoint.");
    }

    private Mono<AgentRuntimeNativeEventRecord> findPlannerReplay(
        UUID runId,
        AgentRuntimeNativeEventType type,
        String payload
    ) {
        return repository.findEvents(runId)
            .filter(event -> event.eventType() == type && samePayload(event.payloadJson(), payload))
            .next()
            .switchIfEmpty(conflict("Planner failure checkpoint was not appended."));
    }

    private Mono<AgentRuntimeNativeEventRecord> findUnobservedDecision(UUID runId) {
        return repository.findEvents(runId).collectList().flatMap(events -> {
            Set<UUID> observed = new HashSet<>();
            events.stream()
                .filter(event -> event.eventType() == AgentRuntimeNativeEventType.OBSERVATION_COMMITTED)
                .map(AgentRuntimeNativeEventRecord::toolCallId)
                .forEach(observed::add);
            return Flux.fromIterable(events)
                .filter(event -> event.eventType() == AgentRuntimeNativeEventType.DECISION_PENDING)
                .filter(event -> !observed.contains(event.toolCallId()))
                .next();
        });
    }

    private boolean samePayload(String left, String right) {
        return codec.payloadFingerprint(left).equals(codec.payloadFingerprint(right));
    }

    private static AgentRuntimeCorrelationIds requireRunCorrelation(AgentRuntimeState state) {
        AgentRuntimeCorrelationIds correlation = state == null ? null : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation == null) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED,
                "Native transcript requires exact accepted-turn correlation."
            );
        }
        return correlation.withoutToolCallId();
    }

    private static AgentRuntimeCorrelationIds requireToolCorrelation(AgentRuntimeCorrelationIds correlation) {
        if (correlation == null || correlation.toolCallId() == null) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED,
                "Executable checkpoint requires exact tool-call correlation."
            );
        }
        return correlation;
    }

    private static String observationFailureCode(AgentRuntimeObservation observation) {
        Object explicit = observation.details().get("failureCode");
        if (explicit == null) {
            explicit = observation.details().get("errorCode");
        }
        String value = explicit == null ? null : explicit.toString().trim();
        if (value != null && !value.isBlank()) {
            return value.length() <= 80 ? value : value.substring(0, 80);
        }
        return switch (observation.status()) {
            case FAILURE -> "CAPABILITY_FAILURE";
            case UNSUPPORTED -> "UNSUPPORTED_CAPABILITY";
            default -> null;
        };
    }

    private void recordRecoveryClaim(DurableQueueOutcome outcome, long startedNanos) {
        if (durableQueueMetrics != null) {
            durableQueueMetrics.recordOperation(
                DurableQueueName.TRANSCRIPT_RECOVERY,
                DurableQueueOperation.CLAIM,
                outcome,
                Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos))
            );
        }
    }

    private <T> Mono<T> conflict(String message) {
        return Mono.error(new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.CHECKPOINT_CONFLICT,
            message
        ));
    }

    private Throwable repositoryFailure(Throwable error) {
        if (error instanceof AgentRuntimeTranscriptException) {
            return error;
        }
        return new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE,
            "Native transcript repository failed; execution was stopped safely.",
            error
        );
    }

    private boolean isUniqueViolation(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof R2dbcException databaseError
                && "23505".equals(databaseError.getSqlState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
