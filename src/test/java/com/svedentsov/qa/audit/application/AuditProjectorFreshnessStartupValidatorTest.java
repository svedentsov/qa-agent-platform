package com.svedentsov.qa.audit.application;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditProjectorFreshnessStartupValidatorTest {

    @Test
    void defaultsAndSchedulerAnnotationsStayWithinTheThirtySecondContract() throws Exception {
        assertThatCode(() -> new AuditProjectorFreshnessStartupValidator(
                new MockEnvironment()
        ).afterSingletonsInstantiated()).doesNotThrowAnyException();

        for (AuditProjectorFreshnessStartupValidator.ProjectorSpec spec
                : AuditProjectorFreshnessStartupValidator.specs()) {
            assertThat(spec.defaultPollDelay())
                    .as(spec.prefix() + " poll delay")
                    .isGreaterThan(Duration.ZERO)
                    .isLessThanOrEqualTo(AuditProjectorFreshnessStartupValidator.MAX_PROJECTOR_DELAY);
            assertThat(spec.defaultInitialDelay())
                    .as(spec.prefix() + " initial delay")
                    .isGreaterThanOrEqualTo(Duration.ZERO)
                    .isLessThanOrEqualTo(AuditProjectorFreshnessStartupValidator.MAX_PROJECTOR_DELAY);

            Scheduled scheduled = spec.schedulerType().getDeclaredMethod("poll")
                    .getAnnotation(Scheduled.class);
            assertThat(defaultDuration(scheduled.fixedDelayString()))
                    .isEqualTo(spec.defaultPollDelay());
            assertThat(defaultDuration(scheduled.initialDelayString()))
                    .isEqualTo(spec.defaultInitialDelay());
        }
    }

    @Test
    void enabledProjectorCannotBeConfiguredBeyondTheApprovedSlo() {
        MockEnvironment environment = new MockEnvironment().withProperty(
                "app.audit.agent-runtime.poll-delay", "PT31S"
        );

        assertThatThrownBy(() -> new AuditProjectorFreshnessStartupValidator(
                environment
        ).afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.audit.agent-runtime.poll-delay")
                .hasMessageContaining("PT30S");
    }

    @Test
    void enabledAssistantTurnProjectorCannotEscapeTheApprovedSlo() {
        MockEnvironment environment = new MockEnvironment().withProperty(
                "app.audit.assistant-turn.initial-delay", "PT31S"
        );

        assertThatThrownBy(() -> new AuditProjectorFreshnessStartupValidator(
                environment
        ).afterSingletonsInstantiated())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.audit.assistant-turn.initial-delay")
                .hasMessageContaining("PT30S");
    }

    @Test
    void explicitlyDisabledLegacyProjectorDoesNotConstrainItsDormantSchedule() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.audit.legacy-agent-history.projector-enabled", "false")
                .withProperty("app.audit.legacy-agent-history.poll-delay", "PT5M");

        assertThatCode(() -> new AuditProjectorFreshnessStartupValidator(
                environment
        ).afterSingletonsInstantiated()).doesNotThrowAnyException();
    }

    private Duration defaultDuration(String placeholder) {
        int separator = placeholder.lastIndexOf(':');
        return Duration.parse(placeholder.substring(separator + 1, placeholder.length() - 1));
    }
}
