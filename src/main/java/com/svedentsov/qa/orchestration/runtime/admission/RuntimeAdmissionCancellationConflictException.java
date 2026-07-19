package com.svedentsov.qa.orchestration.runtime.admission;

import org.springframework.dao.OptimisticLockingFailureException;

/** A different replica already persisted a different immutable cancellation reason. */
final class RuntimeAdmissionCancellationConflictException extends OptimisticLockingFailureException {

    RuntimeAdmissionCancellationConflictException() {
        super("Runtime admission cancellation was already requested with a different reason");
    }
}
