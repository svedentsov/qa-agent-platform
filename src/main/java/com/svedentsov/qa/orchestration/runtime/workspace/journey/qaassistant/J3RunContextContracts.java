package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Contracts for selecting and freezing an official J3 test run without client-owned receipts. */
public final class J3RunContextContracts {

    public static final String ARTIFACT_TYPE = "qa.context.test-run-receipt";
    public static final String ARTIFACT_SCHEMA = "qa-context-test-run-receipt-v1";
    public static final String PROVIDER = "platform-tms-capture";

    private J3RunContextContracts() {
    }

    public enum CaptureStatus {
        SUCCEEDED,
        FAILED
    }

    public enum RunStatus {
        PASSED,
        FAILED,
        CANCELLED,
        TIMED_OUT,
        INCOMPLETE
    }

    /** Safe list item. The opaque runRef is chosen, never typed by the user. */
    public record OfficialRunOption(
            String runRef,
            String title,
            String sourceLabel,
            RunStatus status,
            String environment,
            String branch,
            Instant startedAt,
            Instant completedAt,
            int totalTests,
            int passedTests,
            int failedTests,
            boolean canAnalyze,
            String unavailableReason
    ) {
        public OfficialRunOption {
            runRef = text(runRef, "runRef", 256);
            title = text(title, "title", 512);
            sourceLabel = text(sourceLabel, "sourceLabel", 160);
            status = Objects.requireNonNull(status, "status");
            environment = optionalText(environment, 160);
            branch = optionalText(branch, 255);
            Objects.requireNonNull(startedAt, "startedAt");
            if (totalTests < 0 || passedTests < 0 || failedTests < 0
                    || passedTests + failedTests > totalTests) {
                throw new IllegalArgumentException("J3 official run counters are invalid");
            }
            unavailableReason = optionalText(unavailableReason, 320);
            if (canAnalyze && (status != RunStatus.FAILED || failedTests < 1
                    || completedAt == null || completedAt.isBefore(startedAt))) {
                throw new IllegalArgumentException("Analyzable J3 run must be a completed failure");
            }
        }
    }

    public record SourceRun(
            OfficialRunOption option,
            UUID sourceRunId,
            String sourceDigest,
            AuthoritativeRun authoritativeRun
    ) {
        public SourceRun {
            option = Objects.requireNonNull(option, "option");
            sourceRunId = requiredId(sourceRunId, "sourceRunId");
            sourceDigest = hash(sourceDigest, "sourceDigest");
            authoritativeRun = Objects.requireNonNull(authoritativeRun, "authoritativeRun");
            if (!option.canAnalyze()) {
                throw new IllegalArgumentException("Unavailable J3 source cannot be captured");
            }
        }
    }

    /** A complete official run that may be selected for reproduction or retest. */
    public record CompletedRun(
            OfficialRunOption option,
            UUID sourceRunId,
            String sourceDigest,
            AuthoritativeRun authoritativeRun
    ) {
        public CompletedRun {
            option = Objects.requireNonNull(option, "option");
            sourceRunId = requiredId(sourceRunId, "sourceRunId");
            sourceDigest = hash(sourceDigest, "sourceDigest");
            authoritativeRun = Objects.requireNonNull(authoritativeRun, "authoritativeRun");
            if (option.completedAt() == null
                    || option.status() != RunStatus.PASSED && option.status() != RunStatus.FAILED) {
                throw new IllegalArgumentException("J3 selected run must be complete");
            }
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID artifactId,
            UUID receiptId,
            UUID evidenceId,
            AssistantScope scope,
            SourceRun source,
            String payloadJson,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = requiredId(captureId, "captureId");
            runId = requiredId(runId, "runId");
            stepId = requiredId(stepId, "stepId");
            taskId = requiredId(taskId, "taskId");
            artifactId = requiredId(artifactId, "artifactId");
            receiptId = requiredId(receiptId, "receiptId");
            evidenceId = requiredId(evidenceId, "evidenceId");
            scope = Objects.requireNonNull(scope, "scope");
            source = Objects.requireNonNull(source, "source");
            payloadJson = text(payloadJson, "payloadJson", 1_048_576);
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = token(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            CaptureStatus status,
            OfficialRunOption run,
            String requestedBy,
            Optional<ContextClaim> contextClaim,
            Optional<String> failureCode,
            Instant createdAt,
            Optional<Instant> completedAt
    ) {
        public CaptureView {
            captureId = requiredId(captureId, "captureId");
            workspaceId = requiredId(workspaceId, "workspaceId");
            status = Objects.requireNonNull(status, "status");
            run = Objects.requireNonNull(run, "run");
            requestedBy = text(requestedBy, "requestedBy", 160);
            contextClaim = contextClaim == null ? Optional.empty() : contextClaim;
            failureCode = failureCode == null ? Optional.empty() : failureCode;
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            completedAt = completedAt == null ? Optional.empty() : completedAt;
            if (status == CaptureStatus.SUCCEEDED
                    && (contextClaim.isEmpty() || completedAt.isEmpty() || failureCode.isPresent())) {
                throw new IllegalArgumentException("Successful J3 capture is incomplete");
            }
            if (status != CaptureStatus.SUCCEEDED && contextClaim.isPresent()) {
                throw new IllegalArgumentException("Failed J3 capture cannot expose context");
            }
        }
    }

    static UUID runId(String runRef) {
        String exact = text(runRef, "runRef", 256);
        if (!exact.startsWith("tms:") || exact.length() <= 4) {
            throw new IllegalArgumentException("J3_RUN_REFERENCE_INVALID");
        }
        try {
            return UUID.fromString(exact.substring(4));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("J3_RUN_REFERENCE_INVALID", error);
        }
    }

    static String runRef(UUID runId) {
        return "tms:" + requiredId(runId, "runId");
    }

    private static UUID requiredId(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is not SHA-256");
        }
        return result;
    }

    private static String token(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!result.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static String optionalText(String value, int maximum) {
        return value == null || value.isBlank() ? "" : text(value, "optionalText", maximum);
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
