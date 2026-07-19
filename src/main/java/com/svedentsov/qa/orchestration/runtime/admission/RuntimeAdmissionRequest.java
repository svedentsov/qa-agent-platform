package com.svedentsov.qa.orchestration.runtime.admission;

import java.util.Objects;
import java.util.UUID;

/** Trusted admission coordinates. Tenant is preferred; principal is the required fallback. */
public record RuntimeAdmissionRequest(
        UUID workId,
        UUID sessionId,
        String tenantId,
        String principalId,
        RuntimeWorkClass workClass,
        String ownerId
) {
    public RuntimeAdmissionRequest {
        tenantId = normalize(tenantId);
        principalId = normalize(principalId);
        workClass = Objects.requireNonNull(workClass, "workClass");
        ownerId = normalize(ownerId);
    }

    RuntimeCapacityScope capacityScope() {
        if (tenantId != null) {
            return new RuntimeCapacityScope(RuntimeCapacityScope.Type.TENANT, tenantId);
        }
        if (principalId != null) {
            return new RuntimeCapacityScope(RuntimeCapacityScope.Type.PRINCIPAL, principalId);
        }
        return null;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
