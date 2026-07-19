package com.svedentsov.qa.orchestration.runtime.admission;

import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Explicit allow-list for bounded controls that remain available while capacity is saturated.
 * APPROVE and RESUME only accept the control command; resumed execution re-enters as INTERACTIVE.
 */
@Component
class RuntimeAdmissionPolicy {

    public Decision evaluate(RuntimeWorkClass workClass) {
        RuntimeWorkClass value = Objects.requireNonNull(workClass, "workClass");
        return switch (value) {
            case STATUS -> Decision.bypass(value, BypassReason.STATUS_CONTROL);
            case CANCEL -> Decision.bypass(value, BypassReason.CANCEL_CONTROL);
            case INTERRUPT -> Decision.bypass(value, BypassReason.INTERRUPT_CONTROL);
            case HEALTH -> Decision.bypass(value, BypassReason.HEALTH_PROBE);
            case BOUNDED_DIAGNOSTIC -> Decision.bypass(value, BypassReason.BOUNDED_DIAGNOSTIC);
            case APPROVE -> Decision.bypass(value, BypassReason.APPROVAL_CONTROL);
            case RESUME -> Decision.bypass(value, BypassReason.RESUME_CONTROL);
            case STEER -> Decision.bypass(value, BypassReason.STEER_CONTROL);
            case INTERACTIVE -> Decision.admit(value, true);
            case CHILD, BACKGROUND, MAINTENANCE, SYSTEM -> Decision.admit(value, false);
        };
    }

    enum Mode {
        REQUIRE_LEASES,
        BYPASS
    }

    enum BypassReason {
        NONE,
        STATUS_CONTROL,
        CANCEL_CONTROL,
        INTERRUPT_CONTROL,
        HEALTH_PROBE,
        BOUNDED_DIAGNOSTIC,
        APPROVAL_CONTROL,
        RESUME_CONTROL,
        STEER_CONTROL
    }

    record Decision(
            RuntimeWorkClass workClass,
            Mode mode,
            boolean requiresSessionLease,
            BypassReason bypassReason
    ) {

        public Decision {
            workClass = Objects.requireNonNull(workClass, "workClass");
            mode = Objects.requireNonNull(mode, "mode");
            bypassReason = Objects.requireNonNull(bypassReason, "bypassReason");
            if (mode == Mode.BYPASS && bypassReason == BypassReason.NONE) {
                throw new IllegalArgumentException("Bypass decision requires an explicit reason");
            }
            if (mode == Mode.REQUIRE_LEASES && bypassReason != BypassReason.NONE) {
                throw new IllegalArgumentException("Admitted execution cannot carry a bypass reason");
            }
            if (mode == Mode.BYPASS && requiresSessionLease) {
                throw new IllegalArgumentException("Bypass decision cannot require a session lease");
            }
            boolean admittedClass = switch (workClass) {
                case INTERACTIVE, CHILD, BACKGROUND, MAINTENANCE, SYSTEM -> true;
                case STATUS, CANCEL, INTERRUPT, HEALTH, BOUNDED_DIAGNOSTIC, APPROVE, RESUME, STEER -> false;
            };
            if ((mode == Mode.REQUIRE_LEASES) != admittedClass) {
                throw new IllegalArgumentException("Work class and admission mode do not match");
            }
            if (requiresSessionLease != (workClass == RuntimeWorkClass.INTERACTIVE)) {
                throw new IllegalArgumentException("Only interactive execution holds an ordinary session lease");
            }
        }

        static Decision admit(RuntimeWorkClass workClass, boolean requiresSessionLease) {
            return new Decision(workClass, Mode.REQUIRE_LEASES, requiresSessionLease, BypassReason.NONE);
        }

        static Decision bypass(RuntimeWorkClass workClass, BypassReason reason) {
            return new Decision(workClass, Mode.BYPASS, false, reason);
        }

        public boolean bypassesAdmission() {
            return mode == Mode.BYPASS;
        }
    }
}
