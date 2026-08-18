package com.svedentsov.qa.audit.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Production-only, read-only fail-closed gate for the chained SECURITY DEFINER ACL matrix.
 * ApplicationRunner executes after Flyway and before ordinary runners because of its order.
 */
@Component
@Profile({"prod", "production"})
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class AuditDatabasePrivilegeStartupValidator implements ApplicationRunner {

    private final AuditDatabasePrivilegeProbe probe;
    private final Duration timeout;

    public AuditDatabasePrivilegeStartupValidator(
            AuditDatabasePrivilegeProbe probe,
            @Value("${app.audit.database-privileges.startup-validation-timeout:PT10S}")
            Duration timeout
    ) {
        this.probe = probe;
        this.timeout = timeout;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        AuditDatabasePrivilegeAssessment assessment;
        try {
            assessment = probe.assess().block(timeout);
        } catch (RuntimeException failure) {
            // Do not propagate driver messages: they can contain connection coordinates.
            throw new IllegalStateException(
                    "Audit database privilege startup validation could not complete"
            );
        }
        if (assessment == null) {
            throw new IllegalStateException(
                    "Audit database privilege startup validation returned no assessment"
            );
        }
        if (!assessment.compliant()) {
            throw new IllegalStateException(
                    "Unsafe Audit database function privileges: "
                            + String.join(",", safeViolationKinds(assessment.violations()))
            );
        }
    }

    private List<String> safeViolationKinds(List<String> violations) {
        return violations.stream()
                .map(violation -> {
                    int separator = violation.indexOf(':');
                    String kind = separator < 0 ? violation : violation.substring(0, separator);
                    return kind.matches("[A-Z0-9_]{1,80}") ? kind : "UNCLASSIFIED_ACL_VIOLATION";
                })
                .distinct()
                .sorted()
                .toList();
    }
}
