package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushDatasetPort {

    Flux<Dataset> listDatasets(UUID projectId);

    Mono<Dataset> findDataset(UUID projectId, UUID datasetId);

    Mono<Dataset> createDataset(CreateDatasetCommand command);

    Mono<Dataset> updateDataset(UpdateDatasetCommand command);

    Flux<DatasetItem> listItems(UUID projectId, UUID datasetId);

    Mono<DatasetItem> findItem(UUID projectId, UUID datasetId, UUID itemId);

    Mono<DatasetItem> createItem(CreateItemCommand command);

    Mono<DatasetItem> updateItem(UpdateItemCommand command);

    Mono<FrozenRun> freezeQualityRun(FreezeQualityRunCommand command);

    Flux<QualityExample> loadQualityExamples(
        UUID projectId,
        UUID datasetId,
        String evaluatorCode
    );

    Mono<Void> completeQualityRun(
        UUID runId,
        QualityMetrics metrics,
        Instant completedAt
    );

    Mono<Void> failQualityRun(UUID runId, String failureCode, Instant failedAt);

    record CreateDatasetCommand(
        UUID id,
        UUID projectId,
        String name,
        String description,
        DatasetPurpose purpose,
        String actor,
        Instant now
    ) {
    }

    record UpdateDatasetCommand(
        UUID projectId,
        UUID datasetId,
        long expectedRevision,
        String name,
        String description,
        DatasetStatus status,
        String actor,
        Instant now
    ) {
    }

    record CreateItemCommand(
        UUID id,
        UUID projectId,
        UUID datasetId,
        String name,
        PushInput input,
        Oracle oracle,
        LabelStatus labelStatus,
        String actor,
        Instant now
    ) {
    }

    record UpdateItemCommand(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long expectedRevision,
        String name,
        PushInput input,
        Oracle oracle,
        LabelStatus labelStatus,
        ItemLifecycle lifecycle,
        String actor,
        Instant now
    ) {
    }

    record FreezeQualityRunCommand(
        UUID runId,
        UUID projectId,
        UUID datasetId,
        String evaluatorCode,
        String evaluatorVersion,
        String predictionsSha256,
        List<Prediction> predictions,
        String actor,
        Instant now
    ) {
    }

    record FrozenRun(
        UUID runId,
        UUID datasetId,
        long datasetRevision,
        DatasetPurpose purpose,
        Instant createdAt
    ) {
    }

    record QualityExample(
        UUID itemId,
        Decision expectedDecision,
        Double minimumScore,
        Double maximumScore,
        List<String> findingCodes
    ) {
    }
}
