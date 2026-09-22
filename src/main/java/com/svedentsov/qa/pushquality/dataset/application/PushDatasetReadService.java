package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetCatalogEntry;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetRevisionSummary;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.Facet;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.FacetCount;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.ItemRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.NeighborIds;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.CursorPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortField;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;

/**
 * The scoped temporal read boundary for catalog, detail, items, history,
 * facets, diffs and neighbours. Every repository publisher is constructed
 * only after project and dataset-read authorization succeeds.
 */
@Service
public final class PushDatasetReadService {

    private static final Pattern SLICE_CODE = Pattern.compile(
        "[A-Za-z][A-Za-z0-9_.:-]{0,119}"
    );
    private static final int MAX_RETURNED_SLICES = 50;

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTemporalReadPort reads;

    public PushDatasetReadService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTemporalReadPort reads
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.reads = Objects.requireNonNull(reads, "reads");
    }

    public Mono<Catalog> catalog(UUID projectId) {
        return authorize(projectId)
            .thenMany(Flux.defer(() -> reads.listCatalog(projectId)))
            .map(PushDatasetReadService::catalogEntry)
            .collectList()
            .map(entries -> new Catalog(projectId, entries));
    }

    public Mono<Detail> detail(
        UUID projectId,
        UUID datasetId,
        Long revision
    ) {
        return authorize(projectId)
            .then(Mono.zip(
                Mono.defer(() -> resolve(projectId, datasetId, revision)),
                Mono.defer(() -> reads.findIdentity(projectId, datasetId))
            ))
            .map(values -> new Detail(
                values.getT1(),
                revision != null,
                "HELD_OUT".equals(values.getT1().purpose())
                    ? values.getT2()
                    : new PushDatasetTemporalReadPort.DatasetIdentity(null, null)
            ));
    }

    public Mono<ItemPage> items(PushDatasetItemsQuery query) {
        Objects.requireNonNull(query, "query");
        return access(query.projectId())
            .flatMap(access -> Mono.defer(() -> resolve(
                query.projectId(),
                query.datasetId(),
                query.revision()
            )).flatMap(descriptor -> Mono.zip(
                reads.listItems(
                    query,
                    descriptor.resolvedRevision(),
                    access.oracleVisible()
                ).collectList(),
                reads.countItems(
                    query,
                    descriptor.resolvedRevision(),
                    access.oracleVisible()
                )
            ).map(parts -> page(
                query,
                descriptor.resolvedRevision(),
                access.oracleVisible(),
                parts.getT1(),
                parts.getT2()
            ))));
    }

    public Mono<ItemView> item(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        Long revision
    ) {
        if (itemId == null) {
            return itemNotFound();
        }
        return access(projectId)
            .flatMap(access -> Mono.defer(() -> resolve(
                projectId,
                datasetId,
                revision
            )).flatMap(descriptor -> Mono.defer(() -> reads.findItemAsOf(
                projectId,
                datasetId,
                itemId,
                descriptor.resolvedRevision()
            )).switchIfEmpty(itemNotFound())
                .map(item -> view(item, access.oracleVisible()))));
    }

    public Flux<DatasetRevisionSummary> revisions(
        UUID projectId,
        UUID datasetId
    ) {
        return authorize(projectId)
            .then(Mono.defer(() -> resolve(projectId, datasetId, null)))
            .thenMany(Flux.defer(() -> reads.listRevisions(projectId, datasetId)));
    }

    public Mono<ItemDiff> diff(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        long fromRevision,
        long toRevision
    ) {
        if (itemId == null) {
            return itemNotFound();
        }
        if (fromRevision < 1 || toRevision < 1) {
            return Mono.error(new IllegalArgumentException(
                "PUSH_DATASET_QUERY_REVISION_INVALID"
            ));
        }
        return access(projectId).flatMap(access -> Mono.defer(() ->
            Mono.zip(
                resolve(projectId, datasetId, fromRevision),
                resolve(projectId, datasetId, toRevision)
            ).flatMap(descriptors -> Mono.zip(
                reads.findItemAsOf(
                    projectId,
                    datasetId,
                    itemId,
                    descriptors.getT1().resolvedRevision()
                ).switchIfEmpty(itemNotFound()),
                reads.findItemAsOf(
                    projectId,
                    datasetId,
                    itemId,
                    descriptors.getT2().resolvedRevision()
                ).switchIfEmpty(itemNotFound())
            )).map(items -> diff(
                view(items.getT1(), access.oracleVisible()),
                view(items.getT2(), access.oracleVisible()),
                access.oracleVisible()
            ))
        ));
    }

    public Mono<Facets> facets(PushDatasetItemsQuery query) {
        Objects.requireNonNull(query, "query");
        return access(query.projectId())
            .flatMap(access -> Mono.defer(() -> resolve(
                query.projectId(),
                query.datasetId(),
                query.revision()
            )).flatMap(descriptor -> Flux.fromIterable(facetsFor(
                descriptor,
                access.oracleVisible()
            )).concatMap(facet -> reads.listFacet(
                query,
                descriptor.resolvedRevision(),
                facet,
                access.oracleVisible()
            ).collectList().map(values -> new FacetValues(facet, values)))
                .collectList()
                .map(values -> new Facets(
                    descriptor.resolvedRevision(),
                    query.fingerprint(descriptor.resolvedRevision()),
                    values
                ))));
    }

    public Mono<Neighbors> neighbors(
        PushDatasetItemsQuery query,
        UUID itemId
    ) {
        Objects.requireNonNull(query, "query");
        if (itemId == null) {
            return itemNotFound();
        }
        return access(query.projectId())
            .flatMap(access -> Mono.defer(() -> resolve(
                query.projectId(),
                query.datasetId(),
                query.revision()
            )).flatMap(descriptor -> Mono.defer(() -> reads.findNeighbors(
                query,
                descriptor.resolvedRevision(),
                itemId,
                access.oracleVisible()
            )).switchIfEmpty(itemNotFound())
                .map(ids -> new Neighbors(
                    descriptor.resolvedRevision(),
                    query.fingerprint(descriptor.resolvedRevision()),
                    ids.previousItemId(),
                    ids.nextItemId()
                ))));
    }

    private Mono<Void> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.requireProjectAccess(projectId)
            .then(Mono.defer(() -> permissions.require(
                PUSH_QUALITY_DATASET_READ
            )));
    }

    private Mono<ReadAccess> access(UUID projectId) {
        return authorize(projectId)
            .then(Mono.defer(() -> permissions.can(PUSH_QUALITY_ORACLE_READ)))
            .map(value -> new ReadAccess(Boolean.TRUE.equals(value)));
    }

    private Mono<DatasetRevision> resolve(
        UUID projectId,
        UUID datasetId,
        Long revision
    ) {
        if (datasetId == null) {
            return datasetNotFound();
        }
        Mono<DatasetRevision> read = revision == null
            ? reads.findLatest(projectId, datasetId)
            : revision < 1
                ? Mono.error(new IllegalArgumentException(
                    "PUSH_DATASET_QUERY_REVISION_INVALID"
                ))
                : reads.findAsOf(projectId, datasetId, revision);
        return read.switchIfEmpty(datasetNotFound());
    }

    private static ItemPage page(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        boolean oracleVisible,
        List<ItemRevision> loaded,
        long totalCount
    ) {
        int pageSize = query.pagination().pageSize();
        boolean hasMore = loaded.size() > pageSize;
        List<ItemRevision> retained = loaded.stream().limit(pageSize).toList();
        List<ItemView> items = retained.stream()
            .map(item -> view(item, oracleVisible))
            .toList();
        String nextCursor = hasMore && !retained.isEmpty()
            ? nextCursor(query, resolvedRevision, retained.getLast())
            : null;
        Long offset = query.pagination() instanceof OffsetPage page
            ? (long) page.page() * page.pageSize()
            : null;
        return new ItemPage(
            resolvedRevision,
            query.fingerprint(resolvedRevision),
            items,
            totalCount,
            hasMore,
            nextCursor,
            offset
        );
    }

    private static String nextCursor(
        PushDatasetItemsQuery query,
        long resolvedRevision,
        ItemRevision last
    ) {
        return PushDatasetItemsCursorCodec.encode(
            new PushDatasetItemsCursorCodec.CursorPosition(
                query.fingerprint(resolvedRevision),
                query.sortField(),
                query.sortDirection(),
                sortValue(last, query.sortField()),
                last.itemId()
            )
        );
    }

    private static String sortValue(ItemRevision item, SortField sort) {
        return switch (sort) {
            case UPDATED_AT -> item.createdAt().toString();
            case ITEM_KEY -> item.itemKey() == null
                ? ""
                : item.itemKey().toLowerCase(java.util.Locale.ROOT);
            case LABEL_STATUS -> item.labelStatus();
            case LIFECYCLE -> item.lifecycle();
            case EXPECTED_VERDICT -> item.oraclePayload()
                .path("overallVerdict")
                .asText("");
            case SOURCE_TYPE -> item.sourceType();
        };
    }

    private static CatalogEntry catalogEntry(DatasetCatalogEntry source) {
        DatasetRevision descriptor = source.descriptor();
        return new CatalogEntry(
            descriptor.datasetId(),
            descriptor.resolvedRevision(),
            descriptor.datasetKey(),
            descriptor.name(),
            descriptor.purpose(),
            descriptor.status(),
            source.itemCount(),
            source.updatedAt(),
            "HELD_OUT".equals(descriptor.purpose())
                ? source.targetEvaluatorCode()
                : null,
            "HELD_OUT".equals(descriptor.purpose())
                ? source.anchorEvaluatorVersionId()
                : null
        );
    }

    private static ItemView view(ItemRevision source, boolean oracleVisible) {
        return new ItemView(
            source.itemId(),
            source.itemVersionId(),
            source.resolvedRevision(),
            source.itemKey(),
            source.inputPayload().deepCopy(),
            oracleVisible ? source.oraclePayload().deepCopy() : null,
            oracleVisible,
            slices(source.metadata()),
            source.labelStatus(),
            source.reviewState(),
            source.adjudicationState(),
            source.lifecycle(),
            source.sourceType(),
            source.createdAt()
        );
    }

    private static List<String> slices(JsonNode metadata) {
        if (metadata == null || !metadata.path("slices").isArray()) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        for (JsonNode value : metadata.path("slices")) {
            if (!value.isTextual()) {
                continue;
            }
            String slice = value.textValue();
            if (SLICE_CODE.matcher(slice).matches()) {
                values.add(slice);
            }
            if (values.size() == MAX_RETURNED_SLICES) {
                break;
            }
        }
        return List.copyOf(values);
    }

    private static Set<Facet> facetsFor(
        DatasetRevision descriptor,
        boolean oracleVisible
    ) {
        Set<Facet> result = new LinkedHashSet<>();
        result.add(Facet.LIFECYCLE);
        if (oracleVisible || !"HELD_OUT".equals(descriptor.purpose())) {
            result.add(Facet.LABEL_STATUS);
        }
        result.add(Facet.SOURCE_TYPE);
        result.add(Facet.SLICE);
        if (oracleVisible) {
            result.add(Facet.EXPECTED_VERDICT);
            result.add(Facet.EVALUATOR_CODE);
        }
        return result;
    }

    private static ItemDiff diff(
        ItemView from,
        ItemView to,
        boolean oracleVisible
    ) {
        Set<DiffField> changed = new LinkedHashSet<>();
        if (!from.input().equals(to.input())) {
            changed.add(DiffField.INPUT);
        }
        if (!from.slices().equals(to.slices())) {
            changed.add(DiffField.SLICES);
        }
        if (!from.labelStatus().equals(to.labelStatus())) {
            changed.add(DiffField.LABEL_STATUS);
        }
        if (!from.reviewState().equals(to.reviewState())) {
            changed.add(DiffField.REVIEW_STATE);
        }
        if (!from.adjudicationState().equals(to.adjudicationState())) {
            changed.add(DiffField.ADJUDICATION_STATE);
        }
        if (!from.lifecycle().equals(to.lifecycle())) {
            changed.add(DiffField.LIFECYCLE);
        }
        if (!from.sourceType().equals(to.sourceType())) {
            changed.add(DiffField.SOURCE_TYPE);
        }
        if (oracleVisible && !Objects.equals(from.oracle(), to.oracle())) {
            changed.add(DiffField.ORACLE);
        }
        return new ItemDiff(from, to, Set.copyOf(changed));
    }

    private static <T> Mono<T> datasetNotFound() {
        return Mono.error(new PushQualityFailure(
            NOT_FOUND,
            "PUSH_DATASET_NOT_FOUND"
        ));
    }

    private static <T> Mono<T> itemNotFound() {
        return Mono.error(new PushQualityFailure(
            NOT_FOUND,
            "PUSH_DATASET_ITEM_NOT_FOUND"
        ));
    }

    private record ReadAccess(boolean oracleVisible) {
    }

    public record Catalog(UUID projectId, List<CatalogEntry> entries) {
        public Catalog {
            Objects.requireNonNull(projectId, "projectId");
            entries = List.copyOf(entries);
        }
    }

    public record CatalogEntry(
        UUID datasetId,
        long resolvedRevision,
        String datasetKey,
        String name,
        String purpose,
        String status,
        long itemCount,
        Instant updatedAt,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId
    ) {
    }

    public record Detail(
        DatasetRevision descriptor,
        boolean historical,
        PushDatasetTemporalReadPort.DatasetIdentity identity
    ) {
        public Detail {
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    public record ItemPage(
        long resolvedRevision,
        String queryFingerprint,
        List<ItemView> items,
        long totalCount,
        boolean hasMore,
        String nextCursor,
        Long offset
    ) {
        public ItemPage {
            Objects.requireNonNull(queryFingerprint, "queryFingerprint");
            items = List.copyOf(items);
            if (resolvedRevision < 1 || totalCount < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_ITEM_PAGE_INVALID"
                );
            }
        }
    }

    public record ItemView(
        UUID itemId,
        UUID itemVersionId,
        long resolvedRevision,
        String itemKey,
        JsonNode input,
        JsonNode oracle,
        boolean oracleVisible,
        List<String> slices,
        String labelStatus,
        String reviewState,
        String adjudicationState,
        String lifecycle,
        String sourceType,
        Instant updatedAt
    ) {
        public ItemView {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            Objects.requireNonNull(input, "input");
            slices = List.copyOf(slices);
            Objects.requireNonNull(labelStatus, "labelStatus");
            Objects.requireNonNull(reviewState, "reviewState");
            Objects.requireNonNull(adjudicationState, "adjudicationState");
            Objects.requireNonNull(lifecycle, "lifecycle");
            Objects.requireNonNull(sourceType, "sourceType");
            Objects.requireNonNull(updatedAt, "updatedAt");
            if (oracleVisible != (oracle != null)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_ITEM_ORACLE_VISIBILITY_INVALID"
                );
            }
        }
    }

    public enum DiffField {
        INPUT,
        ORACLE,
        SLICES,
        LABEL_STATUS,
        REVIEW_STATE,
        ADJUDICATION_STATE,
        LIFECYCLE,
        SOURCE_TYPE
    }

    public record ItemDiff(
        ItemView from,
        ItemView to,
        Set<DiffField> changedFields
    ) {
        public ItemDiff {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            changedFields = Set.copyOf(changedFields);
        }
    }

    public record FacetValues(Facet facet, List<FacetCount> values) {
        public FacetValues {
            Objects.requireNonNull(facet, "facet");
            values = List.copyOf(values);
        }
    }

    public record Facets(
        long resolvedRevision,
        String queryFingerprint,
        List<FacetValues> values
    ) {
        public Facets {
            Objects.requireNonNull(queryFingerprint, "queryFingerprint");
            values = List.copyOf(values);
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_FACETS_REVISION_INVALID"
                );
            }
        }
    }

    public record Neighbors(
        long resolvedRevision,
        String queryFingerprint,
        UUID previousItemId,
        UUID nextItemId
    ) {
        public Neighbors {
            Objects.requireNonNull(queryFingerprint, "queryFingerprint");
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_NEIGHBORS_REVISION_INVALID"
                );
            }
        }
    }
}
