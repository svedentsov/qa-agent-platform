package com.svedentsov.qa.orchestration.runtime.admission;

/** Low-cardinality execution classes used by durable admission policy and capacity buckets. */
public enum RuntimeWorkClass {
    INTERACTIVE,
    CHILD,
    BACKGROUND,
    MAINTENANCE,
    SYSTEM,

    STATUS,
    CANCEL,
    INTERRUPT,
    HEALTH,
    BOUNDED_DIAGNOSTIC,
    APPROVE,
    RESUME,
    STEER
}
