package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeCapabilityResilienceMiddlewareBoundaryTest {

    @Test
    void retryableObservationExhaustsStatusExplicitCodeAndTypeFallbacks() {
        assertThat(retryable(observation(AgentRuntimeObservation.Status.SUCCESS, Map.of()))).isFalse();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("retryable", true)))).isTrue();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("retryable", "TrUe")))).isTrue();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("retryable", false, "failureCode", " timeout ")))).isTrue();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("retryable", false, "code", "provider_unavailable")))).isTrue();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("failureCode", "permanent", "errorType", "ConnectException")))).isTrue();
        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("failureCode", "permanent")))).isFalse();
    }

    @Test
    void retryableErrorsAndTypeNamesCoverEveryCauseDepthAndMarker() {
        assertThat(retryableError(new TimeoutException())).isTrue();
        assertThat(retryableError(new IOException())).isTrue();
        assertThat(retryableError(new RetryableProblem())).isTrue();
        assertThat(retryableError(new IllegalStateException("outer", new IOException()))).isTrue();
        assertThat(retryableError(new IllegalStateException("plain"))).isFalse();
        assertThat(retryableError(null)).isFalse();

        Throwable deep = new IOException();
        for (int index = 0; index < 8; index++) {
            deep = new IllegalStateException("layer", deep);
        }
        assertThat(retryableError(deep)).isFalse();

        for (String marker : new String[]{
                "TimeoutProblem", "ConnectException", "ConnectionReset", "WebClientRequestException",
                "TransientResource", "TemporarilyUnavailable", "RetryableFailure"
        }) {
            assertThat(typeName(marker)).isTrue();
        }
        assertThat(typeName(null)).isFalse();
        assertThat(typeName("PermanentFailure")).isFalse();
    }

    @Test
    void summariesAndMetricOutcomesCoverEveryFixedDimension() {
        assertThat(summary("CAPABILITY_TIMEOUT")).contains("time limit");
        assertThat(summary("CAPABILITY_RATE_LIMITED")).contains("rate limited");
        assertThat(summary("CAPABILITY_BULKHEAD_FULL")).contains("capacity");
        assertThat(summary("OTHER")).contains("failed");

        assertThat(metric(null)).isEqualTo("failure");
        assertThat(metric(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("failureCode", "CAPABILITY_TIMEOUT")))).isEqualTo("timeout");
        assertThat(metric(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("failureCode", "CAPABILITY_RATE_LIMITED")))).isEqualTo("rate_limited");
        assertThat(metric(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("failureCode", "CAPABILITY_BULKHEAD_FULL")))).isEqualTo("bulkhead_full");
        assertThat(metric(observation(AgentRuntimeObservation.Status.SUCCESS, Map.of()))).isEqualTo("success");
        assertThat(metric(observation(AgentRuntimeObservation.Status.PENDING_APPROVAL, Map.of())))
                .isEqualTo("pending_approval");
        assertThat(metric(observation(AgentRuntimeObservation.Status.UNSUPPORTED, Map.of())))
                .isEqualTo("failure");
    }

    @Test
    void privateBulkheadAndRateWindowCoverLimitsResetRollbackAndDoubleRelease() {
        Object bulkhead = construct("BulkheadState");
        assertThat(this.<Boolean>invokeNested(bulkhead, "tryAcquire", new Class<?>[]{int.class}, 1)).isTrue();
        assertThat(this.<Boolean>invokeNested(bulkhead, "tryAcquire", new Class<?>[]{int.class}, 1)).isFalse();
        invokeNested(bulkhead, "release", new Class<?>[]{});
        assertThatThrownBy(() -> invokeNested(bulkhead, "release", new Class<?>[]{}))
                .isInstanceOf(IllegalStateException.class);

        Object window = construct("FixedRateWindow");
        Duration duration = Duration.ofSeconds(10);
        assertThat(this.<Boolean>invokeNested(window, "tryAcquire",
                new Class<?>[]{long.class, Duration.class, int.class}, 100L, duration, 2)).isTrue();
        assertThat(this.<Boolean>invokeNested(window, "tryAcquire",
                new Class<?>[]{long.class, Duration.class, int.class}, 101L, duration, 2)).isTrue();
        assertThat(this.<Boolean>invokeNested(window, "tryAcquire",
                new Class<?>[]{long.class, Duration.class, int.class}, 102L, duration, 2)).isFalse();
        assertThat(this.<Boolean>invokeNested(window, "tryAcquire",
                new Class<?>[]{long.class, Duration.class, int.class}, 99L, duration, 2)).isTrue();
        assertThat(this.<Boolean>invokeNested(window, "tryAcquire",
                new Class<?>[]{long.class, Duration.class, int.class}, 109L, duration, 2)).isTrue();
    }

    @Test
    void effectiveAttemptsFailureFallbacksAndNullMetricsCoverRemainingPolicyGuards() {
        AgentRuntimeCapabilityResilienceMiddleware middleware = middleware(null);
        CapabilityResiliencePolicy read = policy(
                CapabilityResilienceProperties.Operation.READ, 3,
                CapabilityResilienceProperties.IdempotencyRequirement.NOT_REQUIRED);
        CapabilityResiliencePolicy singleWrite = policy(
                CapabilityResilienceProperties.Operation.WRITE, 1,
                CapabilityResilienceProperties.IdempotencyRequirement.KEY_OR_RECEIPT);
        CapabilityResiliencePolicy unguardedWrite = policy(
                CapabilityResilienceProperties.Operation.WRITE, 3,
                CapabilityResilienceProperties.IdempotencyRequirement.NOT_REQUIRED);
        CapabilityResiliencePolicy guardedWrite = policy(
                CapabilityResilienceProperties.Operation.WRITE, 3,
                CapabilityResilienceProperties.IdempotencyRequirement.KEY_OR_RECEIPT);

        assertThat(maxAttempts(middleware, read, AgentRuntimeDecision.callAgent("a", Map.of(), "r")))
                .isEqualTo(3);
        assertThat(maxAttempts(middleware, singleWrite, AgentRuntimeDecision.callAgent("a", Map.of(), "r")))
                .isEqualTo(1);
        assertThat(maxAttempts(middleware, unguardedWrite, AgentRuntimeDecision.callAgent("a", Map.of(), "r")))
                .isEqualTo(1);
        assertThat(maxAttempts(middleware, guardedWrite,
                AgentRuntimeDecision.callAgent("a", Map.of("idempotencyKey", UUID.randomUUID()), "r")))
                .isEqualTo(3);
        assertThat(maxAttempts(middleware, guardedWrite,
                AgentRuntimeDecision.callAgent("a", Map.of("idempotencyKey", " "), "r")))
                .isEqualTo(1);
        assertThat(maxAttempts(middleware, guardedWrite,
                AgentRuntimeDecision.callAgent("a", Map.of("receiptId", "receipt"), "r")))
                .isEqualTo(3);

        AgentRuntimeDecision nullType = mock(AgentRuntimeDecision.class);
        when(nullType.type()).thenReturn(null);
        AgentRuntimeObservation nullDecision = invokeInstance(middleware, "failure",
                new Class<?>[]{AgentRuntimeDecision.class, CapabilityResiliencePolicy.class,
                        String.class, int.class, boolean.class, boolean.class, boolean.class},
                null, read, "OTHER", -1, false, false, false);
        AgentRuntimeObservation nullDecisionType = invokeInstance(middleware, "failure",
                new Class<?>[]{AgentRuntimeDecision.class, CapabilityResiliencePolicy.class,
                        String.class, int.class, boolean.class, boolean.class, boolean.class},
                nullType, read, "OTHER", 1, false, false, false);
        assertThat(nullDecision.capabilityName()).isEqualTo("runtime");
        assertThat(nullDecision.details()).containsEntry("resilienceAttempts", 0);
        assertThat(nullDecisionType.capabilityName()).isEqualTo("runtime");

        invokeInstance(middleware, "recordCall",
                new Class<?>[]{CapabilityResiliencePolicy.class, String.class}, read, "success");
        invokeInstance(middleware, "recordRetry",
                new Class<?>[]{CapabilityResiliencePolicy.class, String.class}, read, "test");
        invokeInstance(middleware, "recordRejection",
                new Class<?>[]{CapabilityResiliencePolicy.class, String.class}, read, "test");
        assertThat(middleware.inFlight("missing-policy")).isZero();

        assertThat(retryable(observation(AgentRuntimeObservation.Status.FAILURE,
                Map.of("retryable", "false", "failureCode", "permanent")))).isFalse();
    }

    private AgentRuntimeObservation observation(AgentRuntimeObservation.Status status,
                                                Map<String, Object> details) {
        return new AgentRuntimeObservation("capability", status, "summary", details);
    }

    private boolean retryable(AgentRuntimeObservation observation) {
        return invokeStatic("retryableObservation", new Class<?>[]{AgentRuntimeObservation.class}, observation);
    }

    private boolean retryableError(Throwable error) {
        return invokeStatic("retryableError", new Class<?>[]{Throwable.class}, error);
    }

    private boolean typeName(String value) {
        return invokeStatic("retryableTypeName", new Class<?>[]{String.class}, value);
    }

    private String summary(String code) {
        return invokeStatic("safeSummary", new Class<?>[]{String.class}, code);
    }

    private String metric(AgentRuntimeObservation observation) {
        return invokeStatic("metricOutcome", new Class<?>[]{AgentRuntimeObservation.class}, observation);
    }

    private AgentRuntimeCapabilityResilienceMiddleware middleware(io.micrometer.core.instrument.MeterRegistry meters) {
        CapabilityResiliencePolicyRegistry registry = mock(CapabilityResiliencePolicyRegistry.class);
        when(registry.policyIds()).thenReturn(List.of());
        return new AgentRuntimeCapabilityResilienceMiddleware(
                registry, Clock.systemUTC(), meters, Schedulers.immediate());
    }

    private CapabilityResiliencePolicy policy(
            CapabilityResilienceProperties.Operation operation,
            int attempts,
            CapabilityResilienceProperties.IdempotencyRequirement idempotency
    ) {
        return new CapabilityResiliencePolicy(
                "boundary", operation, Duration.ofSeconds(1), attempts,
                Duration.ZERO, Duration.ZERO, idempotency, 1, 1, Duration.ofSeconds(1));
    }

    private int maxAttempts(AgentRuntimeCapabilityResilienceMiddleware middleware,
                            CapabilityResiliencePolicy policy,
                            AgentRuntimeDecision decision) {
        return invokeInstance(middleware, "effectiveMaximumAttempts",
                new Class<?>[]{CapabilityResiliencePolicy.class, AgentRuntimeDecision.class},
                policy, decision);
    }

    private Object construct(String simpleName) {
        try {
            Class<?> type = Class.forName(AgentRuntimeCapabilityResilienceMiddleware.class.getName() + "$" + simpleName);
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeStatic(String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = AgentRuntimeCapabilityResilienceMiddleware.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return (T) method.invoke(null, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeNested(Object target, String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return (T) method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeInstance(Object target, String name, Class<?>[] types, Object... arguments) {
        try {
            Method method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return (T) method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static final class RetryableProblem extends RuntimeException {
    }
}
