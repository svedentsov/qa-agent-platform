package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
public class DefaultIntegrationCanonicalAuditProducer implements IntegrationCanonicalAuditProducer {

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;

    public DefaultIntegrationCanonicalAuditProducer(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver
    ) {
        this.outboxWriter = outboxWriter;
        this.contextResolver = contextResolver;
    }

    @Override
    public Mono<Void> configurationUpdated(
            UUID mutationId,
            Instant occurredAt,
            UUID integrationId,
            String integrationType,
            boolean before,
            boolean after
    ) {
        String sourceId = requireId(mutationId, "integration mutation").toString();
        return contextResolver.currentIdentity(
                        AuditResourceScope.instance(), correlation(sourceId), null, null
                )
                .flatMap(context -> append(
                        "integration.configuration.updated",
                        AuditOutcome.SUCCESS,
                        null,
                        integrationId,
                        integrationType,
                        "integration_configuration_mutation",
                        sourceId,
                        requireOccurredAt(occurredAt),
                        List.of(diff("enabled", before, after)),
                        context
                ));
    }

    @Override
    public Mono<Void> deliveryCompleted(
            UUID attemptId,
            Instant occurredAt,
            UUID integrationId,
            String integrationType
    ) {
        String sourceId = requireId(attemptId, "integration delivery attempt").toString();
        return append(
                "integration.delivery.completed",
                AuditOutcome.SUCCESS,
                null,
                integrationId,
                integrationType,
                "integration_delivery_attempt",
                sourceId,
                requireOccurredAt(occurredAt),
                List.of(diff("deliveryStatus", "RUNNING", "COMPLETED")),
                contextResolver.systemContext("integration-scheduler", AuditResourceScope.instance(),
                        correlation(sourceId))
        );
    }

    @Override
    public Mono<Void> deliveryFailed(
            UUID attemptId,
            Instant occurredAt,
            UUID integrationId,
            String integrationType,
            String failureCode
    ) {
        String sourceId = requireId(attemptId, "integration delivery attempt").toString();
        String safeFailure = machineCode(failureCode, "DELIVERY_FAILED");
        return append(
                "integration.delivery.failed",
                AuditOutcome.FAILURE,
                safeFailure,
                integrationId,
                integrationType,
                "integration_delivery_attempt",
                sourceId,
                requireOccurredAt(occurredAt),
                List.of(diff("deliveryStatus", "RUNNING", "FAILED")),
                contextResolver.systemContext("integration-scheduler", AuditResourceScope.instance(),
                        correlation(sourceId))
        );
    }

    private Mono<Void> append(
            String eventType,
            AuditOutcome outcome,
            String reasonCode,
            UUID integrationId,
            String integrationType,
            String sourceRecordType,
            String sourceId,
            Instant occurredAt,
            Object changes,
            TrustedAuditContext context
    ) {
        String safeType = machineCode(integrationType, "CUSTOM");
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("integrationType", safeType);
        if (reasonCode != null) {
            metadata.put("failureCode", reasonCode);
        }
        AuditEventDraft draft = new AuditEventDraft(
                eventType,
                (short) 1,
                occurredAt,
                outcome,
                reasonCode,
                sourceRecordType + ":" + sourceId,
                new AuditTarget("INTEGRATION", integrationId.toString(), null),
                new AuditSource("integration", sourceRecordType, sourceId, 0, AuditProvenance.NATIVE),
                changes,
                Map.copyOf(metadata)
        );
        return outboxWriter.enqueue(draft, context);
    }

    private AuditCorrelation correlation(String sourceId) {
        return new AuditCorrelation(
                null, sourceId, null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
    }

    private Map<String, Object> diff(String field, Object before, Object after) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("field", field);
        result.put("before", before);
        result.put("after", after);
        return Map.copyOf(result);
    }

    private String machineCode(String value, String fallback) {
        String source = value == null || value.isBlank() ? fallback : value.trim().toUpperCase(Locale.ROOT);
        String normalized = source.replaceAll("[^A-Za-z0-9_.:-]", "_");
        if (normalized.isBlank()) {
            normalized = fallback;
        }
        if (!Character.isLetterOrDigit(normalized.charAt(0))) {
            normalized = "I_" + normalized;
        }
        return normalized.length() <= 160 ? normalized : normalized.substring(0, 160);
    }

    private UUID requireId(UUID value, String label) {
        if (value == null) {
            throw new IllegalArgumentException("A stable " + label + " id is required");
        }
        return value;
    }

    private Instant requireOccurredAt(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("Integration Audit occurrence time is required");
        }
        return value;
    }
}
