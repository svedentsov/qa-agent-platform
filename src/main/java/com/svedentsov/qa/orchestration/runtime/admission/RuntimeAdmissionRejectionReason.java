package com.svedentsov.qa.orchestration.runtime.admission;

public enum RuntimeAdmissionRejectionReason {
    INVALID_REQUEST,
    MISSING_IDENTITY_SCOPE,
    SESSION_BUSY,
    GLOBAL_CAPACITY_EXCEEDED,
    TENANT_CAPACITY_EXCEEDED,
    PRINCIPAL_CAPACITY_EXCEEDED,
    WORK_ALREADY_ACTIVE,
    CAPACITY_POLICY_MISMATCH
}
