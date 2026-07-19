package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Public contracts for a server-owned, durable CHANGE_SET context capture. */
public final class WorkspaceChangeSetCaptureContracts {

    public static final String TASK_SCHEMA = "workspace-context-capture-task-v1";
    public static final String CAPABILITY_ID = "qa.context.capture";
    public static final String CAPABILITY_VERSION = "1";
    public static final String CHANGE_SET_ARTIFACT_TYPE = "qa.context.change-set";
    public static final String FAILURE_ARTIFACT_TYPE = "qa.context.capture-failure";

    private static final Pattern SAFE_REF = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,254}");

    private WorkspaceChangeSetCaptureContracts() {
    }

    public enum CaptureStatus {
        QUEUED,
        RUNNING,
        SUCCEEDED,
        FAILED,
        CANCELLED,
        TIMED_OUT,
        SKIPPED
    }

    public record StartCommand(
            UUID captureId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            AssistantScope scope,
            String baseRef,
            String headRef,
            String requestedBy,
            String idempotencyKey
    ) {
        public StartCommand {
            captureId = uuid(captureId, "captureId");
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
            scope = Objects.requireNonNull(scope, "scope");
            baseRef = safeRef(baseRef, "baseRef");
            headRef = safeRef(headRef, "headRef");
            if (baseRef.equals(headRef)) {
                throw new IllegalArgumentException("baseRef and headRef must differ");
            }
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record StartResult(
            UUID captureId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            boolean createdNew
    ) {
        public StartResult {
            captureId = uuid(captureId, "captureId");
            runId = uuid(runId, "runId");
            stepId = uuid(stepId, "stepId");
            taskId = uuid(taskId, "taskId");
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            CaptureStatus status,
            String repositoryId,
            String baseRef,
            String headRef,
            String requestedBy,
            Optional<String> baseCommit,
            Optional<String> headCommit,
            Optional<Instant> observedAt,
            Optional<String> evidenceHash,
            Optional<ContextClaim> contextClaim,
            Optional<String> failureCode,
            Instant createdAt,
            Optional<Instant> completedAt
    ) {
        public CaptureView {
            captureId = uuid(captureId, "captureId");
            workspaceId = uuid(workspaceId, "workspaceId");
            status = Objects.requireNonNull(status, "status");
            repositoryId = text(repositoryId, "repositoryId", 80);
            baseRef = safeRef(baseRef, "baseRef");
            headRef = safeRef(headRef, "headRef");
            requestedBy = text(requestedBy, "requestedBy", 160);
            baseCommit = optional(baseCommit);
            headCommit = optional(headCommit);
            observedAt = optional(observedAt);
            evidenceHash = optional(evidenceHash);
            contextClaim = optional(contextClaim);
            failureCode = optional(failureCode);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            completedAt = optional(completedAt);
            if (status == CaptureStatus.SUCCEEDED
                    && (baseCommit.isEmpty() || headCommit.isEmpty() || observedAt.isEmpty()
                    || evidenceHash.isEmpty() || contextClaim.isEmpty() || completedAt.isEmpty())) {
                throw new IllegalArgumentException("Successful capture must expose verified context coordinates");
            }
            if (status != CaptureStatus.SUCCEEDED && contextClaim.isPresent()) {
                throw new IllegalArgumentException("Only a successful capture may expose a context claim");
            }
        }
    }

    public static String safeRef(String value, String field) {
        String result = text(value, field, 255);
        String lower = result.toLowerCase(Locale.ROOT);
        if (!SAFE_REF.matcher(result).matches()
                || result.startsWith("-") || result.contains("..") || result.contains("//")
                || result.endsWith("/") || result.endsWith(".") || lower.endsWith(".lock")) {
            throw new IllegalArgumentException(field + " is not a safe Git reference");
        }
        return result;
    }

    private static UUID uuid(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    private static <T> Optional<T> optional(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }
}
