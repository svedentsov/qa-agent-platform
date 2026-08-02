package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.FINGERPRINT_VERSION;

/** Canonical exact-key owner for editable profile prompt calibration. */
@Component
public final class PushProfileCalibrationFingerprintFactory {

    public PromptBinding binding(ProfilePromptSnapshot snapshot) {
        ProfilePromptSnapshot required = Objects.requireNonNull(
                snapshot,
                "snapshot"
        );
        return new PromptBinding(
                SemanticTaskType.valueOf(required.checkType().taskType()),
                required.source(),
                required.promptVersionId(),
                required.promptVersion(),
                required.builtInVersion(),
                required.promptDigest(),
                required.protection()
        );
    }

    public String taskFingerprint(
            PromptBinding prompt,
            String modelRuntimeFingerprint,
            String locale
    ) {
        PromptBinding required = Objects.requireNonNull(prompt, "prompt");
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("taskType", required.taskType().name());
        value.put("promptDigest", required.promptDigest());
        value.put(
                "safetyEnvelopeVersion",
                required.protection().safetyEnvelopeVersion()
        );
        value.put("rubricVersion", required.protection().rubricVersion());
        value.put("rubricDigest", required.protection().rubricDigest());
        value.put(
                "outputSchemaVersion",
                required.protection().outputSchemaVersion()
        );
        value.put(
                "outputSchemaDigest",
                required.protection().outputSchemaDigest()
        );
        value.put(
                "modelBindingVersion",
                required.protection().modelBindingVersion()
        );
        value.put("modelRuntimeFingerprint", modelRuntimeFingerprint);
        value.put("locale", locale);
        value.put(
                "outputValidatorVersion",
                PushSemanticOutputValidator.fingerprintVersion(
                        required.taskType()
                )
        );
        value.put(
                "groundingValidatorVersion",
                PushEvidenceGroundingValidator.VERSION
        );
        if (required.taskType() == SemanticTaskType.CLAIM_EXTRACT) {
            value.put(
                    "claimEvidenceScannerVersion",
                    PushSemanticDeterministicClaimEvidenceScanner.VERSION
            );
            value.put(
                    "claimEvidenceProjectorVersion",
                    PushSemanticDeterministicClaimEvidenceProjector.VERSION
            );
        }
        if (required.taskType()
                == SemanticTaskType.LANGUAGE_RELATION_EVALUATE) {
            value.put(
                    "languageEvidenceProjectorVersion",
                    PushSemanticDeterministicLanguageEvidenceProjector.VERSION
            );
        }
        if (required.taskType() == SemanticTaskType.FINDING_VERIFY) {
            value.put(
                    "verificationProjectorVersion",
                    PushSemanticDeterministicVerificationProjector.VERSION
            );
        }
        value.put(
                "languageSignalProjectorVersion",
                PushSemanticDeterministicLanguageSignalProjector.VERSION
        );
        value.put(
                "languageConservatismProjectorVersion",
                PushSemanticDeterministicLanguageConservatismProjector.VERSION
        );
        value.put(
                "abstentionProjectorVersion",
                PushSemanticConservativeAbstentionProjector.VERSION
        );
        value.put(
                "calibrationHarnessVersion",
                PushSemanticCalibrationHarness.VERSION
        );
        return PushSemanticCanonicalTreeDigest.digest(
                FINGERPRINT_VERSION + ":task",
                value
        );
    }

    public String calibrationFingerprint(
            String taskFingerprint,
            CheckKind kind,
            String corpusVersion,
            String manifestDigest,
            String oracleVersion
    ) {
        return PushSemanticCanonicalTreeDigest.digest(
                FINGERPRINT_VERSION + ":run",
                Map.of(
                        "taskFingerprint", taskFingerprint,
                        "kind", kind.name(),
                        "corpusVersion", corpusVersion,
                        "manifestDigest", manifestDigest,
                        "oracleVersion", oracleVersion
                )
        );
    }
}
