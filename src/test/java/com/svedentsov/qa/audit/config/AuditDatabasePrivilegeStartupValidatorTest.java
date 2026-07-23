package com.svedentsov.qa.audit.config;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditDatabasePrivilegeStartupValidatorTest {

    @Test
    void acceptsOnlyACompletedCompliantAssessment() {
        AuditDatabasePrivilegeStartupValidator validator = validator(
                () -> Mono.just(new AuditDatabasePrivilegeAssessment(List.of()))
        );

        assertThatCode(() -> validator.run(null)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAclMismatchUsingOnlyStableViolationKinds() {
        String sensitiveCatalogValue = "credential-like-object-name";
        AuditDatabasePrivilegeStartupValidator validator = validator(() -> Mono.just(
                new AuditDatabasePrivilegeAssessment(List.of(
                        "EFFECTIVE_EXECUTE_MISMATCH:" + sensitiveCatalogValue,
                        "DEFAULT_RUNTIME_EXECUTE_PRESENT"
                ))
        ));

        assertThatThrownBy(() -> validator.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DEFAULT_RUNTIME_EXECUTE_PRESENT")
                .hasMessageContaining("EFFECTIVE_EXECUTE_MISMATCH")
                .hasMessageNotContaining(sensitiveCatalogValue);
    }

    @Test
    void sanitizesDatabaseErrorsAndMissingAssessments() {
        String secret = "r2dbc://qa_runtime:do-not-log-this@database.example.test/audit";

        assertThatThrownBy(() -> validator(
                () -> Mono.error(new IllegalStateException(secret))
        ).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Audit database privilege startup validation could not complete")
                .hasMessageNotContaining(secret)
                .hasNoCause();

        assertThatThrownBy(() -> validator(Mono::empty).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Audit database privilege startup validation returned no assessment");
    }

    @Test
    void isProductionOnlyAndRunsBeforeOrdinaryApplicationRunners() {
        Profile profile = AuditDatabasePrivilegeStartupValidator.class.getAnnotation(Profile.class);
        Order order = AuditDatabasePrivilegeStartupValidator.class.getAnnotation(Order.class);

        assertThat(profile.value()).containsExactly("prod", "production");
        assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    private AuditDatabasePrivilegeStartupValidator validator(AuditDatabasePrivilegeProbe probe) {
        return new AuditDatabasePrivilegeStartupValidator(probe, Duration.ofSeconds(1));
    }
}
