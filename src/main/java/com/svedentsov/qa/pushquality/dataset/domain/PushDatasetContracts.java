package com.svedentsov.qa.pushquality.dataset.domain;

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
    public enum DatasetStatus { ACTIVE, ARCHIVED }
    public enum LabelStatus { UNLABELED, LABELED, REVIEWED, ADJUDICATED }
    public enum ItemLifecycle { ACTIVE, ARCHIVED }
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
        String encryptedArtifactLocator
    ) {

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

        public boolean hasEncryptedScreeningSource() {
            return sourceRunId != null
                && encryptedArtifactLocator != null
                && !encryptedArtifactLocator.isBlank();
        }

        @Override
        public String toString() {
            return "PushInput[title=[REDACTED], body=[REDACTED], locale="
                + locale + ", platform=" + platform + ", campaignType="
                + campaignType + ", id=" + id + ", insight=[REDACTED], "
                + "sourceRunId=" + sourceRunId
                + ", encryptedArtifactLocator=[PRIVATE_ARTIFACT]]";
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
        PushInput input,
        Oracle oracle,
        LabelStatus labelStatus
    ) {
    }

    public record UpdateItemRequest(
        String name,
        PushInput input,
        Oracle oracle,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle
    ) {
    }
}
