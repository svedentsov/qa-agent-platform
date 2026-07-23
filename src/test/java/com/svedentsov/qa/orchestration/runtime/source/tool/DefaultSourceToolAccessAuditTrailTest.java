package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultSourceToolAccessAuditTrailTest {

    @Test
    void emitsCorrelatedProtectedSourceForbiddenDecision() {
        AuditOutboxWriter writer = mock(AuditOutboxWriter.class);
        AuditTrustedContextResolver resolver = mock(AuditTrustedContextResolver.class);
        TrustedAuditContext context = mock(TrustedAuditContext.class);
        when(resolver.currentIdentity(any(), any(), any(), any())).thenReturn(Mono.just(context));
        when(writer.enqueue(any(), any())).thenReturn(Mono.empty());
        DefaultSourceToolAccessAuditTrail trail = new DefaultSourceToolAccessAuditTrail(writer, resolver);
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID sourceId = UUID.randomUUID();

        StepVerifier.create(trail.sourceReadDenied(SourceToolName.SOURCE_SEARCH, correlation, sourceId))
                .verifyComplete();

        ArgumentCaptor<AuditEventDraft> draft = ArgumentCaptor.forClass(AuditEventDraft.class);
        verify(writer).enqueue(draft.capture(), org.mockito.ArgumentMatchers.same(context));
        assertThat(draft.getValue().eventType()).isEqualTo("authorization.request.denied");
        assertThat(draft.getValue().reasonCode()).isEqualTo("SOURCE_FORBIDDEN");
        assertThat(draft.getValue().target().id()).isEqualTo(sourceId.toString());
        assertThat(draft.getValue().source().recordId()).isEqualTo(correlation.toolCallId().toString());
        assertThat(draft.getValue().metadata())
                .containsEntry("policyCode", "SOURCE_RUNTIME_ACL_RECHECK")
                .containsEntry("toolName", "source_search");
    }

    @Test
    void skipsUncorrelatedDenial() {
        DefaultSourceToolAccessAuditTrail trail = new DefaultSourceToolAccessAuditTrail(
                mock(AuditOutboxWriter.class),
                mock(AuditTrustedContextResolver.class)
        );

        StepVerifier.create(trail.sourceReadDenied(SourceToolName.SOURCE_READ, null, UUID.randomUUID()))
                .verifyComplete();
    }

    private AgentRuntimeCorrelationIds correlation() {
        UUID session = UUID.randomUUID();
        AgentRuntimeCorrelationIds base = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(session),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.ExecutionId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.WorkspaceId(UUID.randomUUID())
        );
        return base.withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(UUID.randomUUID()));
    }
}
