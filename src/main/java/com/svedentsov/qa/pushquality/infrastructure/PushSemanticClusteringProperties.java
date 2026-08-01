package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties("app.pushquality.semantic-clustering")
public class PushSemanticClusteringProperties {

    private String embeddingModelName = "mxbai-embed-large";
    private String embeddingVersion = "mxbai-embed-large:1.0.0";
    private String embeddingModelDigest = "";
    private String normalizationVersion =
            "push-title-body-nfc-l2-v1";
    private int dimensions = 1_024;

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
}
