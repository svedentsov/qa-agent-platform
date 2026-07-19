package com.svedentsov.qa.orchestration.runtime.delegation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementContractValues;
import com.svedentsov.qa.orchestration.runtime.AgentChildRuntimeLauncher;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;

/** Executes one fenced durable child claim; a late completion can never commit through a lost lease. */
@Component
public class AgentDurableDelegationExecutionCoordinator {

    private static final int RESULT_SCHEMA_VERSION = 1;
    private static final Logger log = LoggerFactory.getLogger(
            AgentDurableDelegationExecutionCoordinator.class);
    private static final AtomicLong LEASE_LOSS_COUNT = new AtomicLong();

    private final DurableDelegationStore store;
    private final AgentDurableDelegationInvocationMapper invocationMapper;
    private final AgentChildRuntimeLauncher launcher;
    private final DurableDelegationProperties properties;
    private final ObjectMapper objectMapper;
    private final DelegationDatabaseClock databaseClock;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    public AgentDurableDelegationExecutionCoordinator(
            DurableDelegationStore store,
            AgentDurableDelegationInvocationMapper invocationMapper,
            AgentChildRuntimeLauncher launcher,
            DurableDelegationProperties properties,
            DelegationDatabaseClock databaseClock,
            ObjectMapper objectMapper,
            BackgroundAuthorizationService backgroundAuthorizationService
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.invocationMapper = Objects.requireNonNull(invocationMapper, "invocationMapper");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.databaseClock = Objects.requireNonNull(databaseClock, "databaseClock");
        this.backgroundAuthorizationService = Objects.requireNonNull(
                backgroundAuthorizationService, "backgroundAuthorizationService");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    public Mono<ExecutedDelegation> execute(DelegationClaim claim) {
        DelegationClaim initial = Objects.requireNonNull(claim, "claim");
        return invocationMapper.restoreClaimed(initial)
                .onErrorResume(error -> escalation(initial, error).then(Mono.empty()))
                .flatMap(restored -> executeRestored(initial, restored));
    }

    /** Worker facade that deliberately does not expose the internal commit tuple. */
    Mono<Void> executeBackground(DelegationClaim claim) {
        return execute(claim).then();
    }

    private Mono<ExecutedDelegation> executeRestored(
            DelegationClaim initial,
            AgentDurableDelegationInvocationMapper.RestoredInvocation restored
    ) {
        AtomicReference<DelegationClaim> current = new AtomicReference<>(initial);
        Mono<AgentRuntimeObservation> rawExecution = Mono.defer(() -> launcher.execute(restored))
                .switchIfEmpty(Mono.just(new AgentRuntimeObservation(
                        "subagent:" + restored.target(),
                        AgentRuntimeObservation.Status.FAILURE,
                        "Delegated runtime completed without a result.",
                        Map.of("failureCode", "EMPTY_CHILD_RUNTIME_RESULT"))))
                .onErrorResume(error -> Mono.just(failureObservation(restored.target(), error)));
        Mono<AgentRuntimeObservation> execution = authorizedExecution(restored, rawExecution)
                .onErrorResume(error -> Mono.just(failureObservation(restored.target(), error)));
        Mono<AgentRuntimeObservation> leaseGuard = Flux.interval(properties.getHeartbeatInterval())
                .concatMap(ignored -> databaseClock.now().flatMap(databaseNow -> store.heartbeat(
                                current.get(),
                                databaseNow,
                                properties.getLeaseDuration()))
                        .switchIfEmpty(Mono.error(new LeaseLostException()))
                        .flatMap(renewed -> {
                            current.set(renewed);
                            if (renewed.cancellation() != null) {
                                return Mono.error(new CancellationObservedException(renewed));
                            }
                            return Mono.just(renewed);
                        }))
                .then(Mono.never());
        return Mono.firstWithSignal(execution, leaseGuard)
                .flatMap(observation -> commit(current.get(), restored, observation))
                .onErrorResume(CancellationObservedException.class, cancelled ->
                        databaseClock.now()
                                .flatMap(databaseNow -> store.acknowledgeCancellation(
                                        cancelled.claim(), databaseNow))
                                .then(Mono.empty()))
                .onErrorResume(LeaseLostException.class, ignored -> {
                    reportLeaseLoss(initial);
                    return Mono.empty();
                });
    }

    private Mono<AgentRuntimeObservation> authorizedExecution(
            AgentDurableDelegationInvocationMapper.RestoredInvocation restored,
            Mono<AgentRuntimeObservation> execution
    ) {
        BackgroundAuthorizationLease accessLease = restored.accessLease();
        if (accessLease == null) {
            return Mono.error(new IllegalStateException(
                    "Durable human delegation has no restart-safe IAM access lease"));
        }
        return backgroundAuthorizationService.authorizeStreamingSideEffect(
                        accessLease,
                        () -> execution)
                .single();
    }

    private Mono<ExecutedDelegation> commit(
            DelegationClaim claim,
            AgentDurableDelegationInvocationMapper.RestoredInvocation restored,
            AgentRuntimeObservation observation
    ) {
        DelegationOutcome outcome = observation.status() == AgentRuntimeObservation.Status.SUCCESS
                ? DelegationOutcome.SUCCEEDED
                : DelegationOutcome.FAILED;
        DelegationResultDraft result = resultDraft(
                claim.handleId(),
                restored.parentExecutionId(),
                restored.childRunId(),
                outcome,
                observation);
        return databaseClock.now()
                .flatMap(databaseNow -> store.commitResult(claim, result, databaseNow)
                        .switchIfEmpty(store.acknowledgeCancellation(claim, databaseNow)
                                .flatMap(acknowledged -> acknowledged
                                        ? Mono.<DelegationResultCommit>empty()
                                        : Mono.<DelegationResultCommit>error(new LeaseLostException()))))
                .map(commit -> new ExecutedDelegation(observation(commit.result()), commit));
    }

    public DelegationResultDraft resultDraft(
            UUID handleId,
            UUID parentExecutionId,
            UUID childRunId,
            DelegationOutcome outcome,
            AgentRuntimeObservation observation
    ) {
        ResultPayload payload = new ResultPayload(
                "1.0",
                Objects.requireNonNull(handleId, "handleId"),
                Objects.requireNonNull(parentExecutionId, "parentExecutionId"),
                Objects.requireNonNull(childRunId, "childRunId"),
                Objects.requireNonNull(outcome, "outcome").name(),
                Objects.requireNonNull(observation, "observation"));
        String resultJson = write(payload);
        return new DelegationResultDraft(
                outcome,
                childRunId,
                resultJson,
                RESULT_SCHEMA_VERSION,
                sha256(resultJson));
    }

    public AgentRuntimeObservation observation(DelegationResult result) {
        try {
            ResultPayload payload = objectMapper.readValue(
                    Objects.requireNonNull(result, "result").resultJson(),
                    ResultPayload.class);
            return Objects.requireNonNull(payload.observation(), "persisted observation");
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("persisted delegation result is not readable", error);
        }
    }

    private Mono<Boolean> escalation(DelegationClaim claim, Throwable error) {
        String code = error instanceof AgentContextPacketException packet
                ? packet.failureCode().name()
                : "DURABLE_INVOCATION_INVALID";
        String reason = "Durable invocation validation failed: "
                + ImprovementContractValues.safeErrorSummary(error);
        return databaseClock.now()
                .flatMap(databaseNow -> store.escalate(claim, code, reason, databaseNow));
    }

    public Mono<Instant> databaseNow() {
        return databaseClock.now();
    }

    public Mono<AgentRuntimeObservation> awaitResult(UUID handleId, Duration timeout) {
        Duration bounded = timeout == null || timeout.isNegative() || timeout.isZero()
                ? Duration.ofSeconds(30)
                : timeout.compareTo(Duration.ofSeconds(55)) > 0
                ? Duration.ofSeconds(55)
                : timeout;
        return Flux.interval(Duration.ZERO, Duration.ofMillis(200))
                .concatMap(ignored -> store.findResult(handleId)
                        .map(this::observation))
                .next()
                .timeout(bounded, Mono.empty());
    }

    private static void reportLeaseLoss(DelegationClaim claim) {
        long count = LEASE_LOSS_COUNT.incrementAndGet();
        if (count <= 10 || count % 100 == 0) {
            log.warn(
                    "DURABLE_DELEGATION_LEASE_LOST handle={} generation={} observedCount={}",
                    claim.handleId(),
                    claim.lease().fence().generation(),
                    count);
        }
    }

    private static AgentRuntimeObservation failureObservation(String target, Throwable error) {
        String errorCategory = ImprovementContractValues.safeErrorSummary(error);
        return new AgentRuntimeObservation(
                "subagent:" + target,
                AgentRuntimeObservation.Status.FAILURE,
                "Delegated runtime failed: " + errorCategory,
                Map.of("failureType", errorCategory));
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("delegation result cannot be serialized", error);
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    public record ExecutedDelegation(
            AgentRuntimeObservation observation,
            DelegationResultCommit commit
    ) {
        public ExecutedDelegation {
            Objects.requireNonNull(observation, "observation");
            Objects.requireNonNull(commit, "commit");
        }
    }

    private record ResultPayload(
            String schemaVersion,
            UUID handleId,
            UUID parentExecutionId,
            UUID childExecutionId,
            String outcome,
            AgentRuntimeObservation observation
    ) {
    }

    private static final class LeaseLostException extends RuntimeException {
    }

    private static final class CancellationObservedException extends RuntimeException {
        private final DelegationClaim claim;

        private CancellationObservedException(DelegationClaim claim) {
            this.claim = claim;
        }

        private DelegationClaim claim() {
            return claim;
        }
    }
}
