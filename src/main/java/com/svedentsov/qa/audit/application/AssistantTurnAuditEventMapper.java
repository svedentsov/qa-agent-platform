package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AssistantTurnAuditProjectionRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Maps assistant stream failures without reading prompt, response or request fingerprints. */
@Component
public class AssistantTurnAuditEventMapper {

    private static final String ASSISTANT_ACTOR_ID = "assistant-orchestrator";

    private final AuditTrustedContextResolver contextResolver;

    public AssistantTurnAuditEventMapper(AuditTrustedContextResolver contextResolver) {
        this.contextResolver = contextResolver;
    }

    public AssistantTurnAuditProjection map(AssistantTurnAuditProjectionRow row) {
        Map<String, Object> metadata = metadata(row);
        AuditEventDraft draft = new AuditEventDraft(
                "assistant.turn.failed",
                (short) 1,
                row.occurredAt(),
                outcome(row.assistantOutcome()),
                machineCode(reasonCode(row), "INTERNAL_FAILURE"),
                safeDiagnostic(row.diagnosticReference(), row.eventId().toString()),
                new AuditTarget("ASSISTANT_TURN", row.commandId().toString(), null),
                new AuditSource(
                        "assistant-runtime",
                        "assistant_turn_event_journal",
                        row.eventId().toString(),
                        0,
                        AuditProvenance.NATIVE
                ),
                java.util.List.of(),
                metadata
        );
        AuditPrincipal initiator = new AuditPrincipal(
                AuditActorType.HUMAN,
                row.ownerUserId(),
                null
        );
        AuditCorrelation correlation = new AuditCorrelation(
                null,
                row.commandId().toString(),
                null,
                null,
                null,
                null,
                row.sessionId(),
                null,
                row.commandId(),
                null,
                row.streamId(),
                null,
                null,
                null,
                null
        );
        TrustedAuditContext context = contextResolver.agentContext(
                new AuditPrincipal(AuditActorType.AGENT, ASSISTANT_ACTOR_ID, null),
                initiator,
                null,
                AuditResourceScope.instance(),
                correlation
        );
        return new AssistantTurnAuditProjection(draft, context);
    }

    private Map<String, Object> metadata(AssistantTurnAuditProjectionRow row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("component", "assistant-event-stream");
        result.put("errorCode", machineCode(row.errorCode(), "INTERNAL_FAILURE"));
        if (row.safeMessage() != null && !row.safeMessage().isBlank()) {
            result.put("safeMessage", bounded(row.safeMessage().trim(), 2_000));
        }
        result.put("journalSequence", row.journalSequence());
        result.put("sourceProvenance", bounded(
                row.provenance() == null ? "UNKNOWN" : row.provenance().trim(), 80
        ));
        if (row.diagnostics().isEmpty()) {
            result.put("diagnosticAvailable", false);
            result.put("captureStatus", "SOURCE_VERSION_DID_NOT_CAPTURE_THROWABLE");
            result.put("retryable", false);
        } else {
            result.putAll(row.diagnostics());
        }
        return Map.copyOf(result);
    }

    private String reasonCode(AssistantTurnAuditProjectionRow row) {
        Object protectedFailureCode = row.diagnostics().get("failureCode");
        return protectedFailureCode == null || protectedFailureCode.toString().isBlank()
                ? row.errorCode()
                : protectedFailureCode.toString();
    }

    private AuditOutcome outcome(String value) {
        return "PARTIAL".equalsIgnoreCase(value) ? AuditOutcome.PARTIAL : AuditOutcome.FAILURE;
    }

    private String machineCode(String value, String fallback) {
        String source = value == null || value.isBlank() ? fallback : value.trim();
        String normalized = source.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_.:-]", "_");
        if (normalized.isBlank() || !Character.isLetterOrDigit(normalized.charAt(0))) {
            normalized = fallback;
        }
        return bounded(normalized, 160);
    }

    private String safeDiagnostic(String value, String fallback) {
        String source = value == null || value.isBlank() ? "assistant-event-" + fallback : value.trim();
        String normalized = source.replaceAll("[^A-Za-z0-9._:-]", "_");
        return bounded(normalized.isBlank() ? "assistant-event-" + fallback : normalized, 160);
    }

    private String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }
}
