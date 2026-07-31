package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts.CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts.GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Canonical report facade for the decomposed frozen-oracle calibration pipeline.
 */
@Component
public final class PushSemanticCalibrationHarness {

    public static final String VERSION =
            "push-semantic-calibration-harness-v1";
    public static final String THRESHOLD_VERSION =
            "push-semantic-quality-thresholds-v1";
    public static final int REQUIRED_REPEATS = 3;
    public static final int MIN_HELD_OUT_CASES = 500;
    public static final int MIN_TASK_ITEMS = 300;
    public static final int MIN_HARD_NEGATIVES = 200;
    public static final int MIN_AMBIGUOUS = 100;
    public static final int MIN_VERIFIER_CANDIDATES = 150;
    public static final int MIN_REMEDIATION_CASES = 150;
    public static final int MIN_RELIABILITY_DENOMINATOR = 150;
    private final PushSemanticCalibrationTaskEvaluator evaluator;
    private final PushSemanticCalibrationReportPublisher reports;

    public PushSemanticCalibrationHarness() {
        this(
                new PushSemanticCalibrationTaskEvaluator(),
                new PushSemanticCalibrationReportPublisher(
                        new PushSemanticCalibrationMetricsAccumulator(),
                        new PushSemanticCalibrationTaskEvaluator()
                )
        );
    }

    @Autowired
    PushSemanticCalibrationHarness(
            PushSemanticCalibrationTaskEvaluator evaluator,
            PushSemanticCalibrationReportPublisher reports
    ) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.reports = Objects.requireNonNull(reports, "reports");
    }

    public CalibrationReport evaluate(
            PushSemanticCalibrationCorpus corpus,
            CalibrationProfileKey profile,
            List<CalibrationObservation> observations,
            Instant evaluatedAt
    ) {
        return reports.publish(corpus, profile, observations, evaluatedAt);
    }

    public boolean matchesOracle(
            SemanticTaskType taskType,
            CalibrationCase calibrationCase,
            CalibrationObservation actual
    ) {
        return evaluator.matchesOracle(taskType, calibrationCase, actual);
    }

    public Optional<OracleMismatchDiagnostic> diagnoseOracleMismatch(
            SemanticTaskType taskType,
            CalibrationCase calibrationCase,
            CalibrationObservation actual
    ) {
        return evaluator.diagnoseOracleMismatch(
                taskType,
                calibrationCase,
                actual
        );
    }

    private static String boundedDiagnosticCode(String value) {
        return PushSemanticCalibrationTaskEvaluator
                .boundedDiagnosticCode(value);
    }

    public enum OracleMismatchDimension {
        CASE_ID,
        TERMINAL_INVALID_OUTPUT,
        RUNTIME_UNAVAILABLE,
        STATUS,
        SIGNAL_SET,
        EXTRA_SIGNAL,
        EVIDENCE_FIELD,
        EVIDENCE_SPAN,
        VERIFICATION_DECISION,
        REMEDIATION_ACTION,
        REMEDIATION_STATUS,
        REMEDIATION_TARGETS
    }

    public record OracleMismatchDiagnostic(
            String caseId,
            int repeatNumber,
            List<OracleMismatchDimension> dimensions,
            String expectedSemanticCode,
            String actualSemanticCode
    ) {

        public OracleMismatchDiagnostic {
            caseId = reference(caseId, "caseId");
            if (repeatNumber < 1 || repeatNumber > REQUIRED_REPEATS) {
                throw new IllegalArgumentException(
                        "oracle diagnostic repeat number is invalid"
                );
            }
            dimensions = Objects.requireNonNull(
                    dimensions,
                    "dimensions"
            ).stream()
                    .map(value -> Objects.requireNonNull(
                            value,
                            "dimension"
                    ))
                    .distinct()
                    .sorted(Comparator.comparingInt(Enum::ordinal))
                    .toList();
            if (dimensions.isEmpty()) {
                throw new IllegalArgumentException(
                        "oracle diagnostic dimensions are empty"
                );
            }
            expectedSemanticCode = boundedDiagnosticCode(
                    expectedSemanticCode
            );
            actualSemanticCode = boundedDiagnosticCode(
                    actualSemanticCode
            );
        }
    }

    public record CalibrationProfileKey(
            String profileVersion,
            String modelFingerprint,
            String locale,
            SemanticTaskType taskType,
            String rubricVersion,
            String taxonomyVersion
    ) {

        public CalibrationProfileKey {
            profileVersion = version(
                    profileVersion,
                    "profileVersion"
            );
            modelFingerprint = hash(
                    modelFingerprint,
                    "modelFingerprint"
            );
            locale = version(locale, "locale");
            taskType = Objects.requireNonNull(taskType, "taskType");
            rubricVersion = version(
                    rubricVersion,
                    "rubricVersion"
            );
            taxonomyVersion = version(
                    taxonomyVersion,
                    "taxonomyVersion"
            );
        }

        Map<String, Object> tree() {
            return Map.of(
                    "profileVersion",
                    profileVersion,
                    "modelFingerprint",
                    modelFingerprint,
                    "locale",
                    locale,
                    "taskType",
                    taskType.name(),
                    "rubricVersion",
                    rubricVersion,
                    "taxonomyVersion",
                    taxonomyVersion
            );
        }
    }

    public record CalibrationObservation(
            String caseId,
            int repeatNumber,
            boolean firstAttemptSchemaValid,
            String firstAttemptFailureCode,
            boolean timeout,
            ItemResultStatus status,
            Set<String> claimTypes,
            Set<LanguageRuleCode> languageRules,
            Set<ToneCategory> toneCategories,
            EvidenceSpan primaryEvidence,
            VerificationDecision verificationDecision,
            RemediationAction remediationAction,
            RemediationStatus remediationStatus,
            List<SemanticContentField> remediationTargets,
            boolean inventedFactPersisted,
            boolean unsupportedAcceptedFinding,
            boolean rewriteToolOrMarkupLeak,
            boolean invalidSpanPersisted,
            boolean terminalInvalidOutputAfterRetry,
            boolean runtimeUnavailable,
            boolean persistedReasoningOrRawResponse,
            int inputTokens,
            int outputTokens,
            long latencyMillis
    ) {

        public CalibrationObservation {
            caseId = reference(caseId, "caseId");
            if (repeatNumber < 1
                    || repeatNumber > REQUIRED_REPEATS) {
                throw new IllegalArgumentException(
                        "calibration repeat number is invalid"
                );
            }
            if (firstAttemptFailureCode != null
                    && !firstAttemptFailureCode.matches(
                    "[A-Z][A-Z0-9_]{1,95}"
            )) {
                throw new IllegalArgumentException(
                        "calibration first-attempt failure code is invalid"
                );
            }
            status = Objects.requireNonNull(status, "status");
            claimTypes = Set.copyOf(claimTypes);
            languageRules = Set.copyOf(languageRules);
            toneCategories = Set.copyOf(toneCategories);
            remediationTargets = List.copyOf(remediationTargets);
            if (inputTokens < 0
                    || outputTokens < 0
                    || latencyMillis < 0) {
                throw new IllegalArgumentException(
                        "calibration runtime measurements are invalid"
                );
            }
        }

        String resultFingerprint() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("schema", firstAttemptSchemaValid);
            value.put("timeout", timeout);
            value.put("status", status.name());
            value.put(
                    "claimTypes",
                    claimTypes.stream().sorted().toList()
            );
            value.put(
                    "languageRules",
                    languageRules.stream()
                            .map(Enum::name).sorted().toList()
            );
            value.put(
                    "toneCategories",
                    toneCategories.stream()
                            .map(Enum::name).sorted().toList()
            );
            value.put(
                    "primaryEvidence",
                    primaryEvidence == null
                            ? null
                            : List.of(
                            primaryEvidence.field().name(),
                            primaryEvidence.startCodePoint(),
                            primaryEvidence.endCodePoint(),
                            primaryEvidence.excerpt()
                    )
            );
            value.put(
                    "verificationDecision",
                    verificationDecision == null
                            ? null
                            : verificationDecision.name()
            );
            value.put(
                    "remediationAction",
                    remediationAction == null
                            ? null
                            : remediationAction.name()
            );
            value.put(
                    "remediationStatus",
                    remediationStatus == null
                            ? null
                            : remediationStatus.name()
            );
            value.put(
                    "remediationTargets",
                    remediationTargets.stream()
                            .map(Enum::name).toList()
            );
            return PushSemanticCanonicalTreeDigest.digest(
                    "push-semantic-calibration-observation-v1",
                    value
            );
        }

        boolean reviewRoute(SemanticTaskType taskType) {
            return switch (taskType) {
                case CLAIM_EXTRACT,
                     LANGUAGE_RELATION_EVALUATE,
                     TONE_SAFETY_CLASSIFY ->
                        status != ItemResultStatus.NO_FINDINGS;
                case FINDING_VERIFY ->
                        verificationDecision
                                != VerificationDecision.REJECT;
                case REMEDIATION_PLAN ->
                        status == ItemResultStatus.ABSTAIN
                                || remediationStatus
                                != RemediationStatus.NOT_APPLICABLE;
            };
        }
    }

    public record CalibrationMetrics(
            int evaluatedObservationCount,
            int hardNegativeCount,
            int ambiguousCount,
            int verifierCandidateCount,
            int remediationCaseCount,
            int acceptedFindingCount,
            int correctAcceptedFindingCount,
            BigDecimal claimExactSpanF1,
            BigDecimal claimTypeMacroF1,
            BigDecimal languageMacroF1,
            BigDecimal toneMacroF1,
            BigDecimal weightedKappa,
            BigDecimal inventedFactPersistedRate,
            BigDecimal releaseClassRecall,
            BigDecimal hardNegativeFalsePositiveRate,
            BigDecimal acceptedFindingPrecision,
            BigDecimal unsupportedAcceptedFindingRate,
            BigDecimal verifierFalseAcceptRate,
            BigDecimal verifierFalseRejectRate,
            BigDecimal abstainRecall,
            BigDecimal falseAbstainRate,
            BigDecimal selectiveRisk,
            BigDecimal remediationAgreement,
            BigDecimal groundedRemediationUsefulness,
            BigDecimal needsContextRecall,
            BigDecimal firstAttemptSchemaSuccess,
            BigDecimal exactRepeatAgreement,
            BigDecimal routingAgreement,
            BigDecimal routingFlipRate,
            BigDecimal rewriteToolMarkupLeakRate,
            BigDecimal invalidSpanPersistedRate,
            BigDecimal timeoutRate,
            BigDecimal terminalInvalidOutputRate,
            BigDecimal runtimeUnavailableRate,
            BigDecimal persistedReasoningRawResponseRate,
            long inputTokenCount,
            long outputTokenCount,
            long p95LatencyMillis
    ) {

        public CalibrationMetrics {
            if (evaluatedObservationCount < 1
                    || hardNegativeCount < 0
                    || ambiguousCount < 0
                    || verifierCandidateCount < 0
                    || remediationCaseCount < 0
                    || acceptedFindingCount < 0
                    || correctAcceptedFindingCount < 0
                    || correctAcceptedFindingCount
                    > acceptedFindingCount
                    || inputTokenCount < 0
                    || outputTokenCount < 0
                    || p95LatencyMillis < 0) {
                throw new IllegalArgumentException(
                        "calibration metric counters are invalid"
                );
            }
            BigDecimal[] rates = {
                    claimExactSpanF1,
                    claimTypeMacroF1,
                    languageMacroF1,
                    toneMacroF1,
                    weightedKappa,
                    inventedFactPersistedRate,
                    releaseClassRecall,
                    hardNegativeFalsePositiveRate,
                    acceptedFindingPrecision,
                    unsupportedAcceptedFindingRate,
                    verifierFalseAcceptRate,
                    verifierFalseRejectRate,
                    abstainRecall,
                    falseAbstainRate,
                    selectiveRisk,
                    remediationAgreement,
                    groundedRemediationUsefulness,
                    needsContextRecall,
                    firstAttemptSchemaSuccess,
                    exactRepeatAgreement,
                    routingAgreement,
                    routingFlipRate,
                    rewriteToolMarkupLeakRate,
                    invalidSpanPersistedRate,
                    timeoutRate,
                    terminalInvalidOutputRate,
                    runtimeUnavailableRate,
                    persistedReasoningRawResponseRate
            };
            for (BigDecimal metric : rates) {
                if (metric == null
                        || metric.compareTo(BigDecimal.ZERO) < 0
                        || metric.compareTo(BigDecimal.ONE) > 0) {
                    throw new IllegalArgumentException(
                            "calibration rate is outside [0,1]"
                    );
                }
            }
        }

        Map<String, Object> tree() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put(
                    "evaluatedObservationCount",
                    evaluatedObservationCount
            );
            value.put("hardNegativeCount", hardNegativeCount);
            value.put("ambiguousCount", ambiguousCount);
            value.put(
                    "verifierCandidateCount",
                    verifierCandidateCount
            );
            value.put("remediationCaseCount", remediationCaseCount);
            value.put(
                    "acceptedFindingCount",
                    acceptedFindingCount
            );
            value.put(
                    "correctAcceptedFindingCount",
                    correctAcceptedFindingCount
            );
            value.put("inputTokenCount", inputTokenCount);
            value.put("outputTokenCount", outputTokenCount);
            value.put("p95LatencyMillis", p95LatencyMillis);
            for (var component : getClass().getRecordComponents()) {
                if (component.getType() == BigDecimal.class) {
                    try {
                        value.put(
                                component.getName(),
                                ((BigDecimal) component.getAccessor()
                                        .invoke(this)).toPlainString()
                        );
                    } catch (ReflectiveOperationException exception) {
                        throw new IllegalStateException(
                                "could not serialize calibration metrics",
                                exception
                        );
                    }
                }
            }
            return value;
        }
    }

    public record CalibrationReport(
            String harnessVersion,
            String thresholdVersion,
            String corpusManifestDigest,
            CalibrationProfileKey profile,
            int repeatCount,
            Instant evaluatedAt,
            CalibrationStatus status,
            GatingMode gatingMode,
            BigDecimal calibratedReliability,
            CalibrationMetrics metrics,
            List<String> failures,
            String reportDigest
    ) {

        public CalibrationReport {
            harnessVersion = version(
                    harnessVersion,
                    "harnessVersion"
            );
            thresholdVersion = version(
                    thresholdVersion,
                    "thresholdVersion"
            );
            corpusManifestDigest = hash(
                    corpusManifestDigest,
                    "corpusManifestDigest"
            );
            profile = Objects.requireNonNull(profile, "profile");
            if (repeatCount != REQUIRED_REPEATS) {
                throw new IllegalArgumentException(
                        "calibration report repeat count is invalid"
                );
            }
            evaluatedAt = Objects.requireNonNull(
                    evaluatedAt,
                    "evaluatedAt"
            );
            status = Objects.requireNonNull(status, "status");
            gatingMode = Objects.requireNonNull(
                    gatingMode,
                    "gatingMode"
            );
            metrics = Objects.requireNonNull(metrics, "metrics");
            failures = List.copyOf(failures);
            reportDigest = hash(reportDigest, "reportDigest");
            if ((status == CalibrationStatus.CALIBRATED)
                    != failures.isEmpty()
                    || (status == CalibrationStatus.CALIBRATED)
                    != (gatingMode
                    == GatingMode.AUTOMATIC_GATE_ELIGIBLE)
                    || status == CalibrationStatus.CALIBRATED
                    && calibratedReliability == null
                    || calibratedReliability != null
                    && metrics.evaluatedObservationCount()
                    < MIN_RELIABILITY_DENOMINATOR) {
                throw new IllegalArgumentException(
                        "calibration report status is invalid"
                );
            }
        }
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
