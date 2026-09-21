package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditScopeType;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.port.audit.PushAuditReceipt;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ReadyManifestPublication;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.RevisionMutation;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Writes immutable dataset-mutation facts to canonical Audit without test values. */
@Component
public final class CanonicalPushDatasetAuditAdapter implements PushDatasetAuditPort {

    private final AuditOutboxWriter outbox;
    private final AuditTrustedContextResolver contexts;
    private final PushQualityAuditReceiptBoundary receipts;

    public CanonicalPushDatasetAuditAdapter(
        AuditOutboxWriter outbox,
        AuditTrustedContextResolver contexts,
        PushQualityAuditReceiptBoundary receipts
    ) {
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.contexts = Objects.requireNonNull(contexts, "contexts");
        this.receipts = Objects.requireNonNull(receipts, "receipts");
    }

    @Override
    public Mono<Void> write(Mutation mutation) {
        Objects.requireNonNull(mutation, "mutation");
        AuditResourceScope scope = new AuditResourceScope(
            AuditScopeType.PROJECT, mutation.projectId().toString(), null, mutation.projectId()
        );
        PushQualityAuditReceiptBoundary.Event event = event(mutation);
        java.util.UUID sourceId = sourceId(mutation, event);
        var receipt = PushQualityAuditReceiptBoundary.receipt(
            event, sourceId, mutation.occurredAt()
        );
        return contexts.currentIdentity(scope, AuditCorrelation.empty(), null, null)
            .flatMap(context -> receipts.registerInCurrentTransaction(
                    event, sourceId, mutation.occurredAt()
                )
                .then(outbox.enqueueProjection(draft(mutation, receipt), context)));
    }

    private static AuditEventDraft draft(
        Mutation mutation,
        PushAuditReceipt receipt
    ) {
        String targetType;
        Map<String, Object> metadata;
        if (mutation instanceof DatasetMutation dataset) {
            targetType = "PUSH_DATASET";
            metadata = Map.of(
                "operation", dataset.operation().name(),
                "purpose", dataset.purpose().name(),
                "status", dataset.status().name(),
                "revision", dataset.revision()
            );
        } else if (mutation instanceof ItemMutation item) {
            targetType = "PUSH_DATASET_ITEM";
            metadata = Map.of(
                "operation", item.operation().name(),
                "datasetId", item.datasetId().toString(),
                "labelStatus", item.labelStatus().name(),
                "lifecycle", item.lifecycle().name(),
                "revision", item.revision()
            );
        } else if (mutation instanceof RevisionMutation revision) {
            targetType = "PUSH_DATASET_REVISION";
            metadata = Map.of(
                "datasetId", revision.datasetId().toString(),
                "revisionNumber", revision.revisionNumber(),
                "datasetRevision", revision.datasetRevision(),
                "purpose", revision.purpose().name(),
                "itemCount", revision.itemCount()
            );
        } else if (mutation instanceof ReadyManifestPublication publication) {
            targetType = "PUSH_DATASET_READY_MANIFEST";
            metadata = Map.of(
                "datasetId", publication.datasetId().toString(),
                "revision", publication.revision(),
                "purpose", publication.purpose().name(),
                "manifestSha256", publication.manifestSha256(),
                "itemCount", publication.itemCount()
            );
        } else {
            throw new IllegalArgumentException("Unsupported dataset audit mutation");
        }
        return new AuditEventDraft(
            receipt.expectedEventType(),
            (short) 1,
            mutation.occurredAt(),
            AuditOutcome.SUCCESS,
            null,
            null,
            new AuditTarget(targetType, mutation.targetId().toString(), null),
            new AuditSource(
                receipt.sourceSystem(),
                receipt.sourceRecordType(),
                receipt.sourceRecordId(),
                receipt.sourceSequence(),
                AuditProvenance.NATIVE
            ),
            List.of(),
            metadata
        );
    }

    private static PushQualityAuditReceiptBoundary.Event event(Mutation mutation) {
        if (mutation instanceof DatasetMutation dataset) {
            return switch (dataset.operation()) {
                case CREATED -> PushQualityAuditReceiptBoundary.Event.DATASET_CREATED;
                case UPDATED -> PushQualityAuditReceiptBoundary.Event.DATASET_UPDATED;
                case ARCHIVED -> PushQualityAuditReceiptBoundary.Event.DATASET_ARCHIVED;
                case RESTORED -> PushQualityAuditReceiptBoundary.Event.DATASET_RESTORED;
                case DELETED -> PushQualityAuditReceiptBoundary.Event.DATASET_DELETED;
                case LABELED, REVIEWED, ADJUDICATED, PUBLISHED -> throw new IllegalArgumentException(
                    "Dataset audit operation must not be an item review operation"
                );
            };
        }
        if (mutation instanceof ItemMutation item) {
            return switch (item.operation()) {
                case CREATED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_CREATED;
                case UPDATED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_UPDATED;
                case ARCHIVED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_ARCHIVED;
                case RESTORED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_RESTORED;
                case DELETED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_DELETED;
                case LABELED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_LABELED;
                case REVIEWED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_REVIEWED;
                case ADJUDICATED -> PushQualityAuditReceiptBoundary.Event.DATASET_ITEM_ADJUDICATED;
                case PUBLISHED -> throw new IllegalArgumentException(
                    "Item audit operation must not be a manifest publication"
                );
            };
        }
        if (mutation instanceof ReadyManifestPublication) {
            return PushQualityAuditReceiptBoundary.Event.DATASET_READY_PUBLISHED;
        }
        if (mutation instanceof RevisionMutation revision
            && revision.operation() == PushDatasetAuditPort.Operation.CREATED) {
            return PushQualityAuditReceiptBoundary.Event.DATASET_REVISION_CREATED;
        }
        throw new IllegalArgumentException("Unsupported dataset audit mutation");
    }

    private static java.util.UUID sourceId(
        Mutation mutation,
        PushQualityAuditReceiptBoundary.Event event
    ) {
        if (mutation instanceof RevisionMutation
            || mutation instanceof ReadyManifestPublication) {
            return mutation.targetId();
        }
        return PushStableIds.forFact(
            mutation.targetId(),
            "push-dataset-mutation-audit",
            event.name() + ":" + mutation.revision()
        );
    }
}
