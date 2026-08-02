package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Fully bound reducer-issued authority to persist one accepted finding.
 */
public final class ReducerAcceptedSemanticFindingWrite {

    private final UUID findingId;
    private final UUID projectId;
    private final UUID runId;
    private final UUID rowId;
    private final UUID rowEvaluationId;
    private final UUID sourceSemanticBatchId;
    private final UUID verificationSemanticBatchId;
    private final UUID remediationSemanticBatchId;
    private final UUID sourceStageResultId;
    private final UUID verificationStageResultId;
    private final UUID remediationStageResultId;
    private final String candidateRef;
    private final String configFingerprint;
    private final String evidenceValidatorVersion;
    private final String reducerVersion;
    private final RuleFinding finding;
    private final Remediation remediation;
    private final CalibrationMetadata calibration;
    private final String remediationOutputSchemaVersion;
    private final String remediationPolicyVersion;
    private final String findingFingerprint;
    private final Instant createdAt;

    ReducerAcceptedSemanticFindingWrite(
            UUID findingId,
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID sourceSemanticBatchId,
            UUID verificationSemanticBatchId,
            UUID remediationSemanticBatchId,
            UUID sourceStageResultId,
            UUID verificationStageResultId,
            UUID remediationStageResultId,
            String candidateRef,
            String configFingerprint,
            String evidenceValidatorVersion,
            String reducerVersion,
            RuleFinding finding,
            PushSemanticRemediationProjector.ValidatedProjection
                    remediationProjection,
            Instant createdAt
    ) {
        this.findingId = Objects.requireNonNull(findingId, "findingId");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.runId = Objects.requireNonNull(runId, "runId");
        this.rowId = Objects.requireNonNull(rowId, "rowId");
        this.rowEvaluationId = Objects.requireNonNull(
                rowEvaluationId,
                "rowEvaluationId"
        );
        this.sourceSemanticBatchId = Objects.requireNonNull(
                sourceSemanticBatchId,
                "sourceSemanticBatchId"
        );
        this.verificationSemanticBatchId = Objects.requireNonNull(
                verificationSemanticBatchId,
                "verificationSemanticBatchId"
        );
        this.remediationSemanticBatchId = remediationSemanticBatchId;
        this.sourceStageResultId = Objects.requireNonNull(
                sourceStageResultId,
                "sourceStageResultId"
        );
        this.verificationStageResultId = Objects.requireNonNull(
                verificationStageResultId,
                "verificationStageResultId"
        );
        if (sourceStageResultId.equals(verificationStageResultId)) {
            throw new IllegalArgumentException(
                    "fresh verification result is required"
            );
        }
        this.remediationStageResultId = remediationStageResultId;
        if ((remediationSemanticBatchId == null)
                != (remediationStageResultId == null)) {
            throw new IllegalArgumentException(
                    "remediation batch and result bindings must coexist"
            );
        }
        this.candidateRef = reference(candidateRef, "candidateRef");
        this.configFingerprint = hash(
                configFingerprint,
                "configFingerprint"
        );
        this.evidenceValidatorVersion = version(
                evidenceValidatorVersion,
                "evidenceValidatorVersion"
        );
        this.reducerVersion = version(reducerVersion, "reducerVersion");
        this.finding = Objects.requireNonNull(finding, "finding");
        if (finding.hardGate()
                || finding.severity() == Severity.CRITICAL) {
            throw new IllegalArgumentException(
                    "semantic finding cannot author a hard gate or CRITICAL"
            );
        }
        Objects.requireNonNull(
                remediationProjection,
                "remediationProjection"
        );
        if (!this.candidateRef.equals(
                remediationProjection.candidateRef()
        )) {
            throw new IllegalArgumentException(
                    "semantic remediation candidate binding mismatch"
            );
        }
        this.remediation = remediationProjection.remediation();
        if (this.remediation.source()
                != RemediationSource.SEMANTIC_TEMPLATE) {
            throw new IllegalArgumentException(
                    "semantic remediation must be backend templated"
            );
        }
        this.calibration = remediationProjection.calibration();
        if (calibration.calibrationStatus()
                == CalibrationStatus.NOT_APPLICABLE) {
            throw new IllegalArgumentException(
                    "semantic finding requires calibration state"
            );
        }
        this.remediationOutputSchemaVersion =
                remediationProjection.outputSchemaVersion();
        this.remediationPolicyVersion =
                remediationProjection.recommendationPolicyVersion();
        if (!this.remediation.definitionVersion().equals(
                remediationPolicyVersion
        )) {
            throw new IllegalArgumentException(
                    "semantic remediation policy binding mismatch"
            );
        }
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.findingFingerprint = fingerprint();
    }

    public UUID findingId() {
        return findingId;
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID runId() {
        return runId;
    }

    public UUID rowId() {
        return rowId;
    }

    public UUID rowEvaluationId() {
        return rowEvaluationId;
    }

    public UUID sourceSemanticBatchId() {
        return sourceSemanticBatchId;
    }

    public UUID verificationSemanticBatchId() {
        return verificationSemanticBatchId;
    }

    public UUID remediationSemanticBatchId() {
        return remediationSemanticBatchId;
    }

    public UUID sourceStageResultId() {
        return sourceStageResultId;
    }

    public UUID verificationStageResultId() {
        return verificationStageResultId;
    }

    public UUID remediationStageResultId() {
        return remediationStageResultId;
    }

    public String candidateRef() {
        return candidateRef;
    }

    public String configFingerprint() {
        return configFingerprint;
    }

    public String evidenceValidatorVersion() {
        return evidenceValidatorVersion;
    }

    public String reducerVersion() {
        return reducerVersion;
    }

    public RuleFinding finding() {
        return finding;
    }

    public Remediation remediation() {
        return remediation;
    }

    public CalibrationMetadata calibration() {
        return calibration;
    }

    public String remediationOutputSchemaVersion() {
        return remediationOutputSchemaVersion;
    }

    public String remediationPolicyVersion() {
        return remediationPolicyVersion;
    }

    public String findingFingerprint() {
        return findingFingerprint;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "ReducerAcceptedSemanticFindingWrite[findingId="
                + findingId
                + ", projectId=" + projectId
                + ", runId=" + runId
                + ", rowId=" + rowId
                + ", rowEvaluationId=" + rowEvaluationId
                + ", sourceSemanticBatchId=" + sourceSemanticBatchId
                + ", verificationSemanticBatchId="
                + verificationSemanticBatchId
                + ", finding=[REDACTED_SEMANTIC_FINDING]]";
    }

    private String fingerprint() {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("projectId", projectId.toString());
        value.put("runId", runId.toString());
        value.put("rowId", rowId.toString());
        value.put("rowEvaluationId", rowEvaluationId.toString());
        value.put(
                "sourceSemanticBatchId",
                sourceSemanticBatchId.toString()
        );
        value.put(
                "verificationSemanticBatchId",
                verificationSemanticBatchId.toString()
        );
        value.put(
                "remediationSemanticBatchId",
                remediationSemanticBatchId == null
                        ? null
                        : remediationSemanticBatchId.toString()
        );
        value.put("sourceStageResultId", sourceStageResultId.toString());
        value.put(
                "verificationStageResultId",
                verificationStageResultId.toString()
        );
        value.put(
                "remediationStageResultId",
                remediationStageResultId == null
                        ? null
                        : remediationStageResultId.toString()
        );
        value.put("candidateRef", candidateRef);
        value.put("configFingerprint", configFingerprint);
        value.put("evidenceValidatorVersion", evidenceValidatorVersion);
        value.put("reducerVersion", reducerVersion);
        value.put(
                "remediationOutputSchemaVersion",
                remediationOutputSchemaVersion
        );
        value.put(
                "remediationPolicyVersion",
                remediationPolicyVersion
        );
        value.put("finding", finding);
        value.put("remediation", remediation);
        value.put("calibration", calibration);
        return PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-accepted-finding-v1",
                value
        );
    }

    private static String reference(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded server reference"
            );
        }
        return value;
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version"
            );
        }
        return value;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
