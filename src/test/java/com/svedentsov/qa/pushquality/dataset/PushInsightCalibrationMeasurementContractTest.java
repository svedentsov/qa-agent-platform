package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushInsightCalibrationMeasurementContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Measure-PushInsightCalibration.ps1"
    );

    @Test
    void pinsThreeIdenticalRunsAndEveryMvpGate() throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("At least three distinct test-run IDs are required")
            .contains("datasetRevisionId")
            .contains("profilePublicationId")
            .contains("executionPlanDigest")
            .contains("exactRerunAgreement")
            .contains("violationF1")
            .contains("scoreMeanAbsoluteError")
            .contains("providerFailureRate")
            .contains("falseViolationOnPassCount")
            .contains("identityLeakageCount")
            .contains("apiNetworkPrivacy")
            .contains("releaseEvidenceComplete")
            .contains("$agreement -ge 0.95")
            .contains("$f1 -ge 0.90")
            .contains("$mae -le 0.10")
            .contains("$failureRate -lt 0.01")
            .contains("$falseViolationOnPass -eq 0");
    }

    @Test
    void measurementIsReadOnlyAndDoesNotClaimMissingBrowserEvidence() throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .doesNotContain("DELETE FROM")
            .doesNotContain("UPDATE ")
            .doesNotContain("INSERT INTO")
            .doesNotContain("Invoke-WebRequest")
            .contains("evidenceProvided")
            .contains("evidenceAccepted")
            .contains("if (-not $report.releaseEvidenceComplete) { exit 3 }");
    }
}
