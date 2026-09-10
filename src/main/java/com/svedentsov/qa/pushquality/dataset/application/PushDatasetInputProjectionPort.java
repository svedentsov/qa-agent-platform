package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/** Source-only reads; this port cannot load labels, results, artifacts or mutate a dataset. */
public interface PushDatasetInputProjectionPort {
    int MAX_INPUT_ITEMS = 20;
    Mono<Revision> findRevision(UUID projectId, UUID datasetId, UUID revisionId);

    Flux<InputSnapshot> findInputs(UUID projectId, UUID datasetId, UUID revisionId, List<UUID> itemIds);

    Flux<ItemMetadata> listItemMetadata(UUID projectId, UUID datasetId, UUID revisionId, int afterOrdinal, int maxRows);

    record Revision(UUID projectId, UUID datasetId, UUID revisionId,
                    long revisionNumber, DatasetPurpose purpose, DatasetPurpose datasetPurpose) { }

    record ItemMetadata(UUID projectId, UUID datasetId, UUID revisionId, UUID itemId, int ordinal, long itemRevision) { }

    record InputSnapshot(UUID projectId, UUID datasetId, UUID revisionId, UUID itemId,
                         int ordinal, long itemRevision, @JsonIgnore String inputJson) {
        @Override public String toString() {
            return "InputSnapshot[itemId=" + itemId + ", input=[REDACTED]]";
        }
    }
}
