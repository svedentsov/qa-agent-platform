package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushCurrentEvaluatorProfilePublicationScriptContractTest {

    private static final Path SCRIPT = Path.of(
        "scripts/push-quality/Publish-CurrentEvaluatorProfile.ps1"
    );

    @Test
    void replacesTheArchivedHealthOwnerWithTheExactV720ProductionSet()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("$ExpectedProductionEvaluatorCount = 95")
            .contains("$ExpectedSourceBindingCount = 94")
            .contains("$ExpectedCurrentBindingCount = 95")
            .contains("RESTORED_REQUIRED_REFERENCE_ENTRIES")
            .contains("$ExpectedExactReferenceOwnerCount = 15")
            .contains("$ExpectedExactReferenceMappingCount = 20")
            .contains("$ExpectedExactReferenceEntryCount = 31")
            .contains("Assert-ManifestReferenceSelections")
            .contains("Profile exact reference authority is incomplete")
            .contains("Get-PublishedReferenceEntryIds")
            .contains("Set-ManifestExactReferenceEntries")
            .contains("Pinned project dictionary $cacheKey is not the requested published version.")
            .contains("exact entries are absent from pinned dictionary")
            .contains("exact entries for $referenceType do not match the manifest")
            .contains("-ValidateOnly $reusingDraft")
            .contains("-ValidateOnly $true")
            .contains("referenceBindingAdjustments = $referenceAdjustments.ToArray()")
            .contains("$ArchivedHealthEvaluatorCode = 'TOV_HEALTH_FACT_GROUNDING'")
            .contains("EvaluatorCode = 'TOV_PRODUCT_PROPERTY_GROUNDING'")
            .contains("ReferenceType = 'PRODUCT_CATALOG'")
            .contains("EvaluatorCode = 'TOV_HEALTH_CLAIM_GROUNDING'")
            .contains("ReferenceType = 'LEGAL_REFERENCE'")
            .contains("New-HealthReplacementBinding")
            .contains("change = 'REMOVED_ARCHIVED_OWNER'")
            .contains("change = 'ADDED_SPLIT_OWNER'")
            .contains("Current profile must contain $expectedFormulaWeightCount weights")
            .contains("Target profile bindings are not the exact active production evaluator set.")
            .contains("Target binding does not pin the production version for $code.");
    }

    @Test
    void keepsTheNumericFormulaExactAndAuditsTheMinimalIntegerRebalance()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("'TOV_INSIGHT_UTILIZATION'")
            .contains("'TOV_PRODUCT_SCENARIO_FIT'")
            .contains("$expectedFromSource")
            .contains("$WeightRebalanceDonorCode = 'INSIGHT_TITLE_DESCRIPTION_ALIGNMENT'")
            .contains("MINIMAL_INTEGER_REBALANCE_AFTER_HEALTH_SPLIT")
            .contains("Formula weights for group $groupId sum to $groupTotal instead of 100.")
            .contains("Target formula owners are not the exact scored production set.")
            .contains("Get-FormulaSignature $stored.form")
            .contains("formulaWeightAdjustments = $weightAdjustments.ToArray()")
            .doesNotContain("bindingCount = 94")
            .doesNotContain("formulaWeightCount = 92");
    }

    @Test
    void remainsValidationOnlyByDefaultAndDoesNotPersistSecrets()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("[switch]$Publish")
            .contains("mode = 'VALIDATION_ONLY'")
            .contains("[switch]$ReferencePreflight")
            .contains("mode = 'REFERENCE_PREFLIGHT'")
            .contains("exactManifestOwners = $exactManifestCodes.Count")
            .contains("exactManifestMappings = $exactManifestMappingCount")
            .contains("exactManifestEntryIds = $exactManifestEntryCount")
            .contains("restoredSelectorSets = $preflightAdjustments.Count")
            .contains("validatedPinnedDictionaryVersions")
            .contains("Source profile omits manifest exact owners")
            .contains("[IO.File]::ReadAllText((Resolve-Path $PasswordFile))")
            .contains("$password = $null")
            .contains("Remove-Item -LiteralPath $cookieJar")
            .doesNotContain("password = [string]")
            .doesNotContain("cookie =");
    }

    @Test
    void keepsTheHumanDescriptionBoundedInsteadOfUsingItAsAReleaseLedger()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script)
            .contains("A profile version already provides the immutable publication ledger.")
            .contains("$baseDescription")
            .contains("'\\s*Актуализированы production-версии проверок \\([^)]*\\)\\.'")
            .contains("Target profile description exceeds the API boundary.")
            .doesNotContain(
                "[string]$form.description +\n" +
                    "            \" Актуализированы production-версии проверок ($ReleaseKey).\""
            );
    }

    @Test
    void verifiesExactStoredFormBeforeChangingTheDefaultProfile()
        throws Exception {
        String script = Files.readString(SCRIPT);

        assertThat(script.indexOf("$stored = (Invoke-Api -Method GET"))
            .isPositive()
            .isLessThan(script.indexOf("$default = Invoke-Api -Method POST"));
        assertThat(script.indexOf("-ValidateOnly $true"))
            .isLessThan(script.indexOf("$default = Invoke-Api -Method POST"));
        assertThat(script)
            .contains("Published profile verification failed.")
            .contains("Published profile binding verification failed.")
            .contains("Production evaluator heads changed before profile publication.")
            .contains("Production evaluator heads changed before default selection.")
            .contains("Source profile v$SourceVersion is no longer the published default.")
            .contains("Published profile identity or initial default state is invalid.")
            .contains("Stored non-default profile identity is invalid.")
            .contains("Stored form fingerprint does not match the validated draft.")
            .contains("$validatedFormFingerprint")
            .contains("Final default profile verification failed.")
            .contains("Get-BindingSignature")
            .contains("Get-ProductionVersionSignature")
            .contains("$expectedTargetVersion = $SourceVersion + 1")
            .contains("sourceDefaultBeforePublication")
            .contains("sourceDefaultAfterPublication")
            .contains("targetDefaultAfterPublication")
            .contains("Published profile was not made default.");
    }
}
