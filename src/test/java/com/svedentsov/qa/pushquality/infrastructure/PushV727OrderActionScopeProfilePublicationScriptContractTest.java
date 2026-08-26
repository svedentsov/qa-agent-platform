package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushV727OrderActionScopeProfilePublicationScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Publish-V727OrderActionScopeProfile.ps1"
    );

    @Test
    void clonesExactV30AndChangesOnlyOneExcludedBindingUuid()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$SourceProfileId = "
                + "'5bfba202-d2d8-445e-84b1-ba4c1d47a644'")
            .contains("[int]$SourceVersion = 30")
            .contains("$ExpectedBindingCount = 95")
            .contains("$ExpectedFormulaWeightCount = 93")
            .contains("$ExpectedTargetVersion = 31")
            .contains("$ExpectedChangedBindingCount = 1")
            .contains("$ExpectedChangedFormulaWeightCount = 0")
            .contains("$ExpectedChangedVersionFieldCount = 1")
            .contains("EvaluatorCode = 'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("SourceVersion = 9")
            .contains("ProductionVersion = 10")
            .contains("FormulaWeightExpected = $false")
            .contains("$code must remain excluded from the numeric formula")
            .contains("must change exactly one version field")
            .doesNotContain("TOV_PRODUCT_PROPERTY_GROUNDING")
            .doesNotContain("FormulaWeightExpected = $true");
    }

    @Test
    void acceptsOnlyExactV31AndFailsClosedOnV32OrUnexpectedPublication()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$ExpectedTargetVersion -ne $SourceVersion + 1")
            .contains("[int]$_.version -gt $ExpectedTargetVersion")
            .contains("Profile family already contains forbidden v32+ successors")
            .contains("[int]$_.version -eq $ExpectedTargetVersion")
            .contains("The v31 slot exists but is not a published exact target")
            .contains("Published v31 exists but is not the exact V727 target")
            .contains("$targetVersion -ne $ExpectedTargetVersion")
            .contains("Publication must create or reuse exactly profile v31")
            .contains("[int]$stored.version.version -ne $ExpectedTargetVersion")
            .contains("$postCheck = Find-ExistingTargetVersion $target.Form")
            .contains("Post-publication exact v31 verification failed");
    }

    @Test
    void isFailClosedAuthenticatedApiOnlyWithValidationAndEvidence()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[switch]$ValidateRemote")
            .contains("[switch]$Publish")
            .contains("mode = 'VALIDATION_ONLY'")
            .contains("networkAccess = $false")
            .contains("mutationPerformed = $false")
            .contains("The target profile changes more than the exact allowed version fields")
            .contains("The target profile is not the exact active evaluator set")
            .contains("TARGET_ALREADY_PUBLISHED")
            .contains("Idempotency-Key")
            .contains("make-default")
            .contains("evidenceVersion = 'push-v727-order-action-scope-profile-publication-v1'")
            .contains("profile-v727-order-action-scope-publication.json")
            .contains("[IO.File]::ReadAllText((Resolve-Path $PasswordFile))")
            .contains("$password = $null")
            .contains("Remove-Item -LiteralPath $cookieJar")
            .doesNotContain("docker exec")
            .doesNotContain("Password = '");
    }
}
