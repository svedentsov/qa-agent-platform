package com.svedentsov.qa.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditRedactionStatus;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.AuditValidationException;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditEventFactoryTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:15:30Z");
    private static final UUID EVENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000417");

    @Test
    void materializesAValidatedCanonicalEnvelopeWithDeterministicHash() {
        LinkedHashMap<String, Object> firstMetadata = new LinkedHashMap<>();
        firstMetadata.put("authMethod", "session");
        firstMetadata.put("failureCode", "INVALID_CREDENTIALS");
        LinkedHashMap<String, Object> secondMetadata = new LinkedHashMap<>();
        secondMetadata.put("failureCode", "INVALID_CREDENTIALS");
        secondMetadata.put("authMethod", "session");

        var first = factory().materialize(draft(firstMetadata), humanContext());
        var second = factory().materialize(draft(secondMetadata), humanContext());

        assertThat(first.eventId()).isEqualTo(EVENT_ID);
        assertThat(first.observedAt()).isEqualTo(NOW);
        assertThat(first.recordedAt()).isEqualTo(NOW);
        assertThat(first.integrityHash()).hasSize(64).isEqualTo(second.integrityHash());
        assertThat(first.redactionStatus()).isEqualTo(AuditRedactionStatus.NOT_REQUIRED);
        assertThat(factory().hasValidIntegrityHash(first)).isTrue();
    }

    @Test
    void materializesPushRowCancellationWithItsBoundedMetadataContract() {
        UUID rowEvaluationId = UUID.fromString(
                "00000000-0000-0000-0000-000000000418"
        );
        UUID commandId = UUID.fromString(
                "00000000-0000-0000-0000-000000000419"
        );
        AuditEventDraft cancellation = new AuditEventDraft(
                "pushquality.row_evaluation.cancelled",
                (short) 1,
                NOW.minusSeconds(1),
                AuditOutcome.SUCCESS,
                null,
                null,
                new AuditTarget(
                        "PUSH_ROW_EVALUATION",
                        rowEvaluationId.toString(),
                        null
                ),
                new AuditSource(
                        "pushquality",
                        "push_row_evaluation_command",
                        commandId + ":ROW_EVALUATION_CANCELLED",
                        0,
                        AuditProvenance.NATIVE
                ),
                List.of(),
                Map.of(
                        "attemptNumber", 1,
                        "previousStatus", "QUEUED",
                        "newStatus", "CANCELLED",
                        "contributesToBatchVerdict", false
                )
        );

        var event = factory().materialize(cancellation, humanContext());

        assertThat(event.eventType())
                .isEqualTo("pushquality.row_evaluation.cancelled");
        assertThat(event.metadata()).isEqualTo(cancellation.metadata());
        assertThat(factory().hasValidIntegrityHash(event)).isTrue();
    }

    @Test
    void rejectsUnknownEventTypeAndUnsupportedMetadata() {
        AuditEventDraft unknown = new AuditEventDraft(
                "custom.user.changed", (short) 1, NOW, AuditOutcome.SUCCESS,
                null, null, AuditTarget.none(), source(), List.of(), Map.of()
        );
        assertThatThrownBy(() -> factory().materialize(unknown, humanContext()))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_EVENT_TYPE_UNKNOWN");

        assertThatThrownBy(() -> factory().materialize(
                draft(Map.of("unboundedPayload", "value")), humanContext()
        ))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_METADATA_NOT_ALLOWED");
    }

    @Test
    void rejectsForbiddenNestedAiContentBeforePersistence() {
        assertThatThrownBy(() -> factory().materialize(
                draft(Map.of("failureCode", Map.of("prompt", "raw private prompt"))),
                humanContext()
        ))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_FORBIDDEN_FIELD");
    }

    @Test
    void enforcesEventSpecificSafeDiffAllowlist() {
        AuditEventDraft allowed = new AuditEventDraft(
                "access.user.created", (short) 1, NOW, AuditOutcome.SUCCESS,
                null, null, new AuditTarget("USER", "user-42", null), source(),
                List.of(Map.of("field", "status", "after", "ACTIVE")), Map.of()
        );
        assertThat(factory().materialize(allowed, humanContext()).changes()).isEqualTo(allowed.changes());

        AuditEventDraft forbidden = new AuditEventDraft(
                "access.user.created", (short) 1, NOW, AuditOutcome.SUCCESS,
                null, null, new AuditTarget("USER", "user-42", null), source(),
                List.of(Map.of("field", "email", "after", "alice@example.test")), Map.of()
        );
        assertThatThrownBy(() -> factory().materialize(forbidden, humanContext()))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_CHANGE_FIELD_NOT_ALLOWED");
    }

    @Test
    void redactsSecretLikeValuesInsideAllowedFields() {
        var event = factory().materialize(
                draft(Map.of("failureCode", "authorization=Bearer SECRET-sensitive-value")),
                humanContext()
        );

        assertThat(event.redactionStatus()).isEqualTo(AuditRedactionStatus.REDACTED);
        assertThat(event.metadata().get("failureCode").toString())
                .contains("[скрыто]")
                .doesNotContain("sensitive-value");
        assertThat(factory().serialize(event)).doesNotContain("sensitive-value");
    }

    @Test
    void redactsSecretLikeValuesFromEnvelopeUserAgent() {
        TrustedAuditContext unsafeContext = new TrustedAuditContext(
                humanContext().actor(), null, null, null, "authenticated", null,
                "127.0.0.1", "client authorization=Bearer SECRET-user-agent-value",
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );

        var event = factory().materialize(draft(Map.of("failureCode", "INVALID")), unsafeContext);

        assertThat(event.redactionStatus()).isEqualTo(AuditRedactionStatus.REDACTED);
        assertThat(event.userAgent()).contains("[скрыто]").doesNotContain("user-agent-value");
        assertThat(factory().serialize(event)).doesNotContain("user-agent-value");
    }

    @Test
    void agentActorRequiresExplicitInitiator() {
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.AGENT, "test-case-generator", "Генератор"),
                null, null, null, null, null, null, null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );
        AuditEventDraft draft = new AuditEventDraft(
                "agent.run.started", (short) 1, NOW, AuditOutcome.SUCCESS,
                null, null, new AuditTarget("AGENT_RUN", "run-1", null),
                new AuditSource("agent-runtime", "agent_run", "run-1", 0, AuditProvenance.NATIVE),
                List.of(), Map.of("agentVersion", "1")
        );

        assertThatThrownBy(() -> factory().materialize(draft, context))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_AGENT_INITIATOR_REQUIRED");
    }

    @Test
    void backfillMaterializationIsByteIdenticalAcrossReruns() {
        AuditEventDraft backfill = new AuditEventDraft(
                "auth.login.failed", (short) 1, NOW.minusSeconds(3600), AuditOutcome.FAILURE,
                "INVALID_CREDENTIALS", null,
                new AuditTarget("USER_LOGIN", "masked:alice", null),
                new AuditSource(
                        "iam", "iam_security_audit_events", "legacy-row-42", 0,
                        AuditProvenance.BACKFILLED_VERIFIED
                ),
                List.of(), Map.of("failureCode", "INVALID_CREDENTIALS")
        );

        var first = factory().materializeBackfill(backfill, humanContext());
        var second = factory().materializeBackfill(backfill, humanContext());

        assertThat(first).isEqualTo(second);
        assertThat(first.eventId()).isEqualTo(second.eventId());
        assertThat(first.observedAt()).isEqualTo(backfill.occurredAt());
        assertThat(first.recordedAt()).isEqualTo(backfill.occurredAt());
        assertThat(factory().serialize(first)).isEqualTo(factory().serialize(second));
    }

    @Test
    void nativeProjectionMaterializationIsByteIdenticalAcrossCrashRetry() {
        AuditEventDraft projection = new AuditEventDraft(
                "agent.run.started", (short) 1, NOW.minusSeconds(30), AuditOutcome.SUCCESS,
                null, null,
                new AuditTarget("AGENT_RUN", "run-42", null),
                new AuditSource(
                        "agent-runtime", "agent_runtime_native_events", "native-event-42", 1,
                        AuditProvenance.NATIVE
                ),
                List.of(Map.of("field", "runStatus", "before", "REQUESTED", "after", "RUNNING")),
                Map.of("agentLevel", "AGENT")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.AGENT, "orchestration-runtime", null),
                new AuditPrincipal(AuditActorType.SYSTEM, "agent-runtime", null),
                null, null, null, null, null, null,
                AuditResourceScope.instance(), AuditCorrelation.empty()
        );

        var first = factory().materializeProjection(projection, context);
        var replay = factory().materializeProjection(projection, context);

        assertThat(replay).isEqualTo(first);
        assertThat(first.observedAt()).isEqualTo(projection.occurredAt());
        assertThat(first.recordedAt()).isEqualTo(projection.occurredAt());
        assertThat(factory().hasValidIntegrityHash(first)).isTrue();
    }

    @Test
    void rejectsCanonicalEnvelopeLargerThan64KiB() {
        assertThatThrownBy(() -> factory().materialize(
                draft(Map.of("failureCode", "x".repeat(70_000))), humanContext()
        ))
                .isInstanceOf(AuditValidationException.class)
                .extracting(error -> ((AuditValidationException) error).code())
                .isEqualTo("AUDIT_EVENT_TOO_LARGE");
    }

    private AuditEventFactory factory() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        return new AuditEventFactory(
                mapper,
                "test",
                Clock.fixed(NOW, ZoneOffset.UTC),
                () -> EVENT_ID
        );
    }

    private AuditEventDraft draft(Map<String, Object> metadata) {
        return new AuditEventDraft(
                "auth.login.failed",
                (short) 1,
                NOW.minusSeconds(1),
                AuditOutcome.FAILURE,
                "INVALID_CREDENTIALS",
                null,
                new AuditTarget("USER_LOGIN", "masked:alice", "a***e"),
                source(),
                List.of(),
                metadata
        );
    }

    private AuditSource source() {
        return new AuditSource("auth", "login_attempt", "attempt-1", 0, AuditProvenance.NATIVE);
    }

    private TrustedAuditContext humanContext() {
        return new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "user-1", "Alice"),
                null,
                null,
                null,
                "authenticated",
                null,
                "127.0.0.1",
                "audit-test",
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-1", "correlation-1", null,
                        null, null, null, null, null, null, null, null, null, null, null, null
                )
        );
    }
}
