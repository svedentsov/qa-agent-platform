package com.svedentsov.qa.pushquality.dataset.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushDatasetContracts {

    private PushDatasetContracts() {
    }

    public enum DatasetPurpose { REGRESSION, CALIBRATION, HELD_OUT }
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
        Instant createdAt,
        Instant updatedAt
    ) {
    }

    public record PushInput(
        String title,
        String body,
        String locale,
        String platform,
        String campaignType
    ) {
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
