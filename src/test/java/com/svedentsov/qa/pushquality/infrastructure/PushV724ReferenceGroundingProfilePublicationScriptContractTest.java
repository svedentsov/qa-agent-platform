package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushV724ReferenceGroundingProfilePublicationScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Publish-V724ReferenceGroundingProfile.ps1"
    );

    @Test
    void clonesTheExactV28ProfileAndPinsOnlyTheEightProductionSuccessors()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$SourceProfileId = "
                + "'f4ac41ed-1ece-476b-8388-eb2ac84d4ba3'")
            .contains("[int]$SourceVersion = 28")
            .contains("$ExpectedBindingCount = 95")
            .contains("$ExpectedFormulaWeightCount = 93")
            .contains("$ExpectedChangedBindingCount = 8")
            .contains("$ExpectedChangedFormulaWeightCount = 6")
            .contains("$ExpectedChangedVersionFieldCount = 14")
            .contains("changes more than the exact allowed version fields")
            .contains("The target profile is not the exact active evaluator set.");

        assertSpecification(script, "INSIGHT_RUSSIAN_COLLOCATION", 10, 11, true);
        assertSpecification(script, "INSIGHT_RUSSIAN_GOVERNMENT", 10, 11, true);
        assertSpecification(script, "TOV_HEALTH_CLAIM_GROUNDING", 1, 2, true);
        assertSpecification(script, "TOV_INSIGHT_UTILIZATION", 8, 9, false);
        assertSpecification(script, "TOV_PERSONALIZATION_CONFIDENCE", 13, 14, true);
        assertSpecification(script, "TOV_PRODUCT_PROPERTY_GROUNDING", 1, 2, true);
        assertSpecification(script, "TOV_PRODUCT_SCENARIO_FIT", 7, 8, false);
        assertSpecification(script, "TOV_SENSITIVE_INFERENCE_DISCLOSURE", 12, 13, true);
    }

    @Test
    void updatesSixScoredSuccessorsAndKeepsTwoOwnersFormulaExcluded()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("The production successor must change exactly fourteen version fields.")
            .contains("$code must remain excluded from the numeric formula")
            .contains("Formula version is not exact for")
            .contains("Target binding $code is not at production.");

        assertThat(occurrences(script, "FormulaWeightExpected = $true")).isEqualTo(6);
        assertThat(occurrences(script, "FormulaWeightExpected = $false")).isEqualTo(2);
    }

    @Test
    void isOfflineByDefaultAndUsesIdempotentAuthenticatedPublication()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[switch]$ValidateRemote")
            .contains("[switch]$Publish")
            .contains("mode = 'VALIDATION_ONLY'")
            .contains("networkAccess = $false")
            .contains("mutationPerformed = $false")
            .contains("Idempotency-Key")
            .contains("TARGET_ALREADY_PUBLISHED")
            .contains("make-default")
            .contains("$defaultSelectionPerformed = $false")
            .contains("-not [bool]$existing.version.defaultProfile")
            .contains("evidenceVersion = 'push-v722-v724-profile-publication-v2'")
            .contains("profile-v724-successor-publication.json")
            .contains("[IO.File]::ReadAllText((Resolve-Path $PasswordFile))")
            .contains("$password = $null")
            .contains("Remove-Item -LiteralPath $cookieJar")
            .doesNotContain("docker exec")
            .doesNotContain("Password = '");
    }

    private static void assertSpecification(
        String script,
        String evaluatorCode,
        int sourceVersion,
        int productionVersion,
        boolean formulaWeightExpected
    ) {
        assertThat(script).containsPattern(
            "(?s)EvaluatorCode = '" + evaluatorCode + "'\\s+"
                + "SourceVersion = " + sourceVersion + "\\s+"
                + "ProductionVersion = " + productionVersion + "\\s+"
                + "FormulaWeightExpected = \\$" + formulaWeightExpected
        );
    }

    private static int occurrences(String value, String needle) {
        return (value.length() - value.replace(needle, "").length())
            / needle.length();
    }
}
