package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public record RuntimeAdmissionLease(
        UUID workId,
        RuntimeWorkClass workClass,
        Optional<SessionTurnLease> sessionLease,
        CapacityPermit capacityPermit
) {
    public RuntimeAdmissionLease {
        workId = Objects.requireNonNull(workId, "workId");
        workClass = Objects.requireNonNull(workClass, "workClass");
        sessionLease = sessionLease == null ? Optional.empty() : sessionLease;
        capacityPermit = Objects.requireNonNull(capacityPermit, "capacityPermit");
        if (!workId.equals(capacityPermit.fence().workId())) {
            throw new IllegalArgumentException("capacity permit belongs to another work item");
        }
        if (capacityPermit.workClass() != workClass) {
            throw new IllegalArgumentException("capacity permit work class mismatch");
        }
        if (sessionLease.isPresent()) {
            SessionTurnLease lease = sessionLease.orElseThrow();
            if (workClass != RuntimeWorkClass.INTERACTIVE) {
                throw new IllegalArgumentException("non-interactive work cannot hold a session lease");
            }
            if (!workId.equals(lease.fence().workId()) || lease.workClass() != workClass) {
                throw new IllegalArgumentException("session lease does not match admission");
            }
            if (!capacityPermit.fence().ownerId().equals(lease.fence().ownerId())) {
                throw new IllegalArgumentException("session and capacity owners do not match");
            }
        }
    }
}
