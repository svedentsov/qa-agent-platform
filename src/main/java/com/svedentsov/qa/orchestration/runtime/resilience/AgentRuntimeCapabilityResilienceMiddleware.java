package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityBinding;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The single resilience middleware around runtime capability execution.
 *
 * <p>It is intentionally the innermost ordered middleware: audit, authorization and trace
 * middleware run once for the logical call, while only the actual capability publisher is
 * re-subscribed for an allowed retry.</p>
 */
@Component
final class AgentRuntimeCapabilityResilienceMiddleware implements AgentRuntimeMiddleware, Ordered {

    static final int ORDER = Ordered.LOWEST_PRECEDENCE - 100;
    private static final Set<String> IDEMPOTENCY_KEYS = Set.of(
            "idempotencyKey",
            "idempotency_key",
            "operationReceipt",
            "operationReceiptId",
            "receiptId",
            "receipt_id"
    );
    private static final Set<String> RETRYABLE_CODES = Set.of(
            "DEPENDENCY_TRANSIENT",
            "PROVIDER_UNAVAILABLE",
            "RETRIEVAL_UNAVAILABLE",
            "SOURCE_NOT_READY",
            "TIMEOUT"
    );

    private final CapabilityResiliencePolicyRegistry policies;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Scheduler timer;
    private final Map<String, BulkheadState> bulkheads = new ConcurrentHashMap<>();
    private final Map<String, FixedRateWindow> rateWindows = new ConcurrentHashMap<>();

    @Autowired
    AgentRuntimeCapabilityResilienceMiddleware(
            CapabilityResiliencePolicyRegistry policies,
            Clock clock,
            MeterRegistry meters
    ) {
        this(policies, clock, meters, Schedulers.parallel());
    }

    AgentRuntimeCapabilityResilienceMiddleware(
            CapabilityResiliencePolicyRegistry policies,
            Clock clock,
            MeterRegistry meters,
            Scheduler timer
    ) {
        this.policies = Objects.requireNonNull(policies, "policies");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.meters = meters;
        this.timer = Objects.requireNonNull(timer, "timer");
        for (String policyId : policies.policyIds()) {
            bulkheads.put(policyId, new BulkheadState());
            rateWindows.put(policyId, new FixedRateWindow());
        }
    }

    @Override
    public int getOrder() {
        return ORDER;
    }

    @Override
    public String name() {
        return "capability-resilience-policy";
    }

    @Override
    public Mono<AgentRuntimeObservation> aroundCapabilityCall(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            RuntimeCapabilityExecution next
    ) {
        Objects.requireNonNull(next, "next");
        return Mono.defer(() -> {
            CapabilityResiliencePolicy policy = policies.require(decision);
            if (!tryRatePermit(policy)) {
                return Mono.just(rejection(decision, policy, "CAPABILITY_RATE_LIMITED", "rate_limit", 0));
            }
            BulkheadState bulkhead = bulkheads.get(policy.id());
            if (!bulkhead.tryAcquire(policy.maxConcurrentCalls())) {
                recordRejection(policy, "bulkhead");
                return Mono.just(rejection(decision, policy, "CAPABILITY_BULKHEAD_FULL", "bulkhead", 0));
            }
            int maximumAttempts = effectiveMaximumAttempts(policy, decision);
            boolean writeRetrySuppressed = policy.write()
                    && policy.maxAttempts() > 1
                    && maximumAttempts == 1;
            return attempt(decision, policy, next, 1, maximumAttempts, writeRetrySuppressed, true)
                    .doFinally(ignored -> bulkhead.release());
        }).doOnNext(observation -> recordCall(
                policies.require(decision),
                metricOutcome(observation)
        )).doOnCancel(() -> recordCall(policies.require(decision), "cancelled"));
    }

    private Mono<AgentRuntimeObservation> attempt(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            RuntimeCapabilityExecution next,
            int attempt,
            int maximumAttempts,
            boolean writeRetrySuppressed,
            boolean ratePermitAlreadyAcquired
    ) {
        Mono<AgentRuntimeObservation> permit = ratePermitAlreadyAcquired
                ? Mono.empty()
                : Mono.defer(() -> tryRatePermit(policy)
                        ? Mono.empty()
                        : Mono.just(rejection(
                                decision,
                                policy,
                                "CAPABILITY_RATE_LIMITED",
                                "rate_limit",
                                attempt - 1
                        )));
        return permit.switchIfEmpty(Mono.defer(() -> Objects.requireNonNull(
                            next.execute(), "Capability execution returned null publisher"))
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Capability execution returned no observation")))
                        .contextWrite(context -> context.put(
                                AgentRuntimeCapabilityBinding.RESILIENCE_MANAGED_CONTEXT_KEY,
                                Boolean.TRUE
                        ))
                        .timeout(policy.timeout(), timer)
                        .flatMap(observation -> handleObservation(
                                decision,
                                policy,
                                next,
                                observation,
                                attempt,
                                maximumAttempts,
                                writeRetrySuppressed
                        ))
                        .onErrorResume(error -> handleError(
                                decision,
                                policy,
                                next,
                                error,
                                attempt,
                                maximumAttempts,
                                writeRetrySuppressed
                        )));
    }

    private Mono<AgentRuntimeObservation> handleObservation(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            RuntimeCapabilityExecution next,
            AgentRuntimeObservation observation,
            int attempt,
            int maximumAttempts,
            boolean writeRetrySuppressed
    ) {
        AgentRuntimeObservation value = Objects.requireNonNull(
                observation, "Capability execution returned null observation");
        boolean retryable = retryableObservation(value);
        if (retryable && attempt < maximumAttempts) {
            return retry(decision, policy, next, attempt, maximumAttempts, writeRetrySuppressed, "observation");
        }
        if (attempt > 1 || retryable || writeRetrySuppressed) {
            return Mono.just(withResilienceDetails(
                    value,
                    policy,
                    attempt,
                    retryable && attempt >= maximumAttempts && maximumAttempts > 1,
                    writeRetrySuppressed
            ));
        }
        return Mono.just(value);
    }

    private Mono<AgentRuntimeObservation> handleError(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            RuntimeCapabilityExecution next,
            Throwable rawError,
            int attempt,
            int maximumAttempts,
            boolean writeRetrySuppressed
    ) {
        Throwable error = Exceptions.unwrap(rawError);
        if (error instanceof CancellationException) {
            return Mono.error(error);
        }
        boolean retryable = retryableError(error);
        if (retryable && attempt < maximumAttempts) {
            return retry(decision, policy, next, attempt, maximumAttempts, writeRetrySuppressed, "exception");
        }
        String code = error instanceof TimeoutException
                ? "CAPABILITY_TIMEOUT"
                : "CAPABILITY_EXECUTION_FAILED";
        return Mono.just(failure(
                decision,
                policy,
                code,
                attempt,
                retryable && maximumAttempts > 1,
                writeRetrySuppressed,
                retryable
        ));
    }

    private Mono<AgentRuntimeObservation> retry(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            RuntimeCapabilityExecution next,
            int completedAttempt,
            int maximumAttempts,
            boolean writeRetrySuppressed,
            String cause
    ) {
        recordRetry(policy, cause);
        Duration delay = policy.retryDelayAfter(completedAttempt);
        return Mono.delay(delay, timer)
                .then(attempt(
                        decision,
                        policy,
                        next,
                        completedAttempt + 1,
                        maximumAttempts,
                        writeRetrySuppressed,
                        false
                ));
    }

    private int effectiveMaximumAttempts(
            CapabilityResiliencePolicy policy,
            AgentRuntimeDecision decision
    ) {
        if (!policy.write() || policy.maxAttempts() == 1) {
            return policy.maxAttempts();
        }
        if (policy.idempotencyRequirement()
                != CapabilityResilienceProperties.IdempotencyRequirement.KEY_OR_RECEIPT) {
            return 1;
        }
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        for (String key : IDEMPOTENCY_KEYS) {
            Object value = arguments.value(key);
            if (value instanceof UUID || value instanceof String text && !text.isBlank()) {
                return policy.maxAttempts();
            }
        }
        return 1;
    }

    private boolean tryRatePermit(CapabilityResiliencePolicy policy) {
        FixedRateWindow window = rateWindows.get(policy.id());
        boolean acquired = window.tryAcquire(clock.millis(), policy.rateWindow(), policy.rateLimit());
        if (!acquired) {
            recordRejection(policy, "rate_limit");
        }
        return acquired;
    }

    private static boolean retryableObservation(AgentRuntimeObservation observation) {
        if (observation.status() != AgentRuntimeObservation.Status.FAILURE) {
            return false;
        }
        Object explicit = observation.details().get("retryable");
        if (Boolean.TRUE.equals(explicit) || "true".equalsIgnoreCase(String.valueOf(explicit))) {
            return true;
        }
        Object code = observation.details().get("failureCode");
        if (code == null) {
            code = observation.details().get("code");
        }
        if (code != null && RETRYABLE_CODES.contains(String.valueOf(code).trim().toUpperCase(Locale.ROOT))) {
            return true;
        }
        Object errorType = observation.details().get("errorType");
        return errorType != null && retryableTypeName(String.valueOf(errorType));
    }

    private static boolean retryableError(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (current instanceof TimeoutException || current instanceof IOException) {
                return true;
            }
            if (retryableTypeName(current.getClass().getName())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean retryableTypeName(String typeName) {
        String normalized = typeName == null ? "" : typeName.toLowerCase(Locale.ROOT);
        return normalized.contains("timeout")
                || normalized.contains("connectexception")
                || normalized.contains("connectionreset")
                || normalized.contains("webclientrequestexception")
                || normalized.contains("transientresource")
                || normalized.contains("temporarilyunavailable")
                || normalized.contains("retryable");
    }

    private AgentRuntimeObservation rejection(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            String code,
            String kind,
            int attempts
    ) {
        return failure(decision, policy, code, attempts, false, false, true, kind);
    }

    private AgentRuntimeObservation failure(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            String code,
            int attempts,
            boolean retryExhausted,
            boolean writeRetrySuppressed,
            boolean retryable
    ) {
        return failure(
                decision,
                policy,
                code,
                attempts,
                retryExhausted,
                writeRetrySuppressed,
                retryable,
                "execution"
        );
    }

    private AgentRuntimeObservation failure(
            AgentRuntimeDecision decision,
            CapabilityResiliencePolicy policy,
            String code,
            int attempts,
            boolean retryExhausted,
            boolean writeRetrySuppressed,
            boolean retryable,
            String category
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("failureCode", code);
        details.put("failureCategory", category);
        details.put("retryable", retryable);
        details.put("resiliencePolicy", policy.id());
        details.put("resilienceAttempts", Math.max(0, attempts));
        details.put("resilienceRetryExhausted", retryExhausted);
        details.put("resilienceWriteRetrySuppressed", writeRetrySuppressed);
        return new AgentRuntimeObservation(
                decision == null || decision.type() == null ? "runtime" : decision.type().name(),
                AgentRuntimeObservation.Status.FAILURE,
                safeSummary(code),
                Map.copyOf(details)
        );
    }

    private static AgentRuntimeObservation withResilienceDetails(
            AgentRuntimeObservation observation,
            CapabilityResiliencePolicy policy,
            int attempts,
            boolean retryExhausted,
            boolean writeRetrySuppressed
    ) {
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("resiliencePolicy", policy.id());
        details.put("resilienceAttempts", attempts);
        details.put("resilienceRetryExhausted", retryExhausted);
        details.put("resilienceWriteRetrySuppressed", writeRetrySuppressed);
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                observation.summary(),
                Map.copyOf(details),
                observation.messageRole(),
                observation.messageName(),
                observation.messageContent(),
                observation.plannerMessageContent()
        );
    }

    private static String safeSummary(String code) {
        return switch (code) {
            case "CAPABILITY_TIMEOUT" -> "Capability execution exceeded its bounded time limit.";
            case "CAPABILITY_RATE_LIMITED" -> "Capability execution is temporarily rate limited.";
            case "CAPABILITY_BULKHEAD_FULL" -> "Capability execution capacity is temporarily full.";
            default -> "Capability execution failed at the resilience boundary.";
        };
    }

    private void recordCall(CapabilityResiliencePolicy policy, String outcome) {
        if (meters != null) {
            meters.counter(
                    "agent_runtime_capability_resilience_calls_total",
                    "policy", policy.id(),
                    "outcome", outcome
            ).increment();
        }
    }

    private void recordRetry(CapabilityResiliencePolicy policy, String cause) {
        if (meters != null) {
            meters.counter(
                    "agent_runtime_capability_resilience_retries_total",
                    "policy", policy.id(),
                    "cause", cause
            ).increment();
        }
    }

    private void recordRejection(CapabilityResiliencePolicy policy, String kind) {
        if (meters != null) {
            meters.counter(
                    "agent_runtime_capability_resilience_rejections_total",
                    "policy", policy.id(),
                    "kind", kind
            ).increment();
        }
    }

    private static String metricOutcome(AgentRuntimeObservation observation) {
        if (observation == null) {
            return "failure";
        }
        Object failureCode = observation.details().get("failureCode");
        if ("CAPABILITY_TIMEOUT".equals(failureCode)) {
            return "timeout";
        }
        if ("CAPABILITY_RATE_LIMITED".equals(failureCode)) {
            return "rate_limited";
        }
        if ("CAPABILITY_BULKHEAD_FULL".equals(failureCode)) {
            return "bulkhead_full";
        }
        return switch (observation.status()) {
            case SUCCESS -> "success";
            case PENDING_APPROVAL -> "pending_approval";
            case FAILURE, UNSUPPORTED -> "failure";
        };
    }

    int inFlight(String policyId) {
        BulkheadState state = bulkheads.get(CapabilityResiliencePolicyRegistry.normalize(policyId));
        return state == null ? 0 : state.inFlight.get();
    }

    private static final class BulkheadState {
        private final AtomicInteger inFlight = new AtomicInteger();

        private boolean tryAcquire(int limit) {
            while (true) {
                int current = inFlight.get();
                if (current >= limit) {
                    return false;
                }
                if (inFlight.compareAndSet(current, current + 1)) {
                    return true;
                }
            }
        }

        private void release() {
            int remaining = inFlight.decrementAndGet();
            if (remaining < 0) {
                inFlight.incrementAndGet();
                throw new IllegalStateException("Capability bulkhead permit was released twice");
            }
        }
    }

    private static final class FixedRateWindow {
        private final AtomicLong windowStartedAt = new AtomicLong(Long.MIN_VALUE);
        private final AtomicInteger permits = new AtomicInteger();

        private synchronized boolean tryAcquire(long now, Duration window, int limit) {
            long startedAt = windowStartedAt.get();
            long windowMillis = window.toMillis();
            if (startedAt == Long.MIN_VALUE || now < startedAt || now - startedAt >= windowMillis) {
                windowStartedAt.set(now);
                permits.set(0);
            }
            if (permits.get() >= limit) {
                return false;
            }
            permits.incrementAndGet();
            return true;
        }
    }
}
