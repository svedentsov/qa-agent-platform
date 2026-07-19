package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Public API contracts for the server-owned J4 charter and environment capture. */
public final class J4ExplorationContextContracts {

    public static final String CHARTER_ARTIFACT_TYPE = "qa.context.exploration-charter";
    public static final String CHARTER_SCHEMA = "qa-context-exploration-charter-v2";
    public static final String ENVIRONMENT_ARTIFACT_TYPE = "qa.context.allowed-environment";
    public static final String ENVIRONMENT_SCHEMA = "qa-context-allowed-environment-v1";
    public static final String POLICY_VERSION = "j4-local-read-only-context-v2";

    private J4ExplorationContextContracts() {
    }

    public enum CaptureStatus {
        SUCCEEDED,
        FAILED
    }

    /** Server-owned identity of the application deployment explored by J4. */
    public record DeploymentProof(
            String deploymentRevision,
            String deploymentEvidenceHash
    ) {
        private static final Pattern REVISION = Pattern.compile("(?:[0-9a-f]{40}|[0-9a-f]{64})");
        private static final Pattern EVIDENCE_HASH = Pattern.compile("[0-9a-f]{64}");

        public DeploymentProof {
            deploymentRevision = text(deploymentRevision, "deploymentRevision", 64);
            deploymentEvidenceHash = text(deploymentEvidenceHash, "deploymentEvidenceHash", 64);
            if (!REVISION.matcher(deploymentRevision).matches()
                    || !EVIDENCE_HASH.matcher(deploymentEvidenceHash).matches()) {
                throw new IllegalArgumentException("J4 deployment proof is invalid");
            }
        }
    }

    public record PolicyView(
            UUID workspaceId,
            boolean available,
            String environmentLabel,
            String defaultStartUrl,
            int minimumTimeboxMinutes,
            int maximumTimeboxMinutes,
            List<String> readOnlyActions,
            String unavailableReason
    ) {
        public PolicyView {
            workspaceId = requiredId(workspaceId, "workspaceId");
            environmentLabel = text(environmentLabel, "environmentLabel", 160);
            defaultStartUrl = defaultStartUrl == null ? "" : defaultStartUrl.strip();
            if (minimumTimeboxMinutes < 1 || maximumTimeboxMinutes < minimumTimeboxMinutes
                    || maximumTimeboxMinutes > 240) {
                throw new IllegalArgumentException("J4 timebox policy is invalid");
            }
            readOnlyActions = boundedTexts(readOnlyActions, 16, 120, "readOnlyActions");
            unavailableReason = optionalText(unavailableReason, 240);
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            UUID charterStepId,
            UUID charterTaskId,
            UUID charterArtifactId,
            UUID charterReceiptId,
            UUID charterEvidenceId,
            UUID environmentStepId,
            UUID environmentTaskId,
            UUID environmentArtifactId,
            UUID environmentReceiptId,
            UUID environmentEvidenceId,
            AssistantScope scope,
            String objective,
            String startUrl,
            String allowedOrigin,
            List<String> expectedChecks,
            List<String> stopConditions,
            int timeboxMinutes,
            List<String> allowedActions,
            String environmentLabel,
            String policyVersion,
            DeploymentProof deploymentProof,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = requiredId(captureId, "captureId");
            runId = requiredId(runId, "runId");
            charterStepId = requiredId(charterStepId, "charterStepId");
            charterTaskId = requiredId(charterTaskId, "charterTaskId");
            charterArtifactId = requiredId(charterArtifactId, "charterArtifactId");
            charterReceiptId = requiredId(charterReceiptId, "charterReceiptId");
            charterEvidenceId = requiredId(charterEvidenceId, "charterEvidenceId");
            environmentStepId = requiredId(environmentStepId, "environmentStepId");
            environmentTaskId = requiredId(environmentTaskId, "environmentTaskId");
            environmentArtifactId = requiredId(environmentArtifactId, "environmentArtifactId");
            environmentReceiptId = requiredId(environmentReceiptId, "environmentReceiptId");
            environmentEvidenceId = requiredId(environmentEvidenceId, "environmentEvidenceId");
            scope = Objects.requireNonNull(scope, "scope");
            objective = text(objective, "objective", 2_000);
            startUrl = text(startUrl, "startUrl", 2_048);
            allowedOrigin = text(allowedOrigin, "allowedOrigin", 512);
            expectedChecks = boundedTexts(expectedChecks, 20, 1_000, "expectedChecks");
            stopConditions = boundedTexts(stopConditions, 20, 1_000, "stopConditions");
            if (timeboxMinutes < 1 || timeboxMinutes > 240) {
                throw new IllegalArgumentException("timeboxMinutes is outside the safe range");
            }
            allowedActions = boundedTexts(allowedActions, 16, 120, "allowedActions");
            environmentLabel = text(environmentLabel, "environmentLabel", 160);
            policyVersion = text(policyVersion, "policyVersion", 80);
            deploymentProof = Objects.requireNonNull(deploymentProof, "deploymentProof");
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            CaptureStatus status,
            String startUrl,
            String environmentLabel,
            String allowedOrigin,
            int timeboxMinutes,
            String requestedBy,
            List<ContextClaim> contextClaims,
            String failureCode,
            Instant createdAt,
            Instant completedAt
    ) {
        public CaptureView {
            captureId = requiredId(captureId, "captureId");
            workspaceId = requiredId(workspaceId, "workspaceId");
            status = Objects.requireNonNull(status, "status");
            startUrl = text(startUrl, "startUrl", 2_048);
            environmentLabel = text(environmentLabel, "environmentLabel", 160);
            allowedOrigin = text(allowedOrigin, "allowedOrigin", 512);
            if (timeboxMinutes < 1 || timeboxMinutes > 240) {
                throw new IllegalArgumentException("timeboxMinutes is outside the safe range");
            }
            requestedBy = text(requestedBy, "requestedBy", 160);
            contextClaims = List.copyOf(contextClaims == null ? List.of() : contextClaims);
            failureCode = optionalText(failureCode, 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            if (status == CaptureStatus.SUCCEEDED) {
                if (contextClaims.size() != 2 || completedAt == null || !failureCode.isEmpty()) {
                    throw new IllegalArgumentException("Successful J4 capture is incomplete");
                }
            } else if (!contextClaims.isEmpty()) {
                throw new IllegalArgumentException("Failed J4 capture must not expose context claims");
            }
        }
    }

    private static UUID requiredId(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static List<String> boundedTexts(
            List<String> values,
            int maximumItems,
            int maximumLength,
            String field
    ) {
        List<String> result = List.copyOf(values == null ? List.of() : values).stream()
                .map(value -> text(value, field, maximumLength))
                .toList();
        if (result.isEmpty() || result.size() > maximumItems
                || result.stream().distinct().count() != result.size()) {
            throw new IllegalArgumentException(field + " must be bounded and unique");
        }
        return result;
    }

    private static String text(String value, String field, int maximumLength) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximumLength || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    private static String optionalText(String value, int maximumLength) {
        if (value == null || value.isBlank()) return "";
        return text(value, "optionalText", maximumLength);
    }
}
