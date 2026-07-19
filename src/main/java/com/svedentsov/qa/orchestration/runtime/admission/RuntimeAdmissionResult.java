package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;

sealed interface RuntimeAdmissionResult
        permits RuntimeAdmissionResult.Granted, RuntimeAdmissionResult.Bypassed, RuntimeAdmissionResult.Rejected {

    record Granted(RuntimeAdmissionLease lease) implements RuntimeAdmissionResult {
        public Granted {
            lease = Objects.requireNonNull(lease, "lease");
        }
    }

    record Bypassed(
            RuntimeWorkClass workClass,
            RuntimeAdmissionPolicy.BypassReason reason
    ) implements RuntimeAdmissionResult {
        public Bypassed {
            workClass = Objects.requireNonNull(workClass, "workClass");
            reason = Objects.requireNonNull(reason, "reason");
            if (reason == RuntimeAdmissionPolicy.BypassReason.NONE) {
                throw new IllegalArgumentException("Bypass result requires an explicit reason");
            }
        }
    }

    record Rejected(
            RuntimeWorkClass workClass,
            RuntimeAdmissionRejectionReason reason
    ) implements RuntimeAdmissionResult {
        public Rejected {
            workClass = Objects.requireNonNull(workClass, "workClass");
            reason = Objects.requireNonNull(reason, "reason");
        }
    }
}
