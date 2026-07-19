package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AgentOpsAuditProjectionRow;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentOpsCanonicalAuditMapperTest {

    private final AgentOpsCanonicalAuditMapper mapper = new AgentOpsCanonicalAuditMapper(
            new AuditTrustedContextResolver(new SecurityContextAccessor(""))
    );

    @Test
    void mapsOnlyApprovedActionsAndNeverLegacyDetailsOrActorText() {
        UUID sourceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentOpsAuditProjectionRow source = new AgentOpsAuditProjectionRow(
                sourceId, projectId, "agentops_run", runId, "run_failed",
                Instant.parse("2026-07-16T12:00:00Z")
        );

        var projection = mapper.mapLegacy(source).orElseThrow();

        assertThat(projection.draft().eventType()).isEqualTo("agent.run.failed");
        assertThat(projection.draft().source().provenance()).isEqualTo(AuditProvenance.LEGACY_UNVERIFIED);
        assertThat(projection.draft().source().recordId()).isEqualTo(sourceId.toString());
        assertThat(projection.draft().metadata()).containsOnlyKeys("agentLevel");
        assertThat(projection.draft().toString()).doesNotContain("details", "comment", "payload");
        assertThat(projection.trustedContext().actor().type()).isEqualTo(AuditActorType.AGENT);
        assertThat(projection.trustedContext().initiator().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(projection.trustedContext().scope().projectId()).isEqualTo(projectId);
        assertThat(projection.trustedContext().correlation().runId()).isEqualTo(runId);

        assertThat(mapper.mapLegacy(new AgentOpsAuditProjectionRow(
                UUID.randomUUID(), projectId, "metric", UUID.randomUUID(), "updated",
                Instant.parse("2026-07-16T12:00:00Z")
        ))).isEmpty();
    }

    @Test
    void nativeMappingUsesTrustedRequestActorAsInitiator() {
        UUID approvalId = UUID.randomUUID();
        AgentOpsAuditProjectionRow source = new AgentOpsAuditProjectionRow(
                UUID.randomUUID(), null, "approval", approvalId, "approval_approved",
                Instant.parse("2026-07-16T12:00:00Z")
        );
        TrustedAuditContext request = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "user-1", null),
                null, null, null, "session", null, null, null,
                AuditResourceScope.instance(), com.svedentsov.qa.audit.domain.AuditCorrelation.empty()
        );

        var projection = mapper.mapNative(source, request).orElseThrow();

        assertThat(projection.draft().eventType()).isEqualTo("agent.approval.approved");
        assertThat(projection.draft().metadata()).containsEntry("approvalId", approvalId.toString());
        assertThat(projection.trustedContext().initiator().id()).isEqualTo("user-1");
        assertThat(projection.trustedContext().correlation().toolCallId()).isEqualTo(approvalId);
    }
}
