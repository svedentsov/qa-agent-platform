package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;

import java.util.Objects;
import java.util.UUID;

/** Discriminated, run-bound prompt provenance. Neither branch authorizes execution. */
public record PushRunPromptSource(UUID projectId, UUID runId, String configFingerprint,
                                  Publication publication, PushEvaluatorTestRuntimeSnapshot diagnostic) {
    public PushRunPromptSource {
        Objects.requireNonNull(projectId); Objects.requireNonNull(runId);
        if (configFingerprint == null || !configFingerprint.matches("[0-9a-f]{64}") || (publication == null) == (diagnostic == null)) {
            throw new IllegalArgumentException("One exact run prompt source is required");
        }
        if (publication != null && !projectId.equals(publication.projectId()) || diagnostic != null
            && (!projectId.equals(diagnostic.projectId()) || !runId.equals(diagnostic.runId())
                || !configFingerprint.equals(diagnostic.dependencies().fingerprint()))) {
            throw new IllegalArgumentException("Run prompt source scope changed");
        }
    }

    public void requireAccess(PushSemanticBatchAccess access) {
        if (!projectId.equals(access.projectId()) || !runId.equals(access.runId()) || !configFingerprint.equals(access.configFingerprint())) {
            throw new IllegalArgumentException("Batch belongs to another run prompt source");
        }
        if (diagnostic != null && (access.taskType() != com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            || access.evaluationSubjectType() != PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN
            || !runId.equals(access.evaluationSubjectId()) || !diagnostic.taskVersions().equals(access.versions())
            || !diagnostic.retentionDeadline().equals(access.retentionDeadline()))) {
            throw new IllegalArgumentException("Diagnostic batch pins changed");
        }
    }

    @Override public String toString() { return "PushRunPromptSource[runId=" + runId + ", scope="
        + (diagnostic == null ? "PROFILE_PUBLICATION" : "EVALUATOR_VERSION") + "]"; }
}
