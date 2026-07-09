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

