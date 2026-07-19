package com.svedentsov.qa.orchestration.runtime.resilience;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded, fail-closed resilience settings for every runtime capability family.
 *
 * <p>The map is deliberately explicit. Adding a new runtime decision or a typed capability
 * without a matching entry prevents application startup instead of silently inheriting an
 * unsafe retry policy.</p>
 */
@ConfigurationProperties(prefix = "app.agent-runtime.resilience")
@Component
final class CapabilityResilienceProperties {

    private Map<String, Policy> bindings = defaults();

    public Map<String, Policy> getBindings() {
        return bindings;
    }

    public void setBindings(Map<String, Policy> bindings) {
        this.bindings = new LinkedHashMap<>(bindings == null ? Map.of() : bindings);
    }

    private static Map<String, Policy> defaults() {
        Map<String, Policy> result = new LinkedHashMap<>();

        result.put("final-answer", local(Duration.ofSeconds(2), 256, 2_000));
        result.put("controlled-stop", local(Duration.ofSeconds(2), 256, 2_000));

        result.put("capability-search", read(Duration.ofSeconds(5), 3, 128, 1_000));
        result.put("capability-describe", read(Duration.ofSeconds(5), 3, 128, 1_000));
        result.put("session-search", read(Duration.ofSeconds(15), 3, 64, 500));
        result.put("skill-view", read(Duration.ofSeconds(15), 3, 64, 500));
        result.put("source-list", read(Duration.ofSeconds(15), 3, 64, 500));
        result.put("source-resolve", read(Duration.ofSeconds(20), 3, 64, 500));
        result.put("call-rag", read(Duration.ofSeconds(45), 2, 24, 200));

        result.put("memory-propose", write(Duration.ofSeconds(20), 32, 200));
        result.put("skill-update-propose", write(Duration.ofSeconds(20), 32, 200));
        result.put("call-agent", write(Duration.ofSeconds(90), 16, 100));
        result.put("delegate-task", write(Duration.ofSeconds(30), 32, 200));
        result.put("call-pipeline", write(Duration.ofSeconds(90), 12, 80));
        result.put("deterministic-command", write(Duration.ofSeconds(30), 32, 200));
        result.put("source-read", write(Duration.ofSeconds(30), 48, 300));
        result.put("source-search", write(Duration.ofSeconds(45), 32, 200));

        return result;
    }

    private static Policy local(Duration timeout, int concurrent, int rate) {
        return policy(Operation.LOCAL, timeout, 1, IdempotencyRequirement.NOT_REQUIRED, concurrent, rate);
    }

    private static Policy read(Duration timeout, int attempts, int concurrent, int rate) {
        return policy(Operation.READ, timeout, attempts, IdempotencyRequirement.NOT_REQUIRED, concurrent, rate);
    }

    private static Policy write(Duration timeout, int concurrent, int rate) {
        return policy(Operation.WRITE, timeout, 1, IdempotencyRequirement.KEY_OR_RECEIPT, concurrent, rate);
    }

    private static Policy policy(
            Operation operation,
            Duration timeout,
            int attempts,
            IdempotencyRequirement idempotency,
            int concurrent,
            int rate
    ) {
        Policy policy = new Policy();
        policy.setOperation(operation);
        policy.setTimeout(timeout);
        policy.setMaxAttempts(attempts);
        policy.setIdempotencyRequirement(idempotency);
        policy.setMaxConcurrentCalls(concurrent);
        policy.setRateLimit(rate);
        return policy;
    }

    public enum Operation {
        LOCAL,
        READ,
        WRITE
    }

    public enum IdempotencyRequirement {
        NOT_REQUIRED,
        KEY_OR_RECEIPT
    }

    /** Mutable binding target used only by Spring's configuration binder. */
    public static class Policy {
        private Operation operation = Operation.READ;
        private Duration timeout = Duration.ofSeconds(30);
        private int maxAttempts = 1;
        private Duration retryDelay = Duration.ofMillis(100);
        private Duration maxRetryDelay = Duration.ofSeconds(2);
        private IdempotencyRequirement idempotencyRequirement = IdempotencyRequirement.NOT_REQUIRED;
        private int maxConcurrentCalls = 32;
        private int rateLimit = 100;
        private Duration rateWindow = Duration.ofSeconds(1);

        public Operation getOperation() {
            return operation;
        }

        public void setOperation(Operation operation) {
            this.operation = operation;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getRetryDelay() {
            return retryDelay;
        }

        public void setRetryDelay(Duration retryDelay) {
            this.retryDelay = retryDelay;
        }

        public Duration getMaxRetryDelay() {
            return maxRetryDelay;
        }

        public void setMaxRetryDelay(Duration maxRetryDelay) {
            this.maxRetryDelay = maxRetryDelay;
        }

        public IdempotencyRequirement getIdempotencyRequirement() {
            return idempotencyRequirement;
        }

        public void setIdempotencyRequirement(IdempotencyRequirement idempotencyRequirement) {
            this.idempotencyRequirement = idempotencyRequirement;
        }

        public int getMaxConcurrentCalls() {
            return maxConcurrentCalls;
        }

        public void setMaxConcurrentCalls(int maxConcurrentCalls) {
            this.maxConcurrentCalls = maxConcurrentCalls;
        }

        public int getRateLimit() {
            return rateLimit;
        }

        public void setRateLimit(int rateLimit) {
            this.rateLimit = rateLimit;
        }

        public Duration getRateWindow() {
            return rateWindow;
        }

        public void setRateWindow(Duration rateWindow) {
            this.rateWindow = rateWindow;
        }
    }
}
