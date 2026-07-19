package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.bootstrap.AgentRuntimeCapabilitySnapshotProvider;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketScopeLimiter;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Claims interrupted runs and resumes only decisions whose persisted safety class permits replay.
 */
@Service
public class AgentRuntimeRecoveryCoordinator {

    private final AgentRuntimeTranscriptService transcript;
    private final AgentRuntimeTranscriptCodec codec;
    private final AgentRuntimeCapabilitySnapshotProvider snapshotProvider;
    private final AgentRuntimeLoopPort conversationLoop;
    private final AgentRuntimeTranscriptMetrics metrics;
    private final OrchestrationIdSource idSource;
    @Nullable
    private final RuntimeAdmissionExecutionGuard admissionGuard;
    @Nullable
    private final TaskLifecycleService taskLifecycleService;
    private final AgentContextPacketService contextPacketService;
    private final WorkflowAclGrantResolver workflowAclGrantResolver;

    AgentRuntimeRecoveryCoordinator(
        AgentRuntimeTranscriptService transcript,
        AgentRuntimeTranscriptCodec codec,
        AgentRuntimeCapabilitySnapshotProvider snapshotProvider,
        AgentRuntimeLoopPort conversationLoop,
        AgentRuntimeTranscriptMetrics metrics,
        AgentContextPacketService contextPacketService,
        WorkflowAclGrantResolver workflowAclGrantResolver
    ) {
        this(
                transcript, codec, snapshotProvider, conversationLoop, metrics,
                null, null, new SystemOrchestrationIdSource(),
                contextPacketService, workflowAclGrantResolver, SignedRecoveryBoundary.REQUIRED
        );
    }

    @Autowired
    AgentRuntimeRecoveryCoordinator(
        AgentRuntimeTranscriptService transcript,
        AgentRuntimeTranscriptCodec codec,
        AgentRuntimeCapabilitySnapshotProvider snapshotProvider,
        AgentRuntimeLoopPort conversationLoop,
        AgentRuntimeTranscriptMetrics metrics,
        RuntimeAdmissionExecutionGuard admissionGuard,
        TaskLifecycleService taskLifecycleService,
        OrchestrationIdSource idSource,
        AgentContextPacketService contextPacketService,
        WorkflowAclGrantResolver workflowAclGrantResolver
    ) {
        this(
                transcript, codec, snapshotProvider, conversationLoop, metrics,
                admissionGuard, taskLifecycleService, idSource,
                contextPacketService, workflowAclGrantResolver, SignedRecoveryBoundary.REQUIRED
        );
    }

    private AgentRuntimeRecoveryCoordinator(
        AgentRuntimeTranscriptService transcript,
        AgentRuntimeTranscriptCodec codec,
        AgentRuntimeCapabilitySnapshotProvider snapshotProvider,
        AgentRuntimeLoopPort conversationLoop,
        AgentRuntimeTranscriptMetrics metrics,
        @Nullable RuntimeAdmissionExecutionGuard admissionGuard,
        @Nullable TaskLifecycleService taskLifecycleService,
        OrchestrationIdSource idSource,
        AgentContextPacketService contextPacketService,
        WorkflowAclGrantResolver workflowAclGrantResolver,
        SignedRecoveryBoundary signedRecoveryBoundary
    ) {
        this.transcript = Objects.requireNonNull(transcript, "transcript");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.snapshotProvider = Objects.requireNonNull(snapshotProvider, "snapshotProvider");
        this.conversationLoop = Objects.requireNonNull(conversationLoop, "conversationLoop");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.admissionGuard = admissionGuard;
        this.taskLifecycleService = taskLifecycleService;
        Objects.requireNonNull(signedRecoveryBoundary, "signedRecoveryBoundary");
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
        this.workflowAclGrantResolver = Objects.requireNonNull(
                workflowAclGrantResolver, "workflowAclGrantResolver");
    }

    public Flux<AgentRuntimeRecoveryOutcome> recoverBatch(String workerId, int limit) {
        String owner = normalizedOwner(workerId);
        return transcript.findRecoverable(Math.max(1, limit))
            .concatMap(run -> recoverOne(run.runId(), owner)
                .onErrorResume(error -> Mono.just(AgentRuntimeRecoveryOutcome.notRecovered(
                    run.runId(),
                    run.status(),
                    failureCode(error)
                ))));
    }

    public Mono<AgentRuntimeRecoveryOutcome> recoverOne(UUID runId, String workerId) {
        String owner = normalizedOwner(workerId);
        UUID leaseToken = idSource.next("agent-runtime-native-recovery-lease");
        Mono<Void> accepted = admissionGuard == null
            ? Mono.empty()
            : admissionGuard.acceptControl(RuntimeWorkClass.RESUME);
        return accepted.then(transcript.claimRecovery(runId, owner, leaseToken))
            .flatMap(this::recoverClaimed)
            .doOnNext(metrics::recordRecovery)
            .doOnError(error -> metrics.recordFailure(error instanceof AgentRuntimeTranscriptException failure
                ? failure.code()
                : AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE));
    }

    private Mono<AgentRuntimeRecoveryOutcome> recoverClaimed(AgentRuntimeNativeRunRecord claimed) {
        if (claimed.leaseToken() == null) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.RECOVERY_LEASE_UNAVAILABLE,
                "Claimed native recovery run has no fencing token."
            ));
        }
        return transcript.underRecoveryLease(
            claimed.runId(),
            claimed.leaseToken(),
            Mono.defer(() -> recoverClaimedUnderLease(claimed))
        );
    }

    private Mono<AgentRuntimeRecoveryOutcome> recoverClaimedUnderLease(
        AgentRuntimeNativeRunRecord claimed
    ) {
        AgentCapabilityCatalog catalog;
        try {
            catalog = currentCatalog(claimed);
        } catch (RuntimeException error) {
            return transcript.requireRecoveryAction(
                    claimed,
                    AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED
                )
                .thenReturn(AgentRuntimeRecoveryOutcome.manual(
                    claimed.runId(), AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED
                ));
        }
        return transcript.reconstruct(claimed.runId(), catalog)
            .flatMap(snapshot -> secureRecoverySnapshot(claimed, snapshot))
            .flatMap(snapshot -> {
                if (snapshot.hasPendingDecision()
                    && (snapshot.pendingActionSafety() == null
                    || !snapshot.pendingActionSafety().automaticallyResumable())) {
                    return transcript.requireRecoveryAction(claimed, snapshot)
                        .thenReturn(AgentRuntimeRecoveryOutcome.manual(
                            claimed.runId(),
                            AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED
                        ));
                }
                Mono<AgentRuntimeRecoveryOutcome> continuation = transcript.resumeClaimed(
                            claimed.runId(), claimed.leaseToken())
                    .then(Mono.defer(() -> conversationLoop.resume(
                            snapshot,
                            claimed.taskId(),
                            new ArrayList<Map<String, Object>>()
                        )))
                    .map(result -> AgentRuntimeRecoveryOutcome.resumed(
                        claimed.runId(), result.status()
                    ));
                if (admissionGuard == null) {
                    return continuation;
                }
                return admissionGuard.execute(
                    recoveryAdmissionRequest(claimed, snapshot),
                    ignored -> transcript.resumeClaimed(claimed.runId(), claimed.leaseToken())
                        .then(Mono.defer(() -> conversationLoop.resume(
                            snapshot,
                            claimed.taskId(),
                            new ArrayList<Map<String, Object>>()
                        ))),
                    (lease, signal) -> terminalizeRecoverySignal(claimed, signal)
                ).map(result -> AgentRuntimeRecoveryOutcome.resumed(
                    claimed.runId(), result.status()
                ));
            })
            .onErrorResume(AgentRuntimeTranscriptException.class, error -> {
                if (error.code() != AgentRuntimeTranscriptFailureCode.TOOLSET_CHANGED
                    && error.code() != AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT) {
                    return Mono.error(error);
                }
                return transcript.requireRecoveryAction(claimed, error.code())
                    .thenReturn(AgentRuntimeRecoveryOutcome.manual(claimed.runId(), error.code()));
            });
    }

    private Mono<AgentRuntimeRecoverySnapshot> secureRecoverySnapshot(
        AgentRuntimeNativeRunRecord claimed,
        AgentRuntimeRecoverySnapshot snapshot
    ) {
        if (!contextPacketService.enabled()) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native recovery requires signed ContextPacket support."
            ));
        }
        AgentDurableContextPacketSnapshot durablePacket = codec.recoveryPacket(claimed.seedPayloadJson());
        if (durablePacket == null) {
            return Mono.error(new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
                "Native recovery seed has no signed ContextPacket snapshot."
            ));
        }
        return contextPacketService.claimRecovery(
                durablePacket,
                claimed.runId(),
                claimed.taskId(),
                claimed.sessionId(),
                codec.recoverySeedDigest(claimed.seedPayloadJson())
            )
            .map(packet -> {
                contextPacketService.revalidateCurrentAcl(packet, workflowAclGrantResolver);
                AgentRuntimeState state = snapshot.state();
                com.svedentsov.qa.agent.AgentContext securedContext =
                        contextPacketService.attachToRecoveryContext(state.context(), packet);
                AgentRuntimeState securedState = new AgentRuntimeState(
                    state.request(),
                    securedContext,
                    AgentContextPacketScopeLimiter.limitCatalog(state.catalog(), securedContext),
                    state.observations(),
                    state.iteration()
                );
                return new AgentRuntimeRecoverySnapshot(
                    snapshot.run(),
                    securedState,
                    snapshot.agentCallCount(),
                    snapshot.pendingDecision(),
                    snapshot.pendingToolCallId(),
                    snapshot.pendingIdempotencyKey(),
                    snapshot.pendingActionSafety()
                );
            });
    }

    private enum SignedRecoveryBoundary {
        REQUIRED
    }

    private RuntimeAdmissionRequest recoveryAdmissionRequest(
        AgentRuntimeNativeRunRecord claimed,
        AgentRuntimeRecoverySnapshot snapshot
    ) {
        IsolationScope scope = isolationScope(snapshot);
        return new RuntimeAdmissionRequest(
            claimed.taskId(),
            claimed.sessionId(),
            scope.tenantId(),
            scope.principalId(),
            RuntimeWorkClass.INTERACTIVE,
            claimed.leaseOwner()
        );
    }

    private Mono<Void> terminalizeRecoverySignal(
        AgentRuntimeNativeRunRecord claimed,
        RuntimeAdmissionExecutionGuard.TerminalSignal<com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult> signal
    ) {
        if (taskLifecycleService == null) {
            return Mono.error(new IllegalStateException(
                "Recovery admission requires durable task terminalization"
            ));
        }
        if (signal.kind() == RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE) {
            return taskLifecycleService.terminalizeRuntimeStatus(
                claimed.taskId(),
                signal.value().status(),
                null
            );
        }
        if (signal.isCancellation()) {
            return taskLifecycleService.terminalizeRuntimeStatus(
                claimed.taskId(),
                com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus.CANCELLED,
                signal.error()
            );
        }
        return taskLifecycleService.terminalizeRuntimeStatus(
            claimed.taskId(),
            com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus.FAILED,
            signal.error()
        );
    }

    private IsolationScope isolationScope(AgentRuntimeRecoverySnapshot snapshot) {
        Object raw = snapshot.state().context().payload().get(
            AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY
        );
        if (raw instanceof AgentRuntimeIsolationEnvelope envelope) {
            return new IsolationScope(envelope.tenantId(), firstText(envelope.userId(), envelope.username()));
        }
        if (raw instanceof Map<?, ?> values) {
            return new IsolationScope(
                text(values.get("tenantId")),
                firstText(text(values.get("userId")), text(values.get("username")))
            );
        }
        return new IsolationScope(null, null);
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private record IsolationScope(String tenantId, String principalId) {
    }

    private static AgentRuntimeTranscriptFailureCode failureCode(Throwable error) {
        return error instanceof AgentRuntimeTranscriptException failure
            ? failure.code()
            : AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE;
    }

    private AgentCapabilityCatalog currentCatalog(AgentRuntimeNativeRunRecord run) {
        UniversalRequest request = codec.decodeRequest(run.seedPayloadJson());
        CapabilityProfile profile = CapabilityProfile.valueOf(
            run.capabilityProfile().toUpperCase(Locale.ROOT)
        );
        return snapshotProvider.recovery(request, profile);
    }

    private static String normalizedOwner(String workerId) {
        String value = workerId == null || workerId.isBlank()
            ? "native-transcript-recovery"
            : workerId.trim();
        return value.length() <= 255 ? value : value.substring(0, 255);
    }
}
