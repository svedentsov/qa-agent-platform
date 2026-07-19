package com.svedentsov.qa.orchestration.runtime.learning;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Persisted offline evaluation of a learning candidate against a trajectory set.
 */
@Table("agent_learning_evaluation_runs")
public class AgentLearningEvaluationRun {

    @Id
    private UUID id;
    private UUID candidateId;
    private String status;
    private String gateVerdict;
    private String trajectorySetId;
    private String baselineVersionRef;
    private String candidateVersionRef;
    private UUID candidateRevisionId;
    private String candidateRevisionHash;
    private String candidateArtifactHash;
    private String candidateArtifactVerificationStatus;
    private UUID evaluationSetId;
    private String evaluationSetHash;
    private String evaluatorVersion;
    private int sampleSize;
    private double standardError;
    private double confidenceLevel;
    private double confidenceLowerBound;
    private double minimumScoreDelta;
    private Boolean confidenceConditionMet;
    private double scoreBefore;
    private double scoreAfter;
    private double scoreDelta;
    private String hardFailuresJson;
    private String softFindingsJson;
    private String summaryJson;
    private Instant createdAt;
    private Instant finishedAt;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getCandidateId() {
        return candidateId;
    }

    public void setCandidateId(UUID candidateId) {
        this.candidateId = candidateId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getGateVerdict() {
        return gateVerdict;
    }

    public void setGateVerdict(String gateVerdict) {
        this.gateVerdict = gateVerdict;
    }

    public String getTrajectorySetId() {
        return trajectorySetId;
    }

    public void setTrajectorySetId(String trajectorySetId) {
        this.trajectorySetId = trajectorySetId;
    }

    public String getBaselineVersionRef() {
        return baselineVersionRef;
    }

    public void setBaselineVersionRef(String baselineVersionRef) {
        this.baselineVersionRef = baselineVersionRef;
    }

    public String getCandidateVersionRef() {
        return candidateVersionRef;
    }

    public void setCandidateVersionRef(String candidateVersionRef) {
        this.candidateVersionRef = candidateVersionRef;
    }

    public UUID getCandidateRevisionId() {
        return candidateRevisionId;
    }

    public void setCandidateRevisionId(UUID candidateRevisionId) {
        this.candidateRevisionId = candidateRevisionId;
    }

    public String getCandidateRevisionHash() {
        return candidateRevisionHash;
    }

    public void setCandidateRevisionHash(String candidateRevisionHash) {
        this.candidateRevisionHash = candidateRevisionHash;
    }

    public String getCandidateArtifactHash() {
        return candidateArtifactHash;
    }

    public void setCandidateArtifactHash(String candidateArtifactHash) {
        this.candidateArtifactHash = candidateArtifactHash;
    }

    public String getCandidateArtifactVerificationStatus() {
        return candidateArtifactVerificationStatus;
    }

    public void setCandidateArtifactVerificationStatus(String candidateArtifactVerificationStatus) {
        this.candidateArtifactVerificationStatus = candidateArtifactVerificationStatus;
    }

    public UUID getEvaluationSetId() {
        return evaluationSetId;
    }

    public void setEvaluationSetId(UUID evaluationSetId) {
        this.evaluationSetId = evaluationSetId;
    }

    public String getEvaluationSetHash() {
        return evaluationSetHash;
    }

    public void setEvaluationSetHash(String evaluationSetHash) {
        this.evaluationSetHash = evaluationSetHash;
    }

    public String getEvaluatorVersion() {
        return evaluatorVersion;
    }

    public void setEvaluatorVersion(String evaluatorVersion) {
        this.evaluatorVersion = evaluatorVersion;
    }

    public int getSampleSize() {
        return sampleSize;
    }

    public void setSampleSize(int sampleSize) {
        this.sampleSize = sampleSize;
    }

    public double getStandardError() {
        return standardError;
    }

    public void setStandardError(double standardError) {
        this.standardError = standardError;
    }

    public double getConfidenceLevel() {
        return confidenceLevel;
    }

    public void setConfidenceLevel(double confidenceLevel) {
        this.confidenceLevel = confidenceLevel;
    }

    public double getConfidenceLowerBound() {
        return confidenceLowerBound;
    }

    public void setConfidenceLowerBound(double confidenceLowerBound) {
        this.confidenceLowerBound = confidenceLowerBound;
    }

    public double getMinimumScoreDelta() {
        return minimumScoreDelta;
    }

    public void setMinimumScoreDelta(double minimumScoreDelta) {
        this.minimumScoreDelta = minimumScoreDelta;
    }

    public Boolean getConfidenceConditionMet() {
        return confidenceConditionMet;
    }

    public void setConfidenceConditionMet(Boolean confidenceConditionMet) {
        this.confidenceConditionMet = confidenceConditionMet;
    }

    public double getScoreBefore() {
        return scoreBefore;
    }

    public void setScoreBefore(double scoreBefore) {
        this.scoreBefore = scoreBefore;
    }

    public double getScoreAfter() {
        return scoreAfter;
    }

    public void setScoreAfter(double scoreAfter) {
        this.scoreAfter = scoreAfter;
    }

    public double getScoreDelta() {
        return scoreDelta;
    }

    public void setScoreDelta(double scoreDelta) {
        this.scoreDelta = scoreDelta;
    }

    public String getHardFailuresJson() {
        return hardFailuresJson;
    }

    public void setHardFailuresJson(String hardFailuresJson) {
        this.hardFailuresJson = hardFailuresJson;
    }

    public String getSoftFindingsJson() {
        return softFindingsJson;
    }

    public void setSoftFindingsJson(String softFindingsJson) {
        this.softFindingsJson = softFindingsJson;
    }

    public String getSummaryJson() {
        return summaryJson;
    }

    public void setSummaryJson(String summaryJson) {
        this.summaryJson = summaryJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
        this.finishedAt = finishedAt;
    }
}
