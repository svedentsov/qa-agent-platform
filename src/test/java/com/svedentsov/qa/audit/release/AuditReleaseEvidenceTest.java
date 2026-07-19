package com.svedentsov.qa.audit.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

/** External evidence gate. The repository template intentionally cannot pass this test. */
@EnabledIfSystemProperty(named = "audit.release.evidence.enabled", matches = "true")
class AuditReleaseEvidenceTest {

    @Test
    void requiresCompleteOwnerApprovedReleaseEvidenceAndObservation() {
        Path evidencePath = Path.of(requiredProperty("audit.release.evidence.path")).toAbsolutePath().normalize();
        String expectedCommit = requiredBinding(
                "audit.release.expected.commit", "AUDIT_RELEASE_COMMIT_ID");
        String expectedBuildId = requiredBinding(
                "audit.release.expected.build-id", "AUDIT_RELEASE_BUILD_ID");

        AuditReleaseEvidenceValidator.ValidationSummary summary =
                new AuditReleaseEvidenceValidator(Clock.systemUTC()).validate(
                        evidencePath,
                        new AuditReleaseEvidenceValidator.ExpectedBindings(expectedCommit, expectedBuildId)
                );

        assertThat(summary.artifactCount()).isPositive();
        assertThat(summary.flywayHead()).isEqualTo(AuditReleaseEvidenceValidator.CURRENT_FLYWAY_HEAD);
        assertThat(summary.catalogSha256()).isEqualTo(AuditReleaseEvidenceValidator.currentCatalogSha256());
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name, "").trim();
        if (value.isEmpty()) {
            throw new IllegalStateException(name + " is required");
        }
        return value;
    }

    private static String requiredBinding(String property, String environmentVariable) {
        String propertyValue = System.getProperty(property, "").trim();
        if (!propertyValue.isEmpty()) {
            return propertyValue;
        }
        String environmentValue = System.getenv().getOrDefault(environmentVariable, "").trim();
        if (!environmentValue.isEmpty()) {
            return environmentValue;
        }
        throw new IllegalStateException(property + " or " + environmentVariable
                + " is required and must be supplied independently from the evidence manifest");
    }
}
