package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditDataClassification;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.infrastructure.AssistantTurnAuditProjectionRow;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantTurnAuditEventMapperTest {

    private static final Instant NOW = Instant.parse("2026-07-18T00:05:06Z");

    @Test
    void mapsCapturedFailureToRestrictedCanonicalEventWithStableCoordinates() {
        AssistantTurnAuditEventMapper mapper = new AssistantTurnAuditEventMapper(
                new AuditTrustedContextResolver(new SecurityContextAccessor(""))
        );
        AssistantTurnAuditProjection projection = mapper.map(row(Map.of(
                "component", "assistant-event-stream",
                "diagnosticAvailable", true,
                "captureStatus", "CAPTURED",
                "retryable", false,
                "errorCode", "INTERNAL_FAILURE",
                "failureType", "java.lang.IllegalStateException",
                "rootCauseType", "java.lang.IllegalArgumentException",
                "failureOrigin", "com.svedentsov.qa.Chat.send(Chat.java:42)",
                "stackFrames", List.of("com.svedentsov.qa.Chat.send(Chat.java:42)"),
                "causeChain", List.of(Map.of("type", "java.lang.IllegalArgumentException"))
        )));

        assertThat(projection.draft().eventType()).isEqualTo("assistant.turn.failed");
        assertThat(projection.draft().outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(projection.draft().source().system()).isEqualTo("assistant-runtime");
        assertThat(projection.draft().source().recordType()).isEqualTo("assistant_turn_event_journal");
        assertThat(projection.trustedContext().correlation().sessionId()).isEqualTo(uuid(3));
        assertThat(projection.trustedContext().correlation().turnId()).isEqualTo(uuid(2));
        assertThat(projection.trustedContext().correlation().runId()).isEqualTo(uuid(2));
        assertThat(projection.trustedContext().actor().id()).isEqualTo("assistant-orchestrator");
        assertThat(projection.trustedContext().initiator().id()).isEqualTo(uuid(4).toString());
        assertThat(AuditEventCatalog.require("assistant.turn.failed").dataClassification())
                .isEqualTo(AuditDataClassification.RESTRICTED);

        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(),
                "test",
                Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC),
                () -> uuid(99)
        );
        var event = factory.materializeProjection(projection.draft(), projection.trustedContext());
        assertThat(event.metadata()).containsEntry("failureType", "java.lang.IllegalStateException");
        assertThat(factory.serialize(event)).doesNotContain("prompt", "answer", "response");
    }

    @Test
    void marksHistoricalFailureWithoutTechnicalDiagnostics() {
        AssistantTurnAuditEventMapper mapper = new AssistantTurnAuditEventMapper(
                new AuditTrustedContextResolver(new SecurityContextAccessor(""))
        );

        AssistantTurnAuditProjection projection = mapper.map(row(Map.of()));

        assertThat(projection.draft().metadata())
                .containsEntry("diagnosticAvailable", false)
                .containsEntry("captureStatus", "SOURCE_VERSION_DID_NOT_CAPTURE_THROWABLE")
                .containsEntry("errorCode", "INTERNAL_FAILURE");
    }

    @Test
    void usesProtectedSourceFailureAsRestrictedReasonCode() {
        AssistantTurnAuditEventMapper mapper = new AssistantTurnAuditEventMapper(
                new AuditTrustedContextResolver(new SecurityContextAccessor(""))
        );

        AssistantTurnAuditProjection projection = mapper.map(row(Map.of(
                "errorCode", "INTEGRITY_FAILURE",
                "failureCode", "SOURCE_FORBIDDEN",
                "sourceReference", "cca63cdb-…17d4ea",
                "diagnosticAvailable", true,
                "captureStatus", "CAPTURED"
        )));

        assertThat(projection.draft().reasonCode()).isEqualTo("SOURCE_FORBIDDEN");
        assertThat(projection.draft().metadata())
                .containsEntry("errorCode", "INTEGRITY_FAILURE")
                .containsEntry("failureCode", "SOURCE_FORBIDDEN")
                .containsEntry("sourceReference", "cca63cdb-…17d4ea");
        assertThat(projection.trustedContext().correlation().turnId()).isEqualTo(uuid(2));

        AuditEventFactory factory = new AuditEventFactory(
                new ObjectMapper().findAndRegisterModules(),
                "test",
                Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC),
                () -> uuid(98)
        );
        var event = factory.materializeProjection(projection.draft(), projection.trustedContext());
        assertThat(event.reasonCode()).isEqualTo("SOURCE_FORBIDDEN");
        assertThat(event.correlation().turnId()).isEqualTo(uuid(2));
    }

    private AssistantTurnAuditProjectionRow row(Map<String, Object> diagnostics) {
        return new AssistantTurnAuditProjectionRow(
                uuid(1), uuid(2), uuid(2), uuid(3), 0,
                uuid(4).toString(), "REAL", "FAILED", "INTERNAL_FAILURE",
                "Assistant execution failed.", "assistant-stream-test", diagnostics, NOW
        );
    }

    private static UUID uuid(long suffix) {
        return UUID.fromString("00000000-0000-4000-8000-%012d".formatted(suffix));
    }
}
