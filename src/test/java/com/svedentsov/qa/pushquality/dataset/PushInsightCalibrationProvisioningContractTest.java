package com.svedentsov.qa.pushquality.dataset;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushInsightCalibrationProvisioningContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Provision-PushInsightCalibration.ps1"
    );

    @Test
    void isValidationOnlyByDefaultAndKeepsSecretsOutOfEvidence() throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[switch]$Execute")
            .contains("mode = 'VALIDATION_ONLY'")
            .contains("mutationRequired = '-Execute'")
            .contains("[IO.File]::ReadAllText((Resolve-Path $PasswordFile))")
            .contains("$password = $null")
            .contains("Remove-Item -LiteralPath $cookieJar")
            .doesNotContain("make-default")
            .doesNotContain("password = [string]")
            .doesNotContain("cookie =")
            .doesNotContain("rawIdentity");
    }

    @Test
    void provisionsTheFrozenAdjudicatedCorpusAndThreePinnedRuns() throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[ValidateRange(1, 10)]")
            .contains("$Object -is [Collections.IDictionary]")
            .contains("$calibrationBundleVersion = 'insight-p0-v7'")
            .contains("TOV_PERSONALIZATION_GROUNDING = 'a6290001-0000-4000-8000-000000000001'")
            .contains("TOV_PERSONALIZATION_CONFIDENCE = 'a6290002-0000-4000-8000-000000000002'")
            .contains("TOV_SENSITIVE_INFERENCE_DISCLOSURE = 'a6290003-0000-4000-8000-000000000003'")
            .contains("exactly 10 PASS, 10 VIOLATION and 10 BOUNDARY")
            .contains("labelStatus = 'ADJUDICATED'")
            .contains("purpose = 'CALIBRATION'")
            .contains("datasetRevisionId = $datasetRevisionId")
            .contains("profilePublicationId = $profilePublicationId")
            .contains("evaluatorVersions = @()")
            .contains("$planDigests.Count -ne 1")
            .contains("allCompleted");
    }

    @Test
    void reusesStableProfileDatasetItemsAndRevisionWithoutChangingDefault()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("PIV P0 calibration -")
            .contains("PIV P0 corpus -")
            .contains("Assert-ExistingItem")
            .contains("push-evaluation-profile-families?limit=200&offset=0")
            .contains("$profileOption.latestProfileId")
            .contains("$matchingRevisions")
            .contains("$matchingProfiles")
            .contains("defaultProfile = $false")
            .contains("If-Match")
            .contains("Idempotency-Key");
    }
}
