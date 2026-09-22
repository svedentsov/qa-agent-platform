package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetReadServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "23000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "23000000-0000-4000-8000-000000000002"
    );
    private static final UUID ITEM_A = UUID.fromString(
        "23000000-0000-4000-8000-000000000003"
    );
    private static final UUID ITEM_B = UUID.fromString(
        "23000000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse("2026-09-23T00:00:00Z");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushDatasetTemporalReadPort reads;
    private PushDatasetReadService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        reads = mock(PushDatasetTemporalReadPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("reader-id", Optional.of("reader"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(permissions.can(PUSH_QUALITY_ORACLE_READ)).thenReturn(Mono.just(false));
        service = new PushDatasetReadService(projects, permissions, reads);
    }

    @Test
    void catalogDetailAndRevisionHistoryUseTheExactScopedTemporalBoundary() {
        DatasetRevision current = descriptor(7, "REGRESSION");
        DatasetCatalogEntry catalogEntry = new DatasetCatalogEntry(
            current, NOW, 2, null, null
        );
        DatasetRevisionSummary revision = new DatasetRevisionSummary(
            current.descriptorVersionId(),
            7,
            7,
            null,
            "DRAFT",
            "UPDATE",
            NOW
        );
        when(reads.listCatalog(PROJECT_ID)).thenReturn(Flux.just(catalogEntry));
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(current));
        when(reads.findIdentity(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(
            new DatasetIdentity(null, null)
        ));
        when(reads.listRevisions(PROJECT_ID, DATASET_ID)).thenReturn(
            Flux.just(revision)
        );

        StepVerifier.create(service.catalog(PROJECT_ID))
            .assertNext(catalog -> {
                assertThat(catalog.entries()).hasSize(1);
                assertThat(catalog.entries().getFirst().resolvedRevision())
                    .isEqualTo(7);
            })
            .verifyComplete();
        StepVerifier.create(service.detail(PROJECT_ID, DATASET_ID, null))
            .assertNext(detail -> {
                assertThat(detail.historical()).isFalse();
                assertThat(detail.descriptor().resolvedRevision()).isEqualTo(7);
                assertThat(detail.identity().targetEvaluatorCode()).isNull();
                assertThat(detail.identity().anchorEvaluatorVersionId()).isNull();
            })
            .verifyComplete();
        StepVerifier.create(service.revisions(PROJECT_ID, DATASET_ID))
            .expectNext(revision)
            .verifyComplete();

        verify(permissions, times(3)).require(PUSH_QUALITY_DATASET_READ);
    }

    @Test
    void catalogAndDetailExposeThePersistedHeldOutTargetIdentity() {
        DatasetRevision heldOut = descriptor(3, "HELD_OUT");
        UUID anchorVersionId = UUID.fromString(
            "23000000-0000-4000-8000-000000000011"
        );
        DatasetIdentity identity = new DatasetIdentity(
            "TOV_LETTER_YO", anchorVersionId
        );
        when(reads.listCatalog(PROJECT_ID)).thenReturn(Flux.just(
            new DatasetCatalogEntry(heldOut, NOW, 1,
                identity.targetEvaluatorCode(),
                identity.anchorEvaluatorVersionId())
        ));
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(heldOut)
        );
        when(reads.findIdentity(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(identity)
        );

        StepVerifier.create(service.catalog(PROJECT_ID))
            .assertNext(catalog -> {
                assertThat(catalog.entries().getFirst().targetEvaluatorCode())
                    .isEqualTo("TOV_LETTER_YO");
                assertThat(catalog.entries().getFirst().anchorEvaluatorVersionId())
                    .isEqualTo(anchorVersionId);
            })
            .verifyComplete();
        StepVerifier.create(service.detail(PROJECT_ID, DATASET_ID, null))
            .assertNext(detail -> assertThat(detail.identity()).isEqualTo(identity))
            .verifyComplete();
    }

    @Test
    void itemPageIsBoundedAndOracleIsRedactedBeforeItLeavesTheService() {
        DatasetRevision current = descriptor(7, "REGRESSION");
        PushDatasetItemsQuery query = query(new OffsetPage(0, 1));
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(current));
        when(reads.listItems(query, 7, false)).thenReturn(
            Flux.just(item(ITEM_A, 7, "PASS"), item(ITEM_B, 7, "WARN"))
        );
        when(reads.countItems(query, 7, false)).thenReturn(Mono.just(2L));

        StepVerifier.create(service.items(query))
            .assertNext(page -> {
                assertThat(page.resolvedRevision()).isEqualTo(7);
                assertThat(page.totalCount()).isEqualTo(2);
                assertThat(page.items()).hasSize(1);
                assertThat(page.hasMore()).isTrue();
                assertThat(page.nextCursor()).isNotBlank();
                assertThat(page.items().getFirst().oracleVisible()).isFalse();
                assertThat(page.items().getFirst().oracle()).isNull();
            })
            .verifyComplete();

        InOrder order = inOrder(projects, permissions, reads);
        order.verify(projects).requireProjectAccess(PROJECT_ID);
        order.verify(permissions).require(PUSH_QUALITY_DATASET_READ);
        order.verify(permissions).can(PUSH_QUALITY_ORACLE_READ);
        order.verify(reads).findLatest(PROJECT_ID, DATASET_ID);
        order.verify(reads).listItems(query, 7, false);
    }

    @Test
    void diffDoesNotCreateAnOracleChangeSideChannelForAReaderWithoutOracleAccess() {
        DatasetRevision from = descriptor(4, "REGRESSION");
        DatasetRevision to = descriptor(5, "REGRESSION");
        when(reads.findAsOf(PROJECT_ID, DATASET_ID, 4)).thenReturn(Mono.just(from));
        when(reads.findAsOf(PROJECT_ID, DATASET_ID, 5)).thenReturn(Mono.just(to));
        when(reads.findItemAsOf(PROJECT_ID, DATASET_ID, ITEM_A, 4)).thenReturn(
            Mono.just(item(ITEM_A, 4, "PASS"))
        );
        when(reads.findItemAsOf(PROJECT_ID, DATASET_ID, ITEM_A, 5)).thenReturn(
            Mono.just(item(ITEM_A, 5, "WARN"))
        );

        StepVerifier.create(service.diff(PROJECT_ID, DATASET_ID, ITEM_A, 4, 5))
            .assertNext(diff -> {
                assertThat(diff.changedFields()).isEmpty();
                assertThat(diff.from().oracle()).isNull();
                assertThat(diff.to().oracle()).isNull();
            })
            .verifyComplete();
    }

    @Test
    void heldOutFacetsOmitLabelAndOracleDistributionsWithoutTheOracleCapability() {
        DatasetRevision heldOut = descriptor(7, "HELD_OUT");
        PushDatasetItemsQuery query = query(new OffsetPage(0, 25));
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(heldOut));
        when(reads.listFacet(
            eq(query),
            eq(7L),
            any(Facet.class),
            eq(false)
        )).thenReturn(Flux.empty());

        StepVerifier.create(service.facets(query))
            .assertNext(facets -> assertThat(facets.values())
                .extracting(value -> value.facet())
                .containsExactly(
                    Facet.LIFECYCLE,
                    Facet.SOURCE_TYPE,
                    Facet.SLICE
                ))
            .verifyComplete();

        verify(reads, never()).listFacet(
            any(),
            anyLong(),
            eq(Facet.LABEL_STATUS),
            anyBoolean()
        );
        verify(reads, never()).listFacet(
            any(),
            anyLong(),
            eq(Facet.EXPECTED_VERDICT),
            anyBoolean()
        );
        verify(reads, never()).listFacet(
            any(),
            anyLong(),
            eq(Facet.EVALUATOR_CODE),
            anyBoolean()
        );
    }

    @Test
    void neighboursCarryTheSameResolvedRevisionAndFingerprintAsTheSelection() {
        DatasetRevision current = descriptor(7, "REGRESSION");
        PushDatasetItemsQuery query = query(new OffsetPage(0, 25));
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(Mono.just(current));
        when(reads.findNeighbors(query, 7, ITEM_A, false)).thenReturn(
            Mono.just(new NeighborIds(null, ITEM_B))
        );

        StepVerifier.create(service.neighbors(query, ITEM_A))
            .assertNext(neighbors -> {
                assertThat(neighbors.resolvedRevision()).isEqualTo(7);
                assertThat(neighbors.queryFingerprint())
                    .isEqualTo(query.fingerprint(7));
                assertThat(neighbors.previousItemId()).isNull();
                assertThat(neighbors.nextItemId()).isEqualTo(ITEM_B);
            })
            .verifyComplete();
    }

    @Test
    void scopeFailurePreventsAllTemporalRepositoryReads() {
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.error(new IllegalStateException("scope denied"))
        );
        PushDatasetItemsQuery query = query(new OffsetPage(0, 25));

        StepVerifier.create(service.items(query))
            .expectError(IllegalStateException.class)
            .verify();

        verifyNoInteractions(reads);
        verify(permissions, never()).require(PUSH_QUALITY_DATASET_READ);
    }

    private static PushDatasetItemsQuery query(
        PushDatasetItemsQuery.Pagination pagination
    ) {
        return new PushDatasetItemsQuery(
            PROJECT_ID,
            DATASET_ID,
            null,
            null,
            java.util.Set.of(),
            java.util.Set.of(),
            java.util.Set.of(),
            java.util.Set.of(),
            java.util.Set.of(),
            java.util.Set.of(),
            null,
            null,
            PushDatasetItemsQuery.SortField.UPDATED_AT,
            PushDatasetItemsQuery.SortDirection.DESC,
            pagination,
            PushDatasetItemsQuery.Selection.matching()
        );
    }

    private static DatasetRevision descriptor(long revision, String purpose) {
        PushDatasetTemporalReadPort.SchemaReference schema =
            new PushDatasetTemporalReadPort.SchemaReference(
                "schema",
                1,
                "a".repeat(64)
            );
        return new DatasetRevision(
            PROJECT_ID,
            DATASET_ID,
            UUID.fromString("23000000-0000-4000-8000-000000000010"),
            revision,
            "dataset-key",
            "Dataset",
            "",
            purpose,
            "DRAFT",
            "ACTIVE",
            "PUSH_MESSAGE_EVALUATOR",
            1,
            schema,
            schema,
            schema,
            schema,
            MAPPER.createObjectNode(),
            MAPPER.createObjectNode(),
            MAPPER.createObjectNode()
        );
    }

    private static ItemRevision item(
        UUID itemId,
        long revision,
        String verdict
    ) {
        ObjectNode input = MAPPER.createObjectNode().put("field", "value");
        ObjectNode oracle = MAPPER.createObjectNode().put(
            "overallVerdict",
            verdict
        );
        ObjectNode metadata = MAPPER.createObjectNode();
        metadata.putArray("slices").add("slice-a");
        return new ItemRevision(
            itemId,
            UUID.nameUUIDFromBytes((itemId + ":" + revision).getBytes()),
            revision,
            "item-key",
            input,
            oracle,
            metadata,
            "LABELED",
            "PENDING",
            "PENDING",
            "ACTIVE",
            "MANUAL",
            NOW,
            "a".repeat(64),
            "b".repeat(64)
        );
    }
}
