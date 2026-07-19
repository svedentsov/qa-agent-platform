package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One absolute, monotonic-narrowing wall-clock deadline shared by planner, tools and persistence.
 *
 * <p>The context representation is an ISO-8601 scalar so durable transcript recovery preserves the
 * original boundary instead of granting every recovered process or planner iteration a fresh timeout.</p>
 */
public record AgentRuntimeDeadline(Instant expiresAt) {

    public static final String CONTEXT_KEY = "agentRuntimeDeadline";

    public AgentRuntimeDeadline {
        expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public static AgentRuntimeDeadline resolve(AgentContext context, int maxDurationSeconds, Instant now) {
        Instant effectiveNow = Objects.requireNonNull(now, "now");
        Instant configured = effectiveNow.plusSeconds(Math.max(0, maxDurationSeconds));
        Optional<AgentRuntimeDeadline> parsed = from(context);
        if (declaresDeadline(context) && parsed.isEmpty()) {
            // A corrupted durable boundary must never turn into a fresh full budget.
            return new AgentRuntimeDeadline(effectiveNow);
        }
        Instant inherited = parsed.map(AgentRuntimeDeadline::expiresAt).orElse(configured);
        return new AgentRuntimeDeadline(inherited.isBefore(configured) ? inherited : configured);
    }

    public static Optional<AgentRuntimeDeadline> from(AgentRuntimeState state) {
        return state == null ? Optional.empty() : from(state.context());
    }

    public static Optional<AgentRuntimeDeadline> from(AgentContext context) {
        if (context == null || context.payload() == null) {
            return Optional.empty();
        }
        Object raw = context.payload().get(CONTEXT_KEY);
        if (raw instanceof AgentRuntimeDeadline deadline) {
            return Optional.of(deadline);
        }
        if (raw instanceof Instant instant) {
            return Optional.of(new AgentRuntimeDeadline(instant));
        }
        if (raw instanceof CharSequence text && !text.toString().isBlank()) {
            try {
                return Optional.of(new AgentRuntimeDeadline(Instant.parse(text.toString().trim())));
            } catch (DateTimeParseException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public AgentContext attach(AgentContext context) {
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put(CONTEXT_KEY, expiresAt.toString());
        return context == null
            ? new AgentContext(payload)
            : new AgentContext(context.sessionId(), context.traceId(), payload);
    }

    public Duration remaining(Instant now) {
        Duration remaining = Duration.between(Objects.requireNonNull(now, "now"), expiresAt);
        return remaining.isNegative() || remaining.isZero() ? Duration.ZERO : remaining;
    }

    public long remainingMillis(Instant now) {
        return remaining(now).toMillis();
    }

    public boolean expired(Instant now) {
        return remaining(now).isZero();
    }

    public AgentRuntimeDeadlineExceededException exceeded(String stage) {
        return new AgentRuntimeDeadlineExceededException(expiresAt, stage);
    }

    /**
     * Applies the remaining part of this absolute deadline without resetting it.
     */
    public <T> Mono<T> enforce(Mono<T> source, String stage) {
        return enforce(source, stage, Instant::now);
    }

    /** Applies this deadline using the same clock that created the durable boundary. */
    public <T> Mono<T> enforce(Mono<T> source, String stage, OrchestrationTimeSource timeSource) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(timeSource, "timeSource");
        return Mono.defer(() -> {
            Duration remaining = remaining(timeSource.now());
            if (remaining.isZero()) {
                return Mono.error(exceeded(stage));
            }
            return source.timeout(remaining, Mono.error(exceeded(stage)));
        });
    }

    /**
     * Flux counterpart used by streaming orchestration boundaries.
     */
    public <T> Flux<T> enforce(Flux<T> source, String stage) {
        return enforce(source, stage, Instant::now);
    }

    /** Flux counterpart that keeps replay and virtual-time execution deterministic. */
    public <T> Flux<T> enforce(Flux<T> source, String stage, OrchestrationTimeSource timeSource) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(timeSource, "timeSource");
        return Flux.defer(() -> {
            Duration remaining = remaining(timeSource.now());
            if (remaining.isZero()) {
                return Flux.error(exceeded(stage));
            }
            return source.timeout(
                Mono.delay(remaining),
                ignored -> {
                    Duration nextRemaining = remaining(timeSource.now());
                    return nextRemaining.isZero() ? Mono.just(0L) : Mono.delay(nextRemaining);
                },
                Flux.error(exceeded(stage))
            );
        });
    }

    private static boolean declaresDeadline(AgentContext context) {
        return context != null
            && context.payload() != null
            && context.payload().containsKey(CONTEXT_KEY);
    }
}
