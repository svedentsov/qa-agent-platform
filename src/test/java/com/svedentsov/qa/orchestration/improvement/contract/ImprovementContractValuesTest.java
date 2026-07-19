package com.svedentsov.qa.orchestration.improvement.contract;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class ImprovementContractValuesTest {

    @Test
    void errorSummaryUsesStableCategoriesWithoutExceptionTextOrSecrets() {
        assertThat(ImprovementContractValues.safeErrorSummary(
                new RuntimeException("wrapper", new TimeoutException("token=top-secret"))))
                .isEqualTo("DEPENDENCY_TIMEOUT")
                .doesNotContain("top-secret", "TimeoutException");
        assertThat(ImprovementContractValues.safeErrorSummary(
                new IOException("password=hidden")))
                .isEqualTo("DEPENDENCY_IO_FAILURE")
                .doesNotContain("hidden", "IOException");
        assertThat(ImprovementContractValues.safeErrorSummary(
                new IllegalStateException("authorization=Bearer-secret")))
                .isEqualTo("INTERNAL_FAILURE")
                .doesNotContain("Bearer-secret", "IllegalStateException");
        assertThat(ImprovementContractValues.safeErrorSummary(null))
                .isEqualTo("UNKNOWN_FAILURE");
    }

    @Test
    void nestedCausesCannotLeakTheirMessageOrClassName() {
        Throwable nested = new RuntimeException(
                "outer authorization=Bearer-visible-only-to-server-logs",
                new CustomerApiKeyFailure("token=nested-production-secret"));

        assertThat(ImprovementContractValues.safeErrorSummary(nested))
                .isEqualTo("INTERNAL_FAILURE")
                .doesNotContain(
                        "nested-production-secret",
                        "visible-only-to-server-logs",
                        "CustomerApiKeyFailure",
                        "RuntimeException");

        assertThat(ImprovementContractValues.safeErrorSummary(
                new RuntimeException("wrapper", new SecurityException("password=security-secret"))))
                .isEqualTo("SECURITY_POLICY_FAILURE")
                .doesNotContain("security-secret", "SecurityException");
    }

    private static final class CustomerApiKeyFailure extends RuntimeException {
        private CustomerApiKeyFailure(String message) {
            super(message);
        }
    }
}
