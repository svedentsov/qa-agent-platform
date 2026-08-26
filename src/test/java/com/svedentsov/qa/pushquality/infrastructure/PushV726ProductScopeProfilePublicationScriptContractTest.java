package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushV726ProductScopeProfilePublicationScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Publish-V726ProductScopeProfile.ps1"
    );

    @Test
    void clonesExactV29AndChangesOnlyTwoBindingsAndOneFormulaUuid()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$SourceProfileId = "
                + "'190a9b7c-6a4e-4d1e-8057-438b55513e52'")
            .contains("[int]$SourceVersion = 29")
            .contains("$ExpectedBindingCount = 95")
            .contains("$ExpectedFormulaWeightCount = 93")
            .contains("$ExpectedChangedBindingCount = 2")
            .contains("$ExpectedChangedFormulaWeightCount = 1")
            .contains("$ExpectedChangedVersionFieldCount = 3")
            .contains("changes more than the exact allowed version fields")
            .contains("The target profile is not the exact active evaluator set.")
            .contains("The production successor must change exactly three version fields.");

        assertSpecification(
            script,
            "TOV_PRODUCT_PROPERTY_GROUNDING",
            2,
            3,
            true
        );
        assertSpecification(
            script,
            "TOV_PRODUCT_SCENARIO_FIT",
            8,
            9,
            false
        );
        assertThat(occurrences(script, "FormulaWeightExpected = $true"))
            .isEqualTo(1);
        assertThat(occurrences(script, "FormulaWeightExpected = $false"))
            .isEqualTo(1);
    }

    @Test
    void preservesFormulaMembershipAndUsesAuthenticatedApiOnlyPublication()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$code must remain excluded from the numeric formula")
            .contains("Formula version is not exact for")
            .contains("Target binding $code is not at production.")
            .contains("[switch]$ValidateRemote")
            .contains("[switch]$Publish")
            .contains("mode = 'VALIDATION_ONLY'")
            .contains("networkAccess = $false")
            .contains("mutationPerformed = $false")
            .contains("Idempotency-Key")
            .contains("TARGET_ALREADY_PUBLISHED")
            .contains("make-default")
            .contains("evidenceVersion = 'push-v726-product-scope-profile-publication-v1'")
            .contains("profile-v726-product-scope-publication.json")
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
