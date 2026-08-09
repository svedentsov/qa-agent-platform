package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Opaque, fully bound capability issued by the application security boundary.
 *
 * <p>The type is public so an adapter can consume it. Its constructor is
 * package-private, so callers outside the trusted application package cannot
 * mint batch-read authority.</p>
 */
public final class PushSemanticBatchAccess {

    public enum EvaluationSubjectType {
        BATCH_RUN,
        ROW_REVISION
    }

    private final UUID projectId;
    private final UUID runId;
    private final EvaluationSubjectType evaluationSubjectType;
    private final UUID evaluationSubjectId;
    private final UUID semanticBatchId;
    private final UUID artifactId;
    private final SemanticTaskType taskType;
    private final String configFingerprint;
    private final String taskInputFingerprint;
    private final String batchFingerprint;
    private final PushSemanticBatchVersions versions;
    private final Instant retentionDeadline;
    private final List<ExpectedReference> expectedReferences;

    PushSemanticBatchAccess(
            UUID projectId,
            UUID runId,
            EvaluationSubjectType evaluationSubjectType,
            UUID evaluationSubjectId,
            UUID semanticBatchId,
            UUID artifactId,
            SemanticTaskType taskType,
            String configFingerprint,
            String taskInputFingerprint,
            PushSemanticBatchVersions versions,
            Instant retentionDeadline,
            List<ExpectedReference> expectedReferences
    ) {
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.runId = Objects.requireNonNull(runId, "runId");
        this.evaluationSubjectType = Objects.requireNonNull(
                evaluationSubjectType,
                "evaluationSubjectType"
        );
        this.evaluationSubjectId = Objects.requireNonNull(
                evaluationSubjectId,
                "evaluationSubjectId"
        );
        if (evaluationSubjectType == EvaluationSubjectType.BATCH_RUN
                && !runId.equals(evaluationSubjectId)) {
            throw new IllegalArgumentException(
                    "batch-run subject must equal run"
            );
        }
        this.semanticBatchId = Objects.requireNonNull(
                semanticBatchId,
                "semanticBatchId"
        );
        this.artifactId = Objects.requireNonNull(artifactId, "artifactId");
        this.taskType = Objects.requireNonNull(taskType, "taskType");
        this.configFingerprint = hash(
                configFingerprint,
                "configFingerprint"
        );
        this.taskInputFingerprint = hash(
                taskInputFingerprint,
                "taskInputFingerprint"
        );
        this.versions = Objects.requireNonNull(versions, "versions");
        this.retentionDeadline = Objects.requireNonNull(
                retentionDeadline,
                "retentionDeadline"
        );
        this.expectedReferences = references(
                taskType,
                expectedReferences
        );
        this.batchFingerprint = PushSemanticBatchFingerprint.digest(
                this.projectId,
                this.runId,
                this.evaluationSubjectType,
                this.evaluationSubjectId,
                this.semanticBatchId,
                this.artifactId,
                this.taskType,
                this.configFingerprint,
                this.taskInputFingerprint,
                this.versions,
                this.retentionDeadline,
                this.expectedReferences
        );
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID runId() {
        return runId;
    }

    public EvaluationSubjectType evaluationSubjectType() {
        return evaluationSubjectType;
    }

    public UUID evaluationSubjectId() {
        return evaluationSubjectId;
    }

    public UUID semanticBatchId() {
        return semanticBatchId;
    }

    public UUID artifactId() {
        return artifactId;
    }

    public SemanticTaskType taskType() {
        return taskType;
    }

    public String configFingerprint() {
        return configFingerprint;
    }

    public String taskInputFingerprint() {
        return taskInputFingerprint;
    }

    public String batchFingerprint() {
        return batchFingerprint;
    }

    public PushSemanticBatchVersions versions() {
        return versions;
    }

    public Instant retentionDeadline() {
        return retentionDeadline;
    }

    public List<ExpectedReference> expectedReferences() {
        return expectedReferences;
    }

    @Override
    public String toString() {
        return "PushSemanticBatchAccess[projectId=" + projectId
                + ", runId=" + runId
                + ", subjectType=" + evaluationSubjectType
                + ", subjectId=" + evaluationSubjectId
                + ", semanticBatchId=" + semanticBatchId
                + ", artifactId=" + artifactId
                + ", taskType=" + taskType
                + ", bindings=[REDACTED_HASHES]"
                + ", itemCount=" + expectedReferences.size()
                + "]";
    }

    public record ExpectedReference(
            String itemRef,
            String contentHash,
            String candidateRef
    ) {

        public ExpectedReference {
            itemRef = reference(itemRef, "itemRef");
            contentHash = hash(contentHash, "contentHash");
            candidateRef = candidateRef == null
                    ? null
                    : reference(candidateRef, "candidateRef");
        }
    }

    private static List<ExpectedReference> references(
            SemanticTaskType taskType,
            List<ExpectedReference> values
    ) {
        List<ExpectedReference> references = List.copyOf(values);
        int maximum = switch (taskType) {
            case CLAIM_EXTRACT, LANGUAGE_RELATION_EVALUATE,
                    TONE_SAFETY_CLASSIFY,
                    CONFIGURABLE_EVALUATOR_EXECUTE -> 8;
            case FINDING_VERIFY, REMEDIATION_PLAN -> 1;
        };
        if (references.isEmpty()
                || references.size() > maximum
                || references.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "expected semantic references exceed task bounds"
            );
        }
        boolean candidatesRequired = taskType
                == SemanticTaskType.FINDING_VERIFY
                || taskType == SemanticTaskType.REMEDIATION_PLAN;
        if (references.stream().anyMatch(reference ->
                candidatesRequired != (reference.candidateRef() != null))) {
            throw new IllegalArgumentException(
                    "expected semantic candidate binding is invalid"
            );
        }
        Set<String> itemRefs = new HashSet<>();
        Set<String> hashes = new HashSet<>();
        Set<String> candidateRefs = new HashSet<>();
        boolean sharedContentHashAllowed = taskType
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
        for (ExpectedReference reference : references) {
            if (!itemRefs.add(reference.itemRef())
                    || (!sharedContentHashAllowed
                    && !hashes.add(reference.contentHash()))
                    || reference.candidateRef() != null
                    && !candidateRefs.add(reference.candidateRef())) {
                throw new IllegalArgumentException(
                        "expected semantic references must be unique"
                );
            }
        }
        return references;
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

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
