package com.svedentsov.qa.audit.application;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Fail-closed configuration guard for the approved Audit projector freshness SLO.
 *
 * <p>The guard constrains scheduling cadence; production-like observed p95 still has to be
 * demonstrated by the load gate and must not be inferred from this configuration contract.</p>
 */
@Component
public final class AuditProjectorFreshnessStartupValidator implements SmartInitializingSingleton {

    public static final Duration MAX_PROJECTOR_DELAY = Duration.ofSeconds(30);

    private static final List<ProjectorSpec> PROJECTORS = List.of(
            new ProjectorSpec(
                    AuditOutboxProjectionScheduler.class,
                    "app.audit.outbox", Duration.ofSeconds(1), Duration.ofSeconds(5)
            ),
            new ProjectorSpec(
                    AgentRuntimeAuditProjectionScheduler.class,
                    "app.audit.agent-runtime", Duration.ofSeconds(2), Duration.ofSeconds(10)
            ),
            new ProjectorSpec(
                    ScheduleAuditProjectionScheduler.class,
                    "app.audit.schedule", Duration.ofSeconds(5), Duration.ofSeconds(15)
            ),
            new ProjectorSpec(
                    AgentOpsLegacyAuditProjectionScheduler.class,
                    "app.audit.agentops-legacy", Duration.ofSeconds(5), Duration.ofSeconds(20)
            ),
            new ProjectorSpec(
                    LegacyAgentExecutionAuditProjectionScheduler.class,
                    "app.audit.legacy-agent-history", Duration.ofSeconds(30), Duration.ofSeconds(30)
            ),
            new ProjectorSpec(
                    AssistantTurnAuditProjectionScheduler.class,
                    "app.audit.assistant-turn", Duration.ofSeconds(2), Duration.ofSeconds(8)
            )
    );

    private final Environment environment;

    public AuditProjectorFreshnessStartupValidator(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void afterSingletonsInstantiated() {
        PROJECTORS.forEach(this::validate);
    }

    static List<ProjectorSpec> specs() {
        return PROJECTORS;
    }

    private void validate(ProjectorSpec spec) {
        boolean enabled = environment.getProperty(
                spec.prefix() + ".projector-enabled", Boolean.class, true
        );
        if (!enabled) {
            return;
        }
        validateDuration(
                spec.prefix() + ".poll-delay", spec.defaultPollDelay(), false
        );
        validateDuration(
                spec.prefix() + ".initial-delay", spec.defaultInitialDelay(), true
        );
    }

    private void validateDuration(String property, Duration fallback, boolean initial) {
        Duration configured;
        String value = environment.getProperty(property);
        try {
            configured = value == null ? fallback : DurationStyle.detectAndParse(value);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid Audit projector duration: " + property, exception);
        }
        boolean invalidLowerBound = initial ? configured.isNegative() : configured.isZero() || configured.isNegative();
        if (invalidLowerBound || configured.compareTo(MAX_PROJECTOR_DELAY) > 0) {
            throw new IllegalStateException(
                    property + " must be within the approved Audit freshness SLO of "
                            + MAX_PROJECTOR_DELAY
            );
        }
    }

    record ProjectorSpec(
            Class<?> schedulerType,
            String prefix,
            Duration defaultPollDelay,
            Duration defaultInitialDelay
    ) {
    }
}
