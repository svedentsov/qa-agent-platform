package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Exact temporal reads for the new dataset aggregate.  A caller supplies a
 * revision explicitly for history; latest is resolved only from
 * {@code current_revision}, never from a ready manifest or legacy snapshot.
 */
public interface PushDatasetTemporalReadPort {

    Flux<DatasetCatalogEntry> listCatalog(UUID projectId);

    Mono<DatasetIdentity> findIdentity(UUID projectId, UUID datasetId);

    Mono<DatasetRevision> findLatest(UUID projectId, UUID datasetId);

    Mono<DatasetRevision> findAsOf(
        UUID projectId,
        UUID datasetId,
        long revision
    );

    Flux<DatasetRevisionSummary> listRevisions(
        UUID projectId,
        UUID datasetId
    );

    Mono<ItemRevision> findItemAsOf(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long revision
    );

    Flux<ItemRevision> listItems(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        boolean oracleVisible
    );

    Mono<Long> countItems(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        boolean oracleVisible
    );

    Flux<FacetCount> listFacet(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        Facet facet,
        boolean oracleVisible
    );

    Mono<NeighborIds> findNeighbors(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        UUID itemId,
        boolean oracleVisible
    );

    record DatasetCatalogEntry(
        DatasetRevision descriptor,
        Instant updatedAt,
        long itemCount,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
        public DatasetCatalogEntry {
            Objects.requireNonNull(descriptor, "descriptor");
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (itemCount < 0) {
                throw new IllegalArgumentException(
                    "itemCount must not be negative"
                );
            }
        }
    }

    /** Immutable target binding stored on the dataset identity, not its versioned descriptor. */
    record DatasetIdentity(
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
        public DatasetIdentity {
            if ((targetEvaluatorCode == null)
                != (anchorEvaluatorVersionId == null)) {
                throw new IllegalArgumentException(
                    "Dataset target identity must be wholly present or null"
                );
            }
        }
    }

    record DatasetRevisionSummary(
        UUID descriptorVersionId,
        long revision,
        long validFromRevision,
        Long validToRevision,
        String status,
        String changeType,
        Instant createdAt
    ) {
        public DatasetRevisionSummary {
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            requireText(status, "status");
            requireText(changeType, "changeType");
            Objects.requireNonNull(createdAt, "createdAt");
            if (revision < 1 || validFromRevision < 1
                || validToRevision != null
                    && validToRevision <= validFromRevision) {
                throw new IllegalArgumentException(
                    "Dataset revision interval is invalid"
                );
            }
        }
    }

    enum Facet {
        LIFECYCLE,
        LABEL_STATUS,
        SOURCE_TYPE,
        SLICE,
        EXPECTED_VERDICT,
        EVALUATOR_CODE
    }

    record FacetCount(String key, long count) {
        public FacetCount {
            requireText(key, "key");
            if (count < 0) {
                throw new IllegalArgumentException(
                    "Facet count must not be negative"
                );
            }
        }
    }

    record NeighborIds(UUID previousItemId, UUID nextItemId) {
    }

    record ItemRevision(
        UUID itemId,
        UUID itemVersionId,
        long resolvedRevision,
        String itemKey,
        JsonNode inputPayload,
        JsonNode oraclePayload,
        JsonNode metadata,
        String labelStatus,
        String reviewState,
        String adjudicationState,
        String lifecycle,
        String sourceType,
        Instant createdAt,
        String inputSha256,
        String oracleSha256
    ) {
        public ItemRevision {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            Objects.requireNonNull(inputPayload, "inputPayload");
            Objects.requireNonNull(oraclePayload, "oraclePayload");
            Objects.requireNonNull(metadata, "metadata");
            requireText(labelStatus, "labelStatus");
            requireText(reviewState, "reviewState");
            requireText(adjudicationState, "adjudicationState");
            requireText(lifecycle, "lifecycle");
            requireText(sourceType, "sourceType");
            Objects.requireNonNull(createdAt, "createdAt");
            requireText(inputSha256, "inputSha256");
            requireText(oracleSha256, "oracleSha256");
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "resolvedRevision must be positive"
                );
            }
        }
    }

    record SchemaReference(String id, int version, String fingerprint) {
        public SchemaReference {
            requireText(id, "id");
            requireText(fingerprint, "fingerprint");
            if (version < 1) {
                throw new IllegalArgumentException("version must be positive");
            }
        }
    }

    record DatasetRevision(
        UUID projectId,
        UUID datasetId,
        UUID descriptorVersionId,
        long resolvedRevision,
        String datasetKey,
        String name,
        String description,
        String purpose,
        String status,
        String lifecycle,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        JsonNode reviewPolicy,
        JsonNode coveragePolicy,
        JsonNode metadata
    ) {
        public DatasetRevision {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(descriptorVersionId, "descriptorVersionId");
            requireText(datasetKey, "datasetKey");
            requireText(name, "name");
            Objects.requireNonNull(description, "description");
            requireText(purpose, "purpose");
            requireText(status, "status");
            requireText(lifecycle, "lifecycle");
            requireText(subjectType, "subjectType");
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            Objects.requireNonNull(reviewPolicy, "reviewPolicy");
            Objects.requireNonNull(coveragePolicy, "coveragePolicy");
            Objects.requireNonNull(metadata, "metadata");
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "resolvedRevision must be positive"
                );
            }
            if (adapterVersion < 1) {
                throw new IllegalArgumentException(
                    "adapterVersion must be positive"
                );
            }
        }
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
