package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.infrastructure.LegacyAgentExecutionAuditProjectionRow;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class LegacyAgentExecutionAuditEventMapperTest {

    private final LegacyAgentExecutionAuditEventMapper mapper =
            new LegacyAgentExecutionAuditEventMapper(
                    new AuditTrustedContextResolver(new SecurityContextAccessor(""))
            );

    @Test
    void mapsOnlySafeTerminalCoordinatesAndDoesNotTrustLegacyInitiator() {
        UUID id = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        LegacyAgentExecutionAuditProjectionRow row = new LegacyAgentExecutionAuditProjectionRow(
                id, "private user@example.test\nforged", executionId, projectId, null,
                "FAILURE", Instant.parse("2026-07-16T10:00:00Z"),
                Instant.parse("2026-07-16T10:01:00Z"),
                Instant.parse("2026-07-16T10:00:00Z")
        );

        AgentRuntimeAuditProjection projection = mapper.map(row);

        assertThat(projection.draft().eventType()).isEqualTo("agent.run.failed");
        assertThat(projection.draft().outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(projection.draft().source().provenance())
                .isEqualTo(AuditProvenance.LEGACY_UNVERIFIED);
        assertThat(projection.draft().toString())
                .doesNotContain("private user@example.test", "forged", "summary", "payload");
        assertThat(projection.trustedContext().actor().type()).isEqualTo(AuditActorType.AGENT);
        assertThat(projection.trustedContext().actor().id()).startsWith("legacy-agent-sha256:");
        assertThat(projection.trustedContext().initiator().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(projection.trustedContext().correlation().runId()).isEqualTo(id);
        assertThat(projection.trustedContext().correlation().executionId()).isEqualTo(executionId);
        assertThatCode(() -> new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(), "test"
        ).materializeProjection(
                projection.draft(), projection.trustedContext()
        )).doesNotThrowAnyException();
    }

    @Test
    void preservesSuccessAsCompletedWithoutInventingFailure() {
        UUID id = UUID.randomUUID();
        AgentRuntimeAuditProjection projection = mapper.map(
                new LegacyAgentExecutionAuditProjectionRow(
                        id, "test-case-generator", null, null, null,
                        "SUCCESS", Instant.parse("2026-07-16T10:00:00Z"), null,
                        Instant.parse("2026-07-16T10:00:00Z")
                )
        );

        assertThat(projection.draft().eventType()).isEqualTo("agent.run.completed");
        assertThat(projection.draft().outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(projection.draft().reasonCode()).isNull();
        assertThat(projection.trustedContext().actor().id()).isEqualTo("test-case-generator");
    }
}
