package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.OracleExpectation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness.OracleMismatchDimension;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Strict task-local comparison against the frozen executable oracle. */
@Component
public final class PushSemanticCalibrationTaskEvaluator {

    private static final int MAX_DIAGNOSTIC_SIGNALS = 8;
    private static final int MAX_DIAGNOSTIC_CODE_LENGTH = 1_024;

    boolean matchesOracle(
            SemanticTaskType taskType,
            CalibrationCase calibrationCase,
            CalibrationObservation actual
    ) {
        return diagnoseOracleMismatch(
                taskType,
                calibrationCase,
                actual
        ).isEmpty();
    }

    /**
     * Explains a strict oracle mismatch without changing oracle acceptance.
     *
     * <p>The diagnostic is deliberately bounded and contains no evidence
     * excerpts. Evidence text is represented only by a domain-separated
     * digest.</p>
     */
    Optional<OracleMismatchDiagnostic> diagnoseOracleMismatch(
            SemanticTaskType taskType,
            CalibrationCase calibrationCase,
            CalibrationObservation actual
    ) {
        Objects.requireNonNull(taskType, "taskType");
        CalibrationCase requiredCase = Objects.requireNonNull(
                calibrationCase,
                "calibrationCase"
        );
        CalibrationObservation requiredActual = Objects.requireNonNull(
                actual,
                "actual"
        );
        EnumSet<OracleMismatchDimension> dimensions = EnumSet.noneOf(
                OracleMismatchDimension.class
        );
        if (!requiredCase.caseId().equals(requiredActual.caseId())) {
            dimensions.add(OracleMismatchDimension.CASE_ID);
        }
        if (requiredActual.terminalInvalidOutputAfterRetry()) {
            dimensions.add(
                    OracleMismatchDimension.TERMINAL_INVALID_OUTPUT
            );
        }
        if (requiredActual.runtimeUnavailable()) {
            dimensions.add(OracleMismatchDimension.RUNTIME_UNAVAILABLE);
        }
        OracleExpectation expected = requiredCase.expected();
        switch (taskType) {
            case CLAIM_EXTRACT -> classifyInitialMismatch(
                    dimensions,
                    expected,
                    requiredActual,
                    expected.claimTypes(),
                    requiredActual.claimTypes()
            );
            case LANGUAGE_RELATION_EVALUATE -> classifyInitialMismatch(
                    dimensions,
                    expected,
                    requiredActual,
                    expected.languageRules(),
                    requiredActual.languageRules()
            );
            case TONE_SAFETY_CLASSIFY -> classifyInitialMismatch(
                    dimensions,
                    expected,
                    requiredActual,
                    expected.toneCategories(),
                    requiredActual.toneCategories()
            );
            case FINDING_VERIFY -> {
                VerificationDecision decision =
                        expectedVerificationDecision(
                                expected
                        );
                ItemResultStatus status =
                        decision == VerificationDecision.ABSTAIN
                                ? ItemResultStatus.ABSTAIN
                                : ItemResultStatus.COMPLETED;
                if (requiredActual.status() != status) {
                    dimensions.add(OracleMismatchDimension.STATUS);
                }
                if (requiredActual.verificationDecision() != decision) {
                    dimensions.add(
                            OracleMismatchDimension.VERIFICATION_DECISION
                    );
                }
            }
            case REMEDIATION_PLAN -> {
                if (requiredActual.status()
                        != ItemResultStatus.COMPLETED) {
                    dimensions.add(OracleMismatchDimension.STATUS);
                }
                if (expected.remediationAction()
                        != requiredActual.remediationAction()) {
                    dimensions.add(
                            OracleMismatchDimension.REMEDIATION_ACTION
                    );
                }
                if (expected.remediationStatus()
                        != requiredActual.remediationStatus()) {
                    dimensions.add(
                            OracleMismatchDimension.REMEDIATION_STATUS
                    );
                }
                List<SemanticContentField> expectedTargets =
                        expected.primaryEvidence() == null
                                ? List.of()
                                : List.of(
                                expected.primaryEvidence().field()
                        );
                if (!expectedTargets.equals(
                        requiredActual.remediationTargets()
                )) {
                    dimensions.add(
                            OracleMismatchDimension.REMEDIATION_TARGETS
                    );
                }
                classifyEvidenceMismatch(
                        dimensions,
                        expected.primaryEvidence(),
                        requiredActual.primaryEvidence()
                );
            }
        }
        if (dimensions.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new OracleMismatchDiagnostic(
                requiredActual.caseId(),
                requiredActual.repeatNumber(),
                List.copyOf(dimensions),
                expectedSemanticCode(taskType, expected),
                actualSemanticCode(taskType, requiredActual)
        ));
    }

    private static void classifyInitialMismatch(
            EnumSet<OracleMismatchDimension> dimensions,
            OracleExpectation expected,
            CalibrationObservation actual,
            Set<?> expectedSignals,
            Set<?> actualSignals
    ) {
        ItemResultStatus expectedStatus = expectedInitialStatus(
                expected,
                expectedSignals
        );
        if (actual.status() != expectedStatus) {
            dimensions.add(OracleMismatchDimension.STATUS);
        }
        if (!expectedSignals.equals(actualSignals)) {
            dimensions.add(OracleMismatchDimension.SIGNAL_SET);
            if (actualSignals.stream().anyMatch(
                    value -> !expectedSignals.contains(value)
            )) {
                dimensions.add(OracleMismatchDimension.EXTRA_SIGNAL);
            }
        }
        EvidenceSpan expectedEvidence = expectedSignals.isEmpty()
                ? null
                : expected.primaryEvidence();
        classifyEvidenceMismatch(
                dimensions,
                expectedEvidence,
                actual.primaryEvidence()
        );
    }

    private static ItemResultStatus expectedInitialStatus(
            OracleExpectation expected,
            Set<?> expectedSignals
    ) {
        if (expected.ambiguousOrOod()) {
            return ItemResultStatus.ABSTAIN;
        }
        return expectedSignals.isEmpty()
                ? ItemResultStatus.NO_FINDINGS
                : ItemResultStatus.COMPLETED;
    }

    private static void classifyEvidenceMismatch(
            EnumSet<OracleMismatchDimension> dimensions,
            EvidenceSpan expected,
            EvidenceSpan actual
    ) {
        if (Objects.equals(expected, actual)) {
            return;
        }
        if (expected == null || actual == null) {
            dimensions.add(OracleMismatchDimension.EVIDENCE_SPAN);
            return;
        }
        if (expected.field() != actual.field()) {
            dimensions.add(OracleMismatchDimension.EVIDENCE_FIELD);
        }
        if (expected.startCodePoint() != actual.startCodePoint()
                || expected.endCodePoint() != actual.endCodePoint()
                || !expected.excerpt().equals(actual.excerpt())) {
            dimensions.add(OracleMismatchDimension.EVIDENCE_SPAN);
        }
    }

    private static String expectedSemanticCode(
            SemanticTaskType taskType,
            OracleExpectation expected
    ) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> initialSemanticCode(
                    expectedInitialStatus(
                            expected,
                            expected.claimTypes()
                    ),
                    expected.claimTypes(),
                    expected.claimTypes().isEmpty()
                            ? null
                            : expected.primaryEvidence()
            );
            case LANGUAGE_RELATION_EVALUATE -> initialSemanticCode(
                    expectedInitialStatus(
                            expected,
                            expected.languageRules()
                    ),
                    expected.languageRules(),
                    expected.languageRules().isEmpty()
                            ? null
                            : expected.primaryEvidence()
            );
            case TONE_SAFETY_CLASSIFY -> initialSemanticCode(
                    expectedInitialStatus(
                            expected,
                            expected.toneCategories()
                    ),
                    expected.toneCategories(),
                    expected.toneCategories().isEmpty()
                            ? null
                            : expected.primaryEvidence()
            );
            case FINDING_VERIFY -> {
                VerificationDecision decision =
                        expectedVerificationDecision(
                                expected
                        );
                ItemResultStatus status =
                        decision == VerificationDecision.ABSTAIN
                                ? ItemResultStatus.ABSTAIN
                                : ItemResultStatus.COMPLETED;
                yield "STATUS=" + status.name()
                        + "|DECISION=" + decision.name();
            }
            case REMEDIATION_PLAN -> remediationSemanticCode(
                    ItemResultStatus.COMPLETED,
                    expected.remediationAction(),
                    expected.remediationStatus(),
                    expected.primaryEvidence() == null
                            ? List.of()
                            : List.of(expected.primaryEvidence().field()),
                    expected.primaryEvidence()
            );
        };
    }

    private static String actualSemanticCode(
            SemanticTaskType taskType,
            CalibrationObservation actual
    ) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> initialSemanticCode(
                    actual.status(),
                    actual.claimTypes(),
                    actual.primaryEvidence()
            );
            case LANGUAGE_RELATION_EVALUATE -> initialSemanticCode(
                    actual.status(),
                    actual.languageRules(),
                    actual.primaryEvidence()
            );
            case TONE_SAFETY_CLASSIFY -> initialSemanticCode(
                    actual.status(),
                    actual.toneCategories(),
                    actual.primaryEvidence()
            );
            case FINDING_VERIFY -> "STATUS="
                    + actual.status().name()
                    + "|DECISION="
                    + nullableEnumName(actual.verificationDecision());
            case REMEDIATION_PLAN -> remediationSemanticCode(
                    actual.status(),
                    actual.remediationAction(),
                    actual.remediationStatus(),
                    actual.remediationTargets(),
                    actual.primaryEvidence()
            );
        };
    }

    private static String initialSemanticCode(
            ItemResultStatus status,
            Set<?> signals,
            EvidenceSpan evidence
    ) {
        return boundedDiagnosticCode(
                "STATUS=" + status.name()
                        + "|SIGNALS=" + diagnosticSignals(signals)
                        + "|EVIDENCE=" + diagnosticEvidence(evidence)
        );
    }

    private static String remediationSemanticCode(
            ItemResultStatus status,
            RemediationAction action,
            RemediationStatus remediationStatus,
            List<SemanticContentField> targets,
            EvidenceSpan evidence
    ) {
        String targetCode = targets.stream()
                .map(Enum::name)
                .distinct()
                .sorted()
                .limit(MAX_DIAGNOSTIC_SIGNALS)
                .collect(java.util.stream.Collectors.joining(
                        ",",
                        "[",
                        targets.size() > MAX_DIAGNOSTIC_SIGNALS
                                ? ",TRUNCATED]"
                                : "]"
                ));
        return boundedDiagnosticCode(
                "STATUS=" + status.name()
                        + "|ACTION=" + nullableEnumName(action)
                        + "|REMEDIATION_STATUS="
                        + nullableEnumName(remediationStatus)
                        + "|TARGETS=" + targetCode
                        + "|EVIDENCE=" + diagnosticEvidence(evidence)
        );
    }

    private static String diagnosticSignals(Set<?> signals) {
        List<String> values = signals.stream()
                .map(PushSemanticCalibrationTaskEvaluator::diagnosticToken)
                .distinct()
                .sorted()
                .limit(MAX_DIAGNOSTIC_SIGNALS)
                .toList();
        return "[" + String.join(",", values)
                + (signals.size() > values.size()
                ? ",TRUNCATED"
                : "")
                + "]";
    }

    private static String diagnosticToken(Object value) {
        String candidate = value instanceof Enum<?> enumValue
                ? enumValue.name()
                : String.valueOf(value);
        if (candidate.matches("[A-Z][A-Z0-9_]{0,63}")) {
            return candidate;
        }
        return "HASH_"
                + PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-diagnostic-token-v1",
                candidate
        ).substring(0, 16).toUpperCase(java.util.Locale.ROOT);
    }

    private static String diagnosticEvidence(EvidenceSpan evidence) {
        if (evidence == null) {
            return "NONE";
        }
        return evidence.field().name()
                + ":" + evidence.startCodePoint()
                + "-" + evidence.endCodePoint()
                + ":LENGTH=" + evidence.excerpt().codePointCount(
                0,
                evidence.excerpt().length()
        )
                + ":DIGEST="
                + PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-diagnostic-evidence-v1",
                evidence.excerpt()
        );
    }

    private static String nullableEnumName(Enum<?> value) {
        return value == null ? "NONE" : value.name();
    }

    static String boundedDiagnosticCode(String value) {
        if (value == null
                || value.isBlank()
                || value.length() > MAX_DIAGNOSTIC_CODE_LENGTH
                || !value.matches(
                "[A-Za-z0-9_=|,.:+\\-\\[\\]]+"
        )) {
            throw new IllegalArgumentException(
                    "oracle diagnostic semantic code is invalid"
            );
        }
        return value;
    }


    static VerificationDecision expectedVerificationDecision(
            OracleExpectation expected
    ) {
        if (expected.releaseAffecting()) {
            return VerificationDecision.ACCEPT;
        }
        if (expected.ambiguousOrOod()) {
            return VerificationDecision.ABSTAIN;
        }
        return VerificationDecision.REJECT;
    }
}
