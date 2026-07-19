package com.svedentsov.qa.audit.config;

import java.util.List;

/** Read-only result of the production database function privilege probe. */
public record AuditDatabasePrivilegeAssessment(List<String> violations) {

    public AuditDatabasePrivilegeAssessment {
        violations = violations == null ? List.of() : List.copyOf(violations);
    }

    public boolean compliant() {
        return violations.isEmpty();
    }
}
