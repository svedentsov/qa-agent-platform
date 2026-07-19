package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Pure result mapper for the durable evaluation row and its human-readable summary. */
@Component
final class AgentLearningEvaluationResultAssembler {

    private final ObjectMapper objectMapper;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTimeSource timeSource;

    AgentLearningEvaluationResultAssembler(
            ObjectMapper objectMapper,
            OrchestrationIdSource idSource,
            OrchestrationTimeSource timeSource
    ) {
        this.objectMapper = objectMapper;
        this.idSource = idSource;
        this.timeSource = timeSource;
    }

    AgentLearningEvaluationRun assemble(
            AgentLearningCandidate candidate,
            String baselineVersionRef,
            Map<String, Object> selectionSummary,
            AgentLearningCandidateRevision revision,
            AgentLearningEvaluationSet evaluationSet,
            AgentLearningEvaluationInputGate.Comparison comparison,
            AgentLearningGateResult gateResult,
            double minimumScoreDelta
    ) {
        Instant now = timeSource.now();
        AgentLearningEvaluationRun run = new AgentLearningEvaluationRun();
        run.setId(idSource.next("learning-evaluation-run"));
        run.setCandidateId(candidate.getId());
        run.setStatus(status(gateResult.verdict()).name());
        run.setGateVerdict(gateResult.verdict().name());
        run.setTrajectorySetId("evaluation-set:" + evaluationSet.getId());
        run.setBaselineVersionRef(baselineVersionRef);
        run.setCandidateVersionRef(revision.getVersionRef());
        run.setCandidateRevisionId(revision.getId());
        run.setCandidateRevisionHash(revision.getCandidateHash());
        run.setCandidateArtifactHash(revision.getArtifactHash());
        run.setCandidateArtifactVerificationStatus(revision.getArtifactVerificationStatus());
        run.setEvaluationSetId(evaluationSet.getId());
        run.setEvaluationSetHash(evaluationSet.getSnapshotHash());
        run.setEvaluatorVersion(evaluationSet.getEvaluatorVersion());
        run.setSampleSize(comparison.sampleSize());
        run.setStandardError(comparison.standardError());
        run.setConfidenceLevel(AgentLearningEvaluationIntegrity.CONFIDENCE_LEVEL);
        run.setConfidenceLowerBound(comparison.confidenceLowerBound());
        run.setMinimumScoreDelta(minimumScoreDelta);
        run.setConfidenceConditionMet(comparison.confidenceConditionMet());
        run.setScoreBefore(gateResult.scoreBefore());
        run.setScoreAfter(gateResult.scoreAfter());
        run.setScoreDelta(gateResult.scoreDelta());
        run.setHardFailuresJson(AgentLearningJson.toStringListJson(gateResult.hardFailures(), objectMapper));
        run.setSoftFindingsJson(AgentLearningJson.toStringListJson(gateResult.softFindings(), objectMapper));
        run.setSummaryJson(AgentLearningJson.toObjectJson(summary(
                candidate, selectionSummary, revision, evaluationSet, comparison, gateResult), objectMapper));
        run.setCreatedAt(now);
        run.setFinishedAt(now);
        return run;
    }

    private Map<String, Object> summary(
            AgentLearningCandidate candidate,
            Map<String, Object> selectionSummary,
            AgentLearningCandidateRevision revision,
            AgentLearningEvaluationSet evaluationSet,
            AgentLearningEvaluationInputGate.Comparison comparison,
            AgentLearningGateResult gateResult
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidateId", candidate.getId().toString());
        result.put("candidateType", candidate.getCandidateType());
        result.put("targetRef", candidate.getTargetRef());
        result.putAll(selectionSummary == null ? Map.of() : selectionSummary);
        result.put("candidateRevisionId", revision.getId().toString());
        result.put("candidateVersionRef", revision.getVersionRef());
        result.put("candidateRevisionHash", revision.getCandidateHash());
        result.put("candidateArtifactHash", revision.getArtifactHash());
        result.put("candidateArtifactVerificationStatus", revision.getArtifactVerificationStatus());
        result.put("evaluationSetId", evaluationSet.getId().toString());
        result.put("evaluationSetVersionRef", evaluationSet.getVersionRef());
        result.put("evaluationSetHash", evaluationSet.getSnapshotHash());
        result.put("datasetId", comparison.datasetId());
        result.put("datasetVersion", comparison.datasetVersion());
        result.put("datasetManifestHash", comparison.datasetManifestHash());
        result.put("evaluatorVersion", comparison.evaluatorVersion());
        result.put("evaluatorRubricHash", comparison.evaluatorRubricHash());
        result.put("baselineModelRef", comparison.baselineModelRef());
        result.put("candidateModelRef", comparison.candidateModelRef());
        result.put("baselineExecutableHash", comparison.baselineExecutableHash());
        result.put("candidateExecutableHash", comparison.candidateExecutableHash());
        result.put("sampleSize", comparison.sampleSize());
        result.put("standardError", comparison.standardError());
        result.put("confidenceLevel", AgentLearningEvaluationIntegrity.CONFIDENCE_LEVEL);
        result.put("confidenceLowerBound", comparison.confidenceLowerBound());
        result.put("confidenceConditionMet", comparison.confidenceConditionMet());
        result.put("gateVerdict", gateResult.verdict().name());
        result.put("scoreBefore", gateResult.scoreBefore());
        result.put("scoreAfter", gateResult.scoreAfter());
        result.put("scoreDelta", gateResult.scoreDelta());
        result.put("hardFailures", gateResult.hardFailures());
        result.put("softFindings", gateResult.softFindings());
        return result;
    }

    private AgentLearningEvaluationStatus status(AgentLearningGateVerdict verdict) {
        return switch (verdict) {
            case PASSED -> AgentLearningEvaluationStatus.PASSED;
            case NOT_EVALUATED -> AgentLearningEvaluationStatus.NOT_EVALUATED;
            case NEEDS_REVIEW -> AgentLearningEvaluationStatus.NEEDS_REVIEW;
            case FAILED -> AgentLearningEvaluationStatus.FAILED;
            case BLOCKED -> AgentLearningEvaluationStatus.BLOCKED;
        };
    }
}
