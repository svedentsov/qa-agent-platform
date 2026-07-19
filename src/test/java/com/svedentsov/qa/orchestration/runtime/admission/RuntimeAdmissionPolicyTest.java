package com.svedentsov.qa.orchestration.runtime.admission;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimeAdmissionPolicyTest {

    private final RuntimeAdmissionPolicy policy = new RuntimeAdmissionPolicy();

    @Test
    void onlyOrdinaryInteractiveExecutionRequiresSessionLease() {
        RuntimeAdmissionPolicy.Decision interactive = policy.evaluate(RuntimeWorkClass.INTERACTIVE);

        assertThat(interactive.mode()).isEqualTo(RuntimeAdmissionPolicy.Mode.REQUIRE_LEASES);
        assertThat(interactive.requiresSessionLease()).isTrue();

        for (RuntimeWorkClass workClass : EnumSet.of(
                RuntimeWorkClass.CHILD,
                RuntimeWorkClass.BACKGROUND,
                RuntimeWorkClass.MAINTENANCE,
                RuntimeWorkClass.SYSTEM)) {
            RuntimeAdmissionPolicy.Decision decision = policy.evaluate(workClass);
            assertThat(decision.mode()).isEqualTo(RuntimeAdmissionPolicy.Mode.REQUIRE_LEASES);
            assertThat(decision.requiresSessionLease()).isFalse();
        }
    }

    @Test
    void onlyExplicitBoundedControlCommandsBypassAdmission() {
        for (RuntimeWorkClass workClass : EnumSet.of(
                RuntimeWorkClass.STATUS,
                RuntimeWorkClass.CANCEL,
                RuntimeWorkClass.INTERRUPT,
                RuntimeWorkClass.HEALTH,
                RuntimeWorkClass.BOUNDED_DIAGNOSTIC,
                RuntimeWorkClass.APPROVE,
                RuntimeWorkClass.RESUME,
                RuntimeWorkClass.STEER)) {
            RuntimeAdmissionPolicy.Decision decision = policy.evaluate(workClass);
            assertThat(decision.bypassesAdmission()).isTrue();
            assertThat(decision.requiresSessionLease()).isFalse();
            assertThat(decision.bypassReason()).isNotEqualTo(RuntimeAdmissionPolicy.BypassReason.NONE);
        }
    }

    @Test
    void cancellationRequestUsesTheStandardCancellationSignal() {
        assertThat(new RuntimeAdmissionCancellationRequestedException())
                .isInstanceOf(CancellationException.class)
                .hasMessage("Runtime admission cancellation was requested");
    }
}
