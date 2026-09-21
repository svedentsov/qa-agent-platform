package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.DatasetMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ItemMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.Operation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ReadyManifestPublication;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CanonicalPushDatasetAuditAdapterTest {

    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID DATASET = UUID.randomUUID();
    private static final UUID ITEM = UUID.randomUUID();
    private static final Instant OCCURRED_AT = Instant.parse("2026-09-20T14:00:00Z");

    private AuditOutboxWriter outbox;
    private PushQualityAuditReceiptBoundary receipts;
    private CanonicalPushDatasetAuditAdapter adapter;

    @BeforeEach
    void setUp() {
        outbox = mock(AuditOutboxWriter.class);
        receipts = mock(PushQualityAuditReceiptBoundary.class);
        AuditTrustedContextResolver contexts = mock(AuditTrustedContextResolver.class);
        TrustedAuditContext context = new TrustedAuditContext(
            new AuditPrincipal(AuditActorType.HUMAN, "dataset-editor", null),
            null, null, null, "authenticated", null, null, null,
            new AuditResourceScope(AuditScopeType.PROJECT, PROJECT.toString(), null, PROJECT),
            AuditCorrelation.empty()
        );
        when(contexts.currentIdentity(any(AuditResourceScope.class), any(AuditCorrelation.class), isNull(), isNull()))
            .thenReturn(Mono.just(context));
        when(outbox.enqueueProjection(any(AuditEventDraft.class), any(TrustedAuditContext.class)))
            .thenReturn(Mono.empty());
        when(receipts.registerInCurrentTransaction(any(), any(), any())).thenReturn(Mono.empty());
        adapter = new CanonicalPushDatasetAuditAdapter(outbox, contexts, receipts);
    }

    @Test
    void writesDatasetFactsWithoutDatasetContent() {
        adapter.write(new DatasetMutation(
            PROJECT, DATASET, DatasetPurpose.REGRESSION, DatasetStatus.ACTIVE,
            7, Operation.UPDATED, OCCURRED_AT
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(outbox).enqueueProjection(draft.capture(), any(TrustedAuditContext.class));
        assertThat(draft.getValue().eventType()).isEqualTo("pushquality.dataset.updated");
        assertThat(draft.getValue().target().type()).isEqualTo("PUSH_DATASET");
        assertThat(draft.getValue().target().id()).isEqualTo(DATASET.toString());
        assertThat(draft.getValue().source().recordType()).isEqualTo("push_dataset_mutation");
        assertThat(draft.getValue().source().recordId()).matches(
            "[0-9a-f-]{36}:DATASET_UPDATED"
        );
        assertThat(draft.getValue().metadata()).containsExactlyInAnyOrderEntriesOf(Map.of(
            "operation", "UPDATED", "purpose", "REGRESSION", "status", "ACTIVE", "revision", 7L
        ));
        assertThat(draft.getValue().metadata()).doesNotContainKeys(
            "name", "description", "input", "oracle", "prompt", "response"
        );
        verify(receipts).registerInCurrentTransaction(
            eq(PushQualityAuditReceiptBoundary.Event.DATASET_UPDATED), any(), eq(OCCURRED_AT)
        );
    }

    @Test
    void writesItemFactsWithoutInputOrOracle() {
        adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.LABELED, ItemLifecycle.ARCHIVED,
            11, Operation.ARCHIVED, OCCURRED_AT
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(outbox).enqueueProjection(draft.capture(), any(TrustedAuditContext.class));
        assertThat(draft.getValue().eventType()).isEqualTo("pushquality.dataset.item.archived");
        assertThat(draft.getValue().target().type()).isEqualTo("PUSH_DATASET_ITEM");
        assertThat(draft.getValue().target().id()).isEqualTo(ITEM.toString());
        assertThat(draft.getValue().source().recordType()).isEqualTo("push_dataset_mutation");
        assertThat(draft.getValue().source().recordId()).matches(
            "[0-9a-f-]{36}:DATASET_ITEM_ARCHIVED"
        );
        assertThat(draft.getValue().metadata()).containsExactlyInAnyOrderEntriesOf(Map.of(
            "operation", "ARCHIVED", "datasetId", DATASET.toString(),
            "labelStatus", "LABELED", "lifecycle", "ARCHIVED", "revision", 11L
        ));
        assertThat(draft.getValue().metadata()).doesNotContainKeys(
            "name", "input", "oracle", "title", "body", "prompt", "response"
        );
        verify(receipts).registerInCurrentTransaction(
            eq(PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_ARCHIVED), any(), eq(OCCURRED_AT)
        );
    }

    @Test
    void writesRestoredAndDeletedLifecycleFactsWithoutContent() {
        adapter.write(new DatasetMutation(
            PROJECT, DATASET, DatasetPurpose.REGRESSION, DatasetStatus.ACTIVE,
            12, Operation.RESTORED, OCCURRED_AT
        )).then(adapter.write(new DatasetMutation(
            PROJECT, DATASET, DatasetPurpose.REGRESSION, DatasetStatus.DELETED,
            13, Operation.DELETED, OCCURRED_AT
        ))).then(adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.LABELED, ItemLifecycle.ACTIVE,
            14, Operation.RESTORED, OCCURRED_AT
        ))).then(adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.LABELED, ItemLifecycle.DELETED,
            15, Operation.DELETED, OCCURRED_AT
        ))).block();

        ArgumentCaptor<AuditEventDraft> drafts = ArgumentCaptor.forClass(
            AuditEventDraft.class
        );
        verify(outbox, times(4)).enqueueProjection(
            drafts.capture(),
            any(TrustedAuditContext.class)
        );
        assertThat(drafts.getAllValues())
            .extracting(AuditEventDraft::eventType)
            .containsExactly(
                "pushquality.dataset.restored",
                "pushquality.dataset.deleted",
                "pushquality.dataset.item.restored",
                "pushquality.dataset.item.deleted"
            );
        assertThat(drafts.getAllValues()).allSatisfy(draft ->
            assertThat(draft.metadata()).doesNotContainKeys(
                "name", "description", "input", "oracle", "title", "body",
                "prompt", "response"
            )
        );
        ArgumentCaptor<PushQualityAuditReceiptBoundary.Event> events =
            ArgumentCaptor.forClass(PushQualityAuditReceiptBoundary.Event.class);
        verify(receipts, times(4)).registerInCurrentTransaction(
            events.capture(),
            any(),
            eq(OCCURRED_AT)
        );
        assertThat(events.getAllValues()).containsExactly(
            PushQualityAuditReceiptBoundary.Event.DATASET_RESTORED,
            PushQualityAuditReceiptBoundary.Event.DATASET_DELETED,
            PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_RESTORED,
            PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_DELETED
        );
    }

    @Test
    void writesLabelReviewAndAdjudicationFactsWithoutContent() {
        adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.LABELED, ItemLifecycle.ACTIVE,
            16, Operation.LABELED, OCCURRED_AT
        )).then(adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.REVIEWED, ItemLifecycle.ACTIVE,
            17, Operation.REVIEWED, OCCURRED_AT
        ))).then(adapter.write(new ItemMutation(
            PROJECT, DATASET, ITEM, LabelStatus.ADJUDICATED, ItemLifecycle.ACTIVE,
            18, Operation.ADJUDICATED, OCCURRED_AT
        ))).block();

        ArgumentCaptor<AuditEventDraft> drafts = ArgumentCaptor.forClass(
            AuditEventDraft.class
        );
        verify(outbox, times(3)).enqueueProjection(
            drafts.capture(),
            any(TrustedAuditContext.class)
        );
        assertThat(drafts.getAllValues())
            .extracting(AuditEventDraft::eventType)
            .containsExactly(
                "pushquality.dataset.item.labeled",
                "pushquality.dataset.item.reviewed",
                "pushquality.dataset.item.adjudicated"
            );
        assertThat(drafts.getAllValues()).allSatisfy(draft ->
            assertThat(draft.metadata()).doesNotContainKeys(
                "input", "oracle", "title", "body", "reason", "prompt",
                "response"
            )
        );
        ArgumentCaptor<PushQualityAuditReceiptBoundary.Event> events =
            ArgumentCaptor.forClass(PushQualityAuditReceiptBoundary.Event.class);
        verify(receipts, times(3)).registerInCurrentTransaction(
            events.capture(),
            any(),
            eq(OCCURRED_AT)
        );
        assertThat(events.getAllValues()).containsExactly(
            PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_LABELED,
            PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_REVIEWED,
            PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_ADJUDICATED
        );
    }

    @Test
    void writesRevisionFactsWithoutSnapshotContent() {
        UUID revision = UUID.randomUUID();
        adapter.write(new com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.RevisionMutation(
            PROJECT, DATASET, revision, 3, 8, DatasetPurpose.HELD_OUT, 17,
            Operation.CREATED, OCCURRED_AT
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(outbox).enqueueProjection(draft.capture(), any(TrustedAuditContext.class));
        assertThat(draft.getValue().eventType()).isEqualTo("pushquality.dataset.revision.created");
        assertThat(draft.getValue().target().type()).isEqualTo("PUSH_DATASET_REVISION");
        assertThat(draft.getValue().target().id()).isEqualTo(revision.toString());
        assertThat(draft.getValue().source().recordType()).isEqualTo("push_dataset_revision");
        assertThat(draft.getValue().source().recordId()).isEqualTo(revision + ":DATASET_REVISION_CREATED");
        assertThat(draft.getValue().metadata()).containsExactlyInAnyOrderEntriesOf(Map.of(
            "datasetId", DATASET.toString(), "revisionNumber", 3L, "datasetRevision", 8L,
            "purpose", "HELD_OUT", "itemCount", 17
        ));
        assertThat(draft.getValue().metadata()).doesNotContainKeys(
            "contentSha256", "input", "oracle", "prompt", "response"
        );
        verify(receipts).registerInCurrentTransaction(
            eq(PushQualityAuditReceiptBoundary.Event.DATASET_REVISION_CREATED), eq(revision), eq(OCCURRED_AT)
        );
    }

    @Test
    void writesImmutableReadyManifestFactWithoutDatasetContent() {
        UUID manifest = UUID.randomUUID();
        adapter.write(new ReadyManifestPublication(
            PROJECT,
            DATASET,
            manifest,
            19,
            DatasetPurpose.REGRESSION,
            "a".repeat(64),
            3,
            OCCURRED_AT
        )).block();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(
            AuditEventDraft.class
        );
        verify(outbox).enqueueProjection(
            draft.capture(),
            any(TrustedAuditContext.class)
        );
        assertThat(draft.getValue().eventType())
            .isEqualTo("pushquality.dataset.ready.published");
        assertThat(draft.getValue().target().type())
            .isEqualTo("PUSH_DATASET_READY_MANIFEST");
        assertThat(draft.getValue().target().id()).isEqualTo(manifest.toString());
        assertThat(draft.getValue().source().recordType())
            .isEqualTo("push_dataset_manifest");
        assertThat(draft.getValue().source().recordId())
            .isEqualTo(manifest + ":DATASET_READY_PUBLISHED");
        assertThat(draft.getValue().metadata()).containsOnlyKeys(
            "datasetId",
            "revision",
            "purpose",
            "manifestSha256",
            "itemCount"
        );
        verify(receipts).registerInCurrentTransaction(
            eq(PushQualityAuditReceiptBoundary.Event.DATASET_READY_PUBLISHED),
            eq(manifest),
            eq(OCCURRED_AT)
        );
    }
}
