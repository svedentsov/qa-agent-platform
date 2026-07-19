package com.svedentsov.qa.iam.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Objects;

/** Low-cardinality IAM metrics. Identity, IP, email, and reason are never tags. */
@Component
public final class IamSecurityMetrics {

    private final MeterRegistry registry;

    public IamSecurityMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void authentication(String outcome) {
        authentication(outcome, "unknown");
    }

    public void authentication(String outcome, String principalClass) {
        registry.counter(
                "iam.authentication.events",
                "outcome", bounded(outcome),
                "principal_class", bounded(principalClass)
        ).increment();
    }

    public void authorization(String permission, boolean allowed) {
        registry.counter(
                "iam.authorization.decisions",
                "permission", bounded(permission),
                "decision", allowed ? "allowed" : "denied"
        ).increment();
    }

    public void backgroundAuthorization(boolean allowed) {
        registry.counter(
                "iam.background.authorization.revalidations",
                "decision", allowed ? "allowed" : "denied"
        ).increment();
    }

    public <T> Mono<T> trackAdminMutation(String action, Mono<T> operation) {
        Objects.requireNonNull(operation, "operation");
        String boundedAction = bounded(action);
        return operation
                .doOnSuccess(ignored -> registry.counter(
                        "iam.admin.mutations", "action", boundedAction, "outcome", "success"
                ).increment())
                .doOnError(ignored -> registry.counter(
                        "iam.admin.mutations", "action", boundedAction, "outcome", "failure"
                ).increment());
    }

    private String bounded(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.length() <= 64 ? normalized : normalized.substring(0, 64);
    }
}
