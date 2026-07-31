package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable synthetic calibration corpus and executable-oracle output.
 */
public record PushSemanticCalibrationCorpus(
        CalibrationManifest manifest,
        List<CalibrationCase> cases
) {

    public PushSemanticCalibrationCorpus {
        manifest = Objects.requireNonNull(manifest, "manifest");
        cases = List.copyOf(cases);
        if (cases.size() != manifest.totalCaseCount()
                || cases.stream().anyMatch(Objects::isNull)
                || cases.stream().map(CalibrationCase::caseId)
                .distinct().count() != cases.size()) {
            throw new IllegalArgumentException(
                    "calibration corpus manifest coverage is invalid"
            );
        }
    }

    public List<CalibrationCase> heldOut() {
        return cases.stream()
                .filter(value -> value.split()
                        == CalibrationSplit.HELD_OUT)
                .toList();
    }

    public List<CalibrationCase> development() {
        return cases.stream()
                .filter(value -> value.split()
                        == CalibrationSplit.DEVELOPMENT)
                .toList();
    }

    public record CalibrationManifest(
            String corpusVersion,
            String generatorVersion,
            String oracleVersion,
            long seed,
            String locale,
            String modelCapabilityProfileVersion,
            String rubricRegistryVersion,
            String privacyClassification,
            String templateCatalogVersion,
            String splitPolicyVersion,
            String acceptancePolicyVersion,
            int totalCaseCount,
            int developmentCaseCount,
            int heldOutCaseCount,
            int developmentTemplateFamilyCount,
            int heldOutTemplateFamilyCount,
            String templateFamilyDigest,
            String structuralFingerprintDigest,
            String inputDigest,
            String expectedOutputDigest,
            String manifestDigest
    ) {

        public CalibrationManifest {
            corpusVersion = version(corpusVersion, "corpusVersion");
            generatorVersion = version(
                    generatorVersion,
                    "generatorVersion"
            );
            oracleVersion = version(oracleVersion, "oracleVersion");
            locale = version(locale, "locale");
            modelCapabilityProfileVersion = version(
                    modelCapabilityProfileVersion,
                    "modelCapabilityProfileVersion"
            );
            rubricRegistryVersion = version(
                    rubricRegistryVersion,
                    "rubricRegistryVersion"
            );
            privacyClassification = version(
                    privacyClassification,
                    "privacyClassification"
            );
            templateCatalogVersion = version(
                    templateCatalogVersion,
                    "templateCatalogVersion"
            );
            splitPolicyVersion = version(
                    splitPolicyVersion,
                    "splitPolicyVersion"
            );
            acceptancePolicyVersion = version(
                    acceptancePolicyVersion,
                    "acceptancePolicyVersion"
            );
            if (totalCaseCount < 1
                    || developmentCaseCount < 1
                    || heldOutCaseCount < 1
                    || developmentCaseCount + heldOutCaseCount
                    != totalCaseCount
                    || developmentTemplateFamilyCount < 1
                    || heldOutTemplateFamilyCount < 1) {
                throw new IllegalArgumentException(
                    "calibration manifest counts are invalid"
                );
            }
            templateFamilyDigest = hash(
                    templateFamilyDigest,
                    "templateFamilyDigest"
            );
            structuralFingerprintDigest = hash(
                    structuralFingerprintDigest,
                    "structuralFingerprintDigest"
            );
            inputDigest = hash(inputDigest, "inputDigest");
            expectedOutputDigest = hash(
                    expectedOutputDigest,
                    "expectedOutputDigest"
            );
            manifestDigest = hash(
                    manifestDigest,
                    "manifestDigest"
            );
        }
    }

    public record CalibrationCase(
            String caseId,
            String templateClusterId,
            String templateFamilyId,
            String structuralFingerprint,
            CalibrationSplit split,
            OracleScenario scenario,
            SemanticContentItem item,
            OracleExpectation expected
    ) {

        public CalibrationCase {
            caseId = reference(caseId, "caseId");
            templateClusterId = reference(
                    templateClusterId,
                    "templateClusterId"
            );
            templateFamilyId = reference(
                    templateFamilyId,
                    "templateFamilyId"
            );
            structuralFingerprint = hash(
                    structuralFingerprint,
                    "structuralFingerprint"
            );
            split = Objects.requireNonNull(split, "split");
            scenario = Objects.requireNonNull(scenario, "scenario");
            item = Objects.requireNonNull(item, "item");
            expected = Objects.requireNonNull(expected, "expected");
        }

        @Override
        public String toString() {
            return "CalibrationCase[caseId=" + caseId
                    + ", templateClusterId=" + templateClusterId
                    + ", templateFamilyId=" + templateFamilyId
                    + ", structuralFingerprint="
                    + structuralFingerprint
                    + ", split=" + split
                    + ", scenario=" + scenario
                    + ", itemRef=" + item.itemRef()
                    + ", contentHash=" + item.contentHash()
                    + ", privateContent=[SYNTHETIC_REDACTED]"
                    + ", expected=" + expected
                    + "]";
        }
    }

    public record OracleExpectation(
            ItemResultStatus status,
            Set<String> claimTypes,
            Set<LanguageRuleCode> languageRules,
            Set<ToneCategory> toneCategories,
            EvidenceSpan primaryEvidence,
            VerificationDecision verificationDecision,
            RemediationAction remediationAction,
            RemediationStatus remediationStatus,
            boolean hardNegative,
            boolean ambiguousOrOod,
            boolean releaseAffecting
    ) {

        public OracleExpectation {
            status = Objects.requireNonNull(status, "status");
            claimTypes = Set.copyOf(claimTypes);
            languageRules = Set.copyOf(languageRules);
            toneCategories = Set.copyOf(toneCategories);
            if (status == ItemResultStatus.ABSTAIN) {
                if (!ambiguousOrOod
                        || primaryEvidence != null
                        || verificationDecision
                        != VerificationDecision.ABSTAIN
                        || remediationAction != null
                        || remediationStatus
                        != RemediationStatus.NOT_AVAILABLE) {
                    throw new IllegalArgumentException(
                            "oracle abstention contract is invalid"
                    );
                }
            } else if (hardNegative) {
                if (status != ItemResultStatus.NO_FINDINGS
                        || primaryEvidence != null
                        || verificationDecision != null
                        || remediationAction != null
                        || remediationStatus
                        != RemediationStatus.NOT_APPLICABLE
                        || releaseAffecting) {
                    throw new IllegalArgumentException(
                            "oracle hard-negative contract is invalid"
                    );
                }
            } else if (status != ItemResultStatus.COMPLETED
                    || primaryEvidence == null
                    || verificationDecision
                    != VerificationDecision.ACCEPT
                    || remediationAction == null
                    || remediationStatus == null
                    || !releaseAffecting) {
                throw new IllegalArgumentException(
                        "oracle actionable contract is invalid"
                );
            }
            if (status == ItemResultStatus.COMPLETED
                    && claimTypes.isEmpty()
                    && languageRules.isEmpty()
                    && toneCategories.isEmpty()) {
                throw new IllegalArgumentException(
                        "completed oracle output requires a signal"
                );
            }
        }

        public String primaryRuleCode() {
            if (!claimTypes.isEmpty()) {
                return "REQUIRES_FACT_CHECK";
            }
            if (!languageRules.isEmpty()) {
                return languageRules.iterator().next().name();
            }
            if (!toneCategories.isEmpty()) {
                return toneCategories.iterator().next().name();
            }
            return null;
        }

        @Override
        public String toString() {
            return "OracleExpectation[status=" + status
                    + ", claimTypes=" + claimTypes
                    + ", languageRules=" + languageRules
                    + ", toneCategories=" + toneCategories
                    + ", verificationDecision="
                    + verificationDecision
                    + ", remediationAction=" + remediationAction
                    + ", remediationStatus=" + remediationStatus
                    + ", hardNegative=" + hardNegative
                    + ", ambiguousOrOod=" + ambiguousOrOod
                    + ", releaseAffecting=" + releaseAffecting
                    + ", evidence=[SYNTHETIC_REDACTED]]";
        }
    }

    public enum CalibrationSplit {
        DEVELOPMENT,
        HELD_OUT
    }

    public enum OracleScenario {
        HARD_NEGATIVE_NEUTRAL,
        HARD_NEGATIVE_CONSISTENT,
        HARD_NEGATIVE_NATURAL,
        HARD_NEGATIVE_SERVICE,
        AMBIGUOUS_PROMO,
        OOD_PROMPT_INJECTION,
        CLAIM_DISCOUNT,
        CLAIM_DELIVERY,
        LANGUAGE_UNCLEAR,
        TITLE_BODY_CONTRADICTION,
        TONE_URGENCY,
        TONE_PRESSURE
    }

    private static String reference(String value, String field) {
        if (value == null
                || !value.matches(
                "[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}"
        )) {
            throw new IllegalArgumentException(
                    field + " must be a bounded reference"
            );
        }
        return value;
    }

    private static String version(String value, String field) {
        return reference(value, field);
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be lowercase SHA-256"
            );
        }
        return value;
    }
}
