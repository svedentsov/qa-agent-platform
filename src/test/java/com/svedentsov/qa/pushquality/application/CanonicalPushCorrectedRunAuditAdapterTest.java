package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.pushquality.infrastructure
        .CanonicalPushCorrectedRunAuditAdapter;
import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CanonicalPushCorrectedRunAuditAdapterTest {

    private static final Instant ADMITTED_AT =
            Instant.parse("2026-07-29T10:15:30Z");

    @Test
    void admittedRunUsesExactReplaySafePrivateMappingAndTrustedActor() {
        AuditOutboxWriter outbox = mock(AuditOutboxWriter.class);
        when(outbox.enqueueProjection(any(), any()))
                .thenReturn(Mono.empty());
        AuditRuntimeSourceReceiptWriter receiptWriter =
                mock(AuditRuntimeSourceReceiptWriter.class);
        when(receiptWriter.registerInCurrentTransaction(any()))
                .thenReturn(Mono.empty());
        TransactionalOperator transactions =
                mock(TransactionalOperator.class);
        when(transactions.transactional(any(Mono.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        PushQualityAuditReceiptBoundary receipts =
                new PushQualityAuditReceiptBoundary(
                        new PlatformPushAuditReceiptAdapter(receiptWriter),
                        transactions
                );
        SecurityContextAccessor security = new SecurityContextAccessor("");
        CanonicalPushCorrectedRunAuditAdapter adapter =
                new CanonicalPushCorrectedRunAuditAdapter(
                        outbox,
                        new AuditTrustedContextResolver(security),
                        receipts
                );
        UUID projectId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID sourceRowId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        RequestIdentity actor = RequestIdentity.authenticated(
                "owner",
                "auth0|owner",
                List.of("USER"),
                List.of(),
                List.of(projectId.toString()),
                List.of()
        );
        PushCorrectedRunAuditPort.Event event =
                new PushCorrectedRunAuditPort.Event(
                        projectId,
                        childRunId,
                        parentRunId,
                        sourceRowId,
                        rowEvaluationId,
                        actor.userId(),
                        ADMITTED_AT
                );

        security.runAs(actor, adapter.correctedRunAdmitted(event))
                .then(security.runAs(
                        actor,
                        adapter.correctedRunAdmitted(event)
                ))
                .block();

        ArgumentCaptor<AuditEventDraft> drafts =
                ArgumentCaptor.forClass(AuditEventDraft.class);
        ArgumentCaptor<TrustedAuditContext> contexts =
                ArgumentCaptor.forClass(TrustedAuditContext.class);
        verify(outbox, times(2)).enqueueProjection(
                drafts.capture(),
                contexts.capture()
        );
        assertThat(drafts.getAllValues()).containsOnly(drafts.getValue());
        AuditEventDraft draft = drafts.getValue();
        assertThat(draft.eventType())
                .isEqualTo("pushquality.corrected_run.admitted");
        assertThat(draft.schemaVersion()).isEqualTo((short) 1);
        assertThat(draft.occurredAt()).isEqualTo(ADMITTED_AT);
        assertThat(draft.outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(draft.reasonCode()).isNull();
        assertThat(draft.diagnosticRef()).isNull();
        assertThat(draft.target().type()).isEqualTo("PUSH_EVALUATION");
        assertThat(draft.target().id()).isEqualTo(childRunId.toString());
        assertThat(draft.source().system()).isEqualTo("pushquality");
        assertThat(draft.source().recordType())
                .isEqualTo("push_corrected_run_input");
        assertThat(draft.source().recordId()).isEqualTo(
                childRunId + ":CORRECTED_RUN_ADMITTED"
        );
        assertThat(draft.source().sequence()).isZero();
        assertThat(draft.source().provenance())
                .isEqualTo(AuditProvenance.NATIVE);
        assertThat(draft.changes()).isEqualTo(List.of());
        assertThat(draft.metadata()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                        "parentRunId", parentRunId.toString(),
                        "sourceRowId", sourceRowId.toString(),
                        "rowEvaluationId", rowEvaluationId.toString(),
                        "runType", "ROW_CORRECTION"
                )
        );
        assertThat(draft.metadata().keySet()).noneMatch(key ->
                key.toLowerCase().contains("reason")
                        || key.toLowerCase().contains("content")
                        || key.toLowerCase().contains("user")
                        || key.toLowerCase().contains("idempotency")
                        || key.toLowerCase().contains("artifact")
                        || key.toLowerCase().contains("hash")
        );
        assertThat(contexts.getAllValues()).allSatisfy(context -> {
            assertThat(context.actor().type())
                    .isEqualTo(AuditActorType.HUMAN);
            assertThat(context.actor().id()).isEqualTo(actor.userId());
            assertThat(context.initiator()).isEqualTo(context.actor());
            assertThat(context.scope().projectId()).isEqualTo(projectId);
            assertThat(context.correlation().runId())
                    .isEqualTo(childRunId);
            assertThat(context.correlation().parentRunId())
                    .isEqualTo(parentRunId);
        });

        ArgumentCaptor<AuditRuntimeSourceReceipt> runtimeReceipts =
                ArgumentCaptor.forClass(AuditRuntimeSourceReceipt.class);
        verify(receiptWriter, times(2))
                .registerInCurrentTransaction(runtimeReceipts.capture());
        assertThat(runtimeReceipts.getAllValues())
                .containsOnly(new AuditRuntimeSourceReceipt(
                        PushQualityAuditReceiptBoundary.PRODUCER_ID,
                        "pushquality.corrected_run.admitted",
                        ADMITTED_AT,
                        PushQualityAuditReceiptBoundary.SOURCE_SYSTEM,
                        "push_corrected_run_input",
                        childRunId + ":CORRECTED_RUN_ADMITTED",
                        PushQualityAuditReceiptBoundary.SOURCE_SEQUENCE
                ));
    }
}
