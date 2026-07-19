package com.svedentsov.qa.orchestration.runtime.learning;

import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.CandidateVersion;
import com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.ImprovementScope;

import java.util.Objects;

/** Server-owned projection of learning records into the reviewed canary contract. */
final class AgentLearningCanaryProjection {

    private AgentLearningCanaryProjection() {
    }

    static ImprovementScope scope(AgentLearningCandidate candidate) {
        Objects.requireNonNull(candidate, "candidate");
        return new ImprovementScope(candidate.getTenantId(), candidate.getProjectId());
    }

    static CandidateVersion candidate(AgentLearningCandidate candidate, String ownerSubject) {
        Objects.requireNonNull(candidate, "candidate");
        return new CandidateVersion(
                candidate.getId(),
                immutableRef("candidate", candidate.getFrozenCandidateVersionRef()),
                candidate.getFrozenArtifactHash(),
                ownerSubject
        );
    }

    static String baselineVersionRef(AgentLearningEvaluationRun run) {
        Objects.requireNonNull(run, "run");
        return immutableRef("baseline", run.getBaselineVersionRef());
    }

    private static String immutableRef(String scheme, String source) {
        String value = source == null ? "" : source.trim();
        if (value.matches("[a-z][a-z0-9+.-]*://[^\\s]+")) {
            return value;
        }
        String hash = AgentLearningEvaluationIntegrity.sha256(value);
        return scheme + "://agent-learning/" + hash;
    }
}
