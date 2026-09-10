package com.svedentsov.qa.pushquality.dataset.domain;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushDatasetContracts {

    private PushDatasetContracts() {
    }

    public enum DatasetPurpose {
        REGRESSION,
        CALIBRATION,
        HELD_OUT,
        PRODUCTION_MONITORING,
        SCREENING
    }
    public enum DatasetStatus { ACTIVE, ARCHIVED, DELETED }
    public enum LabelStatus { UNLABELED, LABELED, REVIEWED, ADJUDICATED }
    public enum ItemLifecycle { ACTIVE, ARCHIVED, DELETED }
    public enum Decision { PASS, WARN, REVIEW, BLOCK, ABSTAIN }

    public record Dataset(
        UUID id,
        UUID projectId,
        String name,
        String description,
        DatasetPurpose purpose,
        DatasetStatus status,
        long revision,
        long itemCount,
        long labeledItemCount,
        Instant createdAt,
        Instant updatedAt
    ) {
    }

    public record PushInput(
        String title,
        String body,
        String locale,
        String platform,
        String campaignType,
        String id,
        String insightTitle,
        String insightDescription,
        String subjectGroupKey,
        UUID sourceRunId,
        String artifactLocator,
        String campaignContext
    ) {

        public PushInput(String title, String body, String locale, String platform, String campaignType,
            String id, String insightTitle, String insightDescription, String subjectGroupKey,
            UUID sourceRunId, String artifactLocator) {
            this(title,body,locale,platform,campaignType,id,insightTitle,insightDescription,subjectGroupKey,
                sourceRunId,artifactLocator,null);
        }

        public PushInput(
            String title,
            String body,
            String locale,
            String platform,
            String campaignType,
            String id,
            String insightTitle,
            String insightDescription,
            String subjectGroupKey
        ) {
            this(
                title, body, locale, platform, campaignType, id,
                insightTitle, insightDescription, subjectGroupKey, null, null
            );
        }

        public PushInput(
            String title,
            String body,
            String locale,
            String platform,
            String campaignType
        ) {
            this(
                title,
                body,
                locale,
                platform,
                campaignType,
                null,
                null,
                null,
                null,
                null,
                null
            );
        }

        public boolean hasInsight() {
            return insightTitle != null && !insightTitle.isBlank()
                && insightDescription != null
                && !insightDescription.isBlank();
        }

        public boolean hasScreeningSource() {
            return sourceRunId != null
                && artifactLocator != null
                && !artifactLocator.isBlank();
        }

        @Override
        public String toString() {
            return "PushInput[title=[REDACTED], body=[REDACTED], locale="
                + locale + ", platform=" + platform + ", campaignType="
                + campaignType + ", id=" + id + ", insight=[REDACTED], "
                + "sourceRunId=" + sourceRunId
                + ", artifactLocator=[PRIVATE_ARTIFACT]]";
        }
    }

    public record EvaluatorExpectation(
        Decision decision,
        Double minimumScore,
        Double maximumScore,
        List<String> findingCodes
    ) {
        public EvaluatorExpectation {
            findingCodes = findingCodes == null ? List.of() : List.copyOf(findingCodes);
        }

        /** Oracle v1 never carries raw expected evidence or trace payloads. */
        @JsonAnySetter
        public void rejectUnknownJsonProperty(String propertyName, Object ignored) {
            throw new IllegalArgumentException(
                "Unknown evaluator expectation property is not allowed: " + propertyName
            );
        }
    }

    public record Oracle(
        Decision overallVerdict,
        Map<String, EvaluatorExpectation> evaluatorExpectations
    ) {
        public Oracle {
            evaluatorExpectations = evaluatorExpectations == null
                ? Map.of()
                : Map.copyOf(evaluatorExpectations);
        }

        /** Keep the oracle contract closed rather than silently dropping new fields. */
        @JsonAnySetter
        public void rejectUnknownJsonProperty(String propertyName, Object ignored) {
            throw new IllegalArgumentException(
                "Unknown dataset oracle property is not allowed: " + propertyName
            );
        }
    }

    public record DatasetItem(
        UUID id,
        UUID projectId,
        UUID datasetId,
        String name,
        PushInput input,
        Oracle oracle,
        boolean oracleVisible,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle,
        long revision,
        Instant createdAt,
        Instant updatedAt
    ) {
        public DatasetItem redactOracle() {
            return new DatasetItem(
                id, projectId, datasetId, name, input, null, false,
                labelStatus, lifecycle, revision, createdAt, updatedAt
            );
        }
    }

    /**
     * Public dataset-value input.  Dataset metadata such as recipient identity,
     * locale, platform and campaign context is deliberately not part of this
     * contract; it is resolved by the selected evaluator/runtime.
     */
    public record DatasetInput(
        String title,
        String body,
        String insightTitle,
        String insightDescription
    ) {
        /** Keep the application-wide permissive mapper from accepting retired API fields. */
        @JsonAnySetter
        public void rejectUnknownJsonProperty(String propertyName, Object ignored) {
            throw new IllegalArgumentException(
                "Unknown dataset input property is not allowed: " + propertyName
            );
        }
    }

    /** Public response projection that never exposes retired dataset fields. */
    public record DatasetItemResponse(
        UUID id,
        UUID projectId,
        UUID datasetId,
        String name,
        DatasetInput input,
        Oracle oracle,
        boolean oracleVisible,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle,
        long revision,
        Instant createdAt,
        Instant updatedAt
    ) {
    }

    public record CreateDatasetRequest(
        String name,
        String description,
        DatasetPurpose purpose
    ) {
    }

    public record UpdateDatasetRequest(
        String name,
        String description,
        DatasetStatus status
    ) {
    }

    public record CreateItemRequest(
        String name,
        DatasetInput input,
        Oracle oracle,
        LabelStatus labelStatus
    ) {
        @JsonAnySetter
        public void rejectUnknownJsonProperty(String propertyName, Object ignored) {
            throw new IllegalArgumentException(
                "Unknown dataset item property is not allowed: " + propertyName
            );
        }
    }

    public record UpdateItemRequest(
        String name,
        DatasetInput input,
        Oracle oracle,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle
    ) {
        @JsonAnySetter
        public void rejectUnknownJsonProperty(String propertyName, Object ignored) {
            throw new IllegalArgumentException(
                "Unknown dataset item property is not allowed: " + propertyName
            );
        }
    }
}
