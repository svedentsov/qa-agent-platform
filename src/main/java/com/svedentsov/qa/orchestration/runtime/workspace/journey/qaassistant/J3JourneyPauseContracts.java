package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DefectDraft;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.JourneySnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Durable server-owned decisions used by the three human J3 boundaries. */
public final class J3JourneyPauseContracts {

    public static final String FLOW_ID = "j3.failure-to-defect";
    public static final String SELECTED_RUN_PROVIDER = "platform-tms-completed-selection";

    private J3JourneyPauseContracts() {
    }

    public enum Phase {
        REPRODUCTION,
        DEFECT_DRAFT,
        RETEST
    }

    public enum DecisionState {
        PENDING,
        APPROVED,
        REJECTED
    }

    public enum UserDecision {
        APPROVED,
        REJECTED
    }

    public record RegisterCommand(
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            UUID requestId,
            UUID approvalId,
            Scope scope,
            Phase phase,
            JourneySnapshot snapshot
    ) {
        public RegisterCommand {
            workspaceId = id(workspaceId, "workspaceId");
            runId = id(runId, "runId");
            stepId = id(stepId, "stepId");
            requestId = id(requestId, "requestId");
            approvalId = id(approvalId, "approvalId");
            scope = Objects.requireNonNull(scope, "scope");
            phase = Objects.requireNonNull(phase, "phase");
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            if (!workspaceId.equals(snapshot.scope().workspaceId())
                    || !runId.equals(snapshot.journeyId())) {
                throw new IllegalArgumentException("J3_PAUSE_SNAPSHOT_TARGET_INVALID");
            }
        }
    }

    public record DraftView(
            String draftHash,
            String trackerProject,
            String issueType,
            String severity,
            String title,
            String description
    ) {
        public DraftView {
            draftHash = hash(draftHash, "draftHash");
            trackerProject = text(trackerProject, "trackerProject", 160);
            issueType = text(issueType, "issueType", 80);
            severity = text(severity, "severity", 32);
            title = text(title, "title", 500);
            description = text(description, "description", 262_144);
        }
    }

    public record SelectedRunView(
            String runRef,
            String title,
            String status,
            String commitHash,
            String configurationHash,
            int totalTests,
            int passedTests,
            int failedTests,
            Instant completedAt
    ) {
        public SelectedRunView {
            runRef = text(runRef, "runRef", 256);
            title = text(title, "title", 512);
            status = text(status, "status", 32);
            commitHash = commit(commitHash, "commitHash");
            configurationHash = hash(configurationHash, "configurationHash");
            if (totalTests < 0 || passedTests < 0 || failedTests < 0
                    || passedTests + failedTests > totalTests) {
                throw new IllegalArgumentException("J3 selected run counters are invalid");
            }
            Objects.requireNonNull(completedAt, "completedAt");
        }
    }

    public record PauseView(
            UUID pauseId,
            UUID workspaceId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID requestId,
            UUID approvalId,
            Phase phase,
            String snapshotHash,
            String targetHash,
            String requestedBy,
            Instant requestedAt,
            String taskStatus,
            DecisionState decisionState,
            Optional<String> decidedBy,
            Optional<Instant> decidedAt,
            Optional<DraftView> draft,
            Optional<SelectedRunView> selectedRun,
            Instant databaseNow
    ) {
        public PauseView {
            pauseId = id(pauseId, "pauseId");
            workspaceId = id(workspaceId, "workspaceId");
            runId = id(runId, "runId");
            stepId = id(stepId, "stepId");
            taskId = id(taskId, "taskId");
            requestId = id(requestId, "requestId");
            approvalId = id(approvalId, "approvalId");
            phase = Objects.requireNonNull(phase, "phase");
            snapshotHash = hash(snapshotHash, "snapshotHash");
            targetHash = hash(targetHash, "targetHash");
            requestedBy = text(requestedBy, "requestedBy", 160);
            Objects.requireNonNull(requestedAt, "requestedAt");
            taskStatus = text(taskStatus, "taskStatus", 64);
            decisionState = Objects.requireNonNull(decisionState, "decisionState");
            decidedBy = safe(decidedBy);
            decidedAt = safe(decidedAt);
            draft = safe(draft);
            selectedRun = safe(selectedRun);
            Objects.requireNonNull(databaseNow, "databaseNow");
        }
    }

    public record CandidateRun(
            String runRef,
            String title,
            String sourceLabel,
            String status,
            String commitHash,
            String configurationHash,
            int totalTests,
            int passedTests,
            int failedTests,
            Instant completedAt
    ) {
        public CandidateRun {
            new SelectedRunView(runRef, title, status, commitHash, configurationHash,
                    totalTests, passedTests, failedTests, completedAt);
            sourceLabel = text(sourceLabel, "sourceLabel", 160);
        }
    }

    public record DecisionCommand(
            UUID pauseId,
            UUID approvalId,
            UserDecision decision,
            String selectedRunRef,
            String reason,
            String idempotencyKey
    ) {
        public DecisionCommand {
            pauseId = id(pauseId, "pauseId");
            approvalId = id(approvalId, "approvalId");
            decision = Objects.requireNonNull(decision, "decision");
            selectedRunRef = optionalText(selectedRunRef, 256);
            reason = text(reason, "reason", 4_000);
            idempotencyKey = text(idempotencyKey, "idempotencyKey", 160);
        }
    }

    public record VerifiedDecision(
            UUID pauseId,
            UUID approvalId,
            Phase phase,
            UserDecision decision,
            String actorId,
            EvidenceRef evidence,
            Optional<DefectDraft> draft,
            Optional<J3RunContextContracts.CompletedRun> selectedRun,
            Instant decidedAt
    ) {
        public VerifiedDecision {
            pauseId = id(pauseId, "pauseId");
            approvalId = id(approvalId, "approvalId");
            phase = Objects.requireNonNull(phase, "phase");
            decision = Objects.requireNonNull(decision, "decision");
            actorId = text(actorId, "actorId", 160);
            evidence = Objects.requireNonNull(evidence, "evidence");
            draft = safe(draft);
            selectedRun = safe(selectedRun);
            Objects.requireNonNull(decidedAt, "decidedAt");
        }
    }

    public record StoredPause(
            PauseView view,
            Scope scope,
            JourneySnapshot snapshot,
            Optional<DefectDraft> draft,
            Optional<String> title,
            Optional<String> description,
            Optional<StoredDecision> decision
    ) {
        public StoredPause {
            view = Objects.requireNonNull(view, "view");
            scope = Objects.requireNonNull(scope, "scope");
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            draft = safe(draft);
            title = safe(title);
            description = safe(description);
            decision = safe(decision);
        }
    }

    public record StoredDecision(
            UUID decisionId,
            UUID pauseId,
            UUID approvalId,
            UserDecision decision,
            String decidedBy,
            String evidenceHash,
            Optional<UUID> selectedSourceRunId,
            Optional<String> selectedSourceDigest,
            Optional<J3RunContextContracts.CompletedRun> selectedRun,
            Instant decidedAt,
            String decisionHash
    ) {
        public StoredDecision {
            decisionId = id(decisionId, "decisionId");
            pauseId = id(pauseId, "pauseId");
            approvalId = id(approvalId, "approvalId");
            decision = Objects.requireNonNull(decision, "decision");
            decidedBy = text(decidedBy, "decidedBy", 160);
            evidenceHash = hash(evidenceHash, "evidenceHash");
            selectedSourceRunId = safe(selectedSourceRunId);
            selectedSourceDigest = safe(selectedSourceDigest);
            selectedRun = safe(selectedRun);
            Objects.requireNonNull(decidedAt, "decidedAt");
            decisionHash = hash(decisionHash, "decisionHash");
        }
    }

    public record CreatePause(
            UUID pauseId,
            UUID titleArtifactId,
            UUID descriptionArtifactId,
            RegisterCommand command,
            String targetJson,
            String targetHash,
            String snapshotJson,
            Optional<DefectDraft> draft,
            Optional<String> draftJson,
            Optional<String> title,
            Optional<String> description
    ) {
        public CreatePause {
            pauseId = id(pauseId, "pauseId");
            titleArtifactId = id(titleArtifactId, "titleArtifactId");
            descriptionArtifactId = id(descriptionArtifactId, "descriptionArtifactId");
            command = Objects.requireNonNull(command, "command");
            targetJson = text(targetJson, "targetJson", 1_048_576);
            targetHash = hash(targetHash, "targetHash");
            snapshotJson = text(snapshotJson, "snapshotJson", 4_194_304);
            draft = safe(draft);
            draftJson = safe(draftJson);
            title = safe(title);
            description = safe(description);
        }
    }

    public record StoreDecision(
            UUID decisionId,
            DecisionCommand command,
            String decidedBy,
            String reasonHash,
            String evidenceHash,
            Optional<J3RunContextContracts.CompletedRun> selectedRun,
            Optional<String> selectedRunJson
    ) {
        public StoreDecision {
            decisionId = id(decisionId, "decisionId");
            command = Objects.requireNonNull(command, "command");
            decidedBy = text(decidedBy, "decidedBy", 160);
            reasonHash = hash(reasonHash, "reasonHash");
            evidenceHash = hash(evidenceHash, "evidenceHash");
            selectedRun = safe(selectedRun);
            selectedRunJson = safe(selectedRunJson);
        }
    }

    public record WaitCommand(UUID pauseId, UUID taskId, String workerId, long fencingToken) {
        public WaitCommand {
            pauseId = id(pauseId, "pauseId");
            taskId = id(taskId, "taskId");
            workerId = text(workerId, "workerId", 160);
            if (fencingToken < 1) throw new IllegalArgumentException("fencingToken must be positive");
        }
    }

    public record WaitResult(String taskStatus, DecisionState decisionState) {
        public WaitResult {
            taskStatus = text(taskStatus, "taskStatus", 64);
            decisionState = Objects.requireNonNull(decisionState, "decisionState");
        }
    }

    public record SelectedRunHandle(
            UUID handleId,
            UUID requestId,
            Phase phase,
            UUID sourceRunId,
            String sourceDigest,
            RunBinding binding,
            Instant acceptedAt
    ) {
        public SelectedRunHandle {
            handleId = id(handleId, "handleId");
            requestId = id(requestId, "requestId");
            phase = Objects.requireNonNull(phase, "phase");
            sourceRunId = id(sourceRunId, "sourceRunId");
            sourceDigest = hash(sourceDigest, "sourceDigest");
            binding = Objects.requireNonNull(binding, "binding");
            Objects.requireNonNull(acceptedAt, "acceptedAt");
        }
    }

    private static UUID id(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String commit(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("([0-9a-f]{40}|[0-9a-f]{64})")) {
            throw new IllegalArgumentException(field + " must be a commit hash");
        }
        return result;
    }

    private static String optionalText(String value, int max) {
        return value == null || value.isBlank() ? "" : text(value, "optionalText", max);
    }

    private static String text(String value, String field, int max) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > max || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }

    private static <T> Optional<T> safe(Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }
}
