package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorInputResolver.SourceState;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.ItemMetadata;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.Revision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.DatasetSelection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.SourceItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.SourceItemsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.*;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Authorized, bounded input-only preparation. It is not a launch or source-display DTO.
 */
@Service
public final class PushEvaluatorMappingSourceReader {
    public static final int MAX_ITEMS = 10;
    public static final int MAX_TEST_ITEMS = PushDatasetInputProjectionPort.MAX_INPUT_ITEMS;
    public static final int MAX_PAGE_SIZE = 50;
    public static final String VERSION = "push-evaluator-mapping-source-v1";

    public enum State {READY, INVALID_SOURCE, UNAVAILABLE}

    public record PreparedItem(UUID itemId, Integer ordinal, Long itemRevision, State state,
                               String reasonCode, Map<InputSource, SourceState> provenance,
                               @JsonIgnore SemanticContentItem content,
                               @JsonIgnore String duplicateKey) {
        public PreparedItem {
            Objects.requireNonNull(itemId);
            Objects.requireNonNull(state);
            provenance = Map.copyOf(provenance);
            if (state == State.READY ? content == null || duplicateKey == null : content != null || duplicateKey != null) {
                throw new IllegalArgumentException("Prepared source state is inconsistent");
            }
        }

        @Override
        public String toString() {
            return "PreparedItem[itemId=" + itemId + ", state=" + state + ", source=[REDACTED]]";
        }
    }

    public record PreparedSelection(Revision revision, List<PreparedItem> items) {
        public PreparedSelection {
            Objects.requireNonNull(revision);
            items = List.copyOf(items);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushDatasetInputProjectionPort inputs;
    private final PushEvaluatorInputMaterializer materializer;

    public PushEvaluatorMappingSourceReader(PushProjectScopeAuthorizer projects,
                                            PushPermissionPort permissions, PushDatasetInputProjectionPort inputs,
                                            PushCsvParserPort parser, ObjectMapper mapper) {
        this.projects = Objects.requireNonNull(projects);
        this.permissions = Objects.requireNonNull(permissions);
        this.inputs = Objects.requireNonNull(inputs);
        this.materializer = new PushEvaluatorInputMaterializer(parser, mapper);
    }

    public Mono<PreparedSelection> read(UUID projectId, UUID datasetId, UUID revisionId, List<UUID> itemIds) {
        return readBounded(projectId, datasetId, revisionId, itemIds, MAX_ITEMS);
    }

    /**
     * Shared CSV/provenance preparation for the separate bounded test-run workflow.
     */
    public Mono<PreparedSelection> readForTest(UUID projectId, UUID datasetId, UUID revisionId, List<UUID> itemIds) {
        return readBounded(projectId, datasetId, revisionId, itemIds, MAX_TEST_ITEMS);
    }

    private Mono<PreparedSelection> readBounded(UUID projectId, UUID datasetId, UUID revisionId,
                                                List<UUID> itemIds, int maximum) {
        return Mono.defer(() -> {
            if (projectId == null || datasetId == null || revisionId == null || itemIds == null
                || itemIds.isEmpty() || itemIds.size() > maximum || itemIds.stream().anyMatch(Objects::isNull)
                || itemIds.stream().distinct().count() != itemIds.size()) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "EVALUATOR_MAPPING_SELECTION_INVALID"));
            }
            List<UUID> selected = List.copyOf(itemIds);
            return authorizedRevision(projectId, datasetId, revisionId)
                .flatMap(revision -> inputs.findInputs(projectId, datasetId, revisionId, selected)
                    .take(maximum + 1L).collectList()
                    .flatMap(snapshots -> Mono.fromCallable(() -> prepare(revision, selected, snapshots))
                        .subscribeOn(Schedulers.boundedElastic())));
        });
    }

    public Mono<SourceItemsPage> listMetadata(UUID projectId, UUID datasetId, UUID revisionId, int afterOrdinal, int limit) {
        return Mono.defer(() -> {
            if (projectId == null || datasetId == null || revisionId == null || afterOrdinal < 0
                || afterOrdinal == Integer.MAX_VALUE || limit < 1 || limit > MAX_PAGE_SIZE) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "EVALUATOR_MAPPING_PAGE_INVALID"));
            }
            return authorizedRevision(projectId, datasetId, revisionId).flatMap(revision -> inputs
                .listItemMetadata(projectId, datasetId, revisionId, afterOrdinal, limit + 1)
                .take(limit + 2L).collectList().map(rows -> metadataPage(revision, afterOrdinal, limit, rows)));
        });
    }

    private Mono<Revision> authorizedRevision(UUID projectId, UUID datasetId, UUID revisionId) {
        return projects.requireProjectAccess(projectId)
            .switchIfEmpty(Mono.error(unavailable()))
            .flatMap(identity -> permissions.require(PROFILE_READ)
                .then(Mono.defer(() -> inputs.findRevision(projectId, datasetId, revisionId))))
            .filter(revision -> projectId.equals(revision.projectId()) && datasetId.equals(revision.datasetId())
                && revisionId.equals(revision.revisionId()) && revision.revisionNumber() > 0
                && revision.purpose() == revision.datasetPurpose() && allowed(revision.purpose()))
            .switchIfEmpty(Mono.error(unavailable()));
    }

    private static SourceItemsPage metadataPage(Revision revision, int afterOrdinal, int limit, List<ItemMetadata> rows) {
        int previous = afterOrdinal;
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (ItemMetadata row : rows) {
            if (rows.size() > limit + 1 || !revision.projectId().equals(row.projectId())
                || !revision.datasetId().equals(row.datasetId()) || !revision.revisionId().equals(row.revisionId())
                || row.itemId() == null || !seen.add(row.itemId()) || row.ordinal() <= previous || row.itemRevision() < 1) {
                throw new PushQualityFailure(UNPROCESSABLE_ENTITY, "EVALUATOR_MAPPING_SOURCE_SCOPE_INVALID");
            }
            previous = row.ordinal();
        }
        var visible = rows.stream().limit(limit).map(row -> new SourceItem(row.itemId(), row.ordinal(), row.itemRevision())).toList();
        return new SourceItemsPage(revision.projectId(), new DatasetSelection(revision.datasetId(), revision.revisionId(),
            revision.revisionNumber(), revision.purpose().name()), afterOrdinal, limit,
            rows.size() > limit ? visible.getLast().ordinal() : null, visible);
    }

    private PreparedSelection prepare(Revision revision, List<UUID> selected, List<InputSnapshot> snapshots) {
        Map<UUID, InputSnapshot> exact = new HashMap<>();
        for (InputSnapshot snapshot : snapshots) {
            if (!revision.projectId().equals(snapshot.projectId()) || !revision.datasetId().equals(snapshot.datasetId())
                || !revision.revisionId().equals(snapshot.revisionId()) || !selected.contains(snapshot.itemId())
                || snapshot.ordinal() < 1 || snapshot.itemRevision() < 1
                || exact.put(snapshot.itemId(), snapshot) != null) {
                throw new PushQualityFailure(UNPROCESSABLE_ENTITY, "EVALUATOR_MAPPING_SOURCE_SCOPE_INVALID");
            }
        }
        List<PreparedItem> prepared = selected.stream().map(id -> exact.containsKey(id)
            ? prepare(exact.get(id))
            : new PreparedItem(id, null, null, State.UNAVAILABLE, "SOURCE_ITEM_UNAVAILABLE",
            sourceStates(SourceState.UNAVAILABLE), null, null)).toList();
        // Execution rejects duplicate candidate rows. Preview must not quietly
        // turn a selected duplicate into another independently executable row.
        Map<String, Integer> counts = new HashMap<>();
        prepared.stream().filter(item -> item.state() == State.READY)
            .forEach(item -> counts.merge(item.duplicateKey(), 1, Integer::sum));
        return new PreparedSelection(revision, prepared.stream().map(item ->
            item.state() == State.READY && counts.get(item.duplicateKey()) > 1
                ? new PreparedItem(item.itemId(), item.ordinal(), item.itemRevision(), State.INVALID_SOURCE,
                "DUPLICATE_CANDIDATE_ROW", item.provenance(), null, null) : item).toList());
    }

    private PreparedItem prepare(InputSnapshot snapshot) {
        return materializer.prepare(snapshot).preview();
    }

    private static Map<InputSource, SourceState> sourceStates(SourceState state) {
        return PushEvaluatorInputMaterializer.sourceStates(state);
    }

    private static boolean allowed(DatasetPurpose purpose) {
        return purpose == DatasetPurpose.REGRESSION || purpose == DatasetPurpose.CALIBRATION;
    }

    private static PushQualityFailure unavailable() {
        return new PushQualityFailure(NOT_FOUND, "EVALUATOR_MAPPING_SOURCE_NOT_AVAILABLE");
    }
}
