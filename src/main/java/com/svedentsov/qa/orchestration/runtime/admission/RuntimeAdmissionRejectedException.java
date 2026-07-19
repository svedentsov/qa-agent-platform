package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;

/** Low-cardinality execution rejection; it intentionally carries no session or scope key. */
public final class RuntimeAdmissionRejectedException extends RuntimeException {

    private final RuntimeWorkClass workClass;
    private final RuntimeAdmissionRejectionReason reason;

    public RuntimeAdmissionRejectedException(
            RuntimeWorkClass workClass,
            RuntimeAdmissionRejectionReason reason
    ) {
        super("Runtime admission rejected: " + Objects.requireNonNull(reason, "reason").name());
        this.workClass = Objects.requireNonNull(workClass, "workClass");
        this.reason = reason;
    }

    public RuntimeWorkClass workClass() {
        return workClass;
    }

    public RuntimeAdmissionRejectionReason reason() {
        return reason;
    }
}
