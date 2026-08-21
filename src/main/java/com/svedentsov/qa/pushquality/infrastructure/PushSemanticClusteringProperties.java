package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties("app.pushquality.semantic-clustering")
public class PushSemanticClusteringProperties {

    private String profileVersion = "push-semantic-clustering-v1";
    private String candidateIndexVersion = "pgvector-hnsw-cosine-v1";
    private String embeddingModelName = "mxbai-embed-large";
    private String embeddingVersion = "mxbai-embed-large:1.0.0";
    private String embeddingModelDigest = "";
    private String thresholdVersion = "push-near-duplicate-ru-v1";
    private double cosineThreshold = 0.82;
    private int maxCandidatesPerContent = 32;
    private String normalizationVersion =
        "push-title-body-nfc-l2-v1";
    private int dimensions = 1_024;
    private int embeddingBatchSize = 64;
    private int candidatePageSize = 2_048;
    private double minimumEffectiveVariants = 2.0;

    public String getProfileVersion() {
        return profileVersion;
    }

    public void setProfileVersion(String profileVersion) {
        this.profileVersion = profileVersion;
    }

    public String getCandidateIndexVersion() {
        return candidateIndexVersion;
    }

    public void setCandidateIndexVersion(String candidateIndexVersion) {
        this.candidateIndexVersion = candidateIndexVersion;
    }

    public String getEmbeddingModelName() {
        return embeddingModelName;
    }

    public void setEmbeddingModelName(String embeddingModelName) {
        this.embeddingModelName = embeddingModelName;
    }

    public String getEmbeddingVersion() {
        return embeddingVersion;
    }

    public void setEmbeddingVersion(String embeddingVersion) {
        this.embeddingVersion = embeddingVersion;
    }

    public String getEmbeddingModelDigest() {
        return embeddingModelDigest;
    }

    public void setEmbeddingModelDigest(String embeddingModelDigest) {
        this.embeddingModelDigest = embeddingModelDigest;
    }

    public String getThresholdVersion() {
        return thresholdVersion;
    }

    public void setThresholdVersion(String thresholdVersion) {
        this.thresholdVersion = thresholdVersion;
    }

    public double getCosineThreshold() {
        return cosineThreshold;
    }

    public void setCosineThreshold(double cosineThreshold) {
        this.cosineThreshold = cosineThreshold;
    }

    public int getMaxCandidatesPerContent() {
        return maxCandidatesPerContent;
    }

    public void setMaxCandidatesPerContent(int maxCandidatesPerContent) {
        this.maxCandidatesPerContent = maxCandidatesPerContent;
    }

    public String getNormalizationVersion() {
        return normalizationVersion;
    }

    public void setNormalizationVersion(String normalizationVersion) {
        this.normalizationVersion = normalizationVersion;
    }

    public int getDimensions() {
        return dimensions;
    }

    public void setDimensions(int dimensions) {
        this.dimensions = dimensions;
    }

    public int getEmbeddingBatchSize() {
        return embeddingBatchSize;
    }

    public void setEmbeddingBatchSize(int embeddingBatchSize) {
        this.embeddingBatchSize = embeddingBatchSize;
    }

    public int getCandidatePageSize() {
        return candidatePageSize;
    }

    public void setCandidatePageSize(int candidatePageSize) {
        this.candidatePageSize = candidatePageSize;
    }

    public double getMinimumEffectiveVariants() {
        return minimumEffectiveVariants;
    }

    public void setMinimumEffectiveVariants(
        double minimumEffectiveVariants
    ) {
        this.minimumEffectiveVariants = minimumEffectiveVariants;
    }
}
