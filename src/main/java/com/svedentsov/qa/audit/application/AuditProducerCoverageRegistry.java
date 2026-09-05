package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventCatalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Executable P0 producer-coverage manifest.
 *
 * <p>The registry is intentionally code-owned: adding a catalog event without naming its
 * producer, accountable domain and acceptance family fails application initialization and the
 * contract gate. Runtime freshness is reported separately by the outbox/projector probes.</p>
 */
public final class AuditProducerCoverageRegistry {

    private static final Map<String, Coverage> COVERAGE = build();

    private AuditProducerCoverageRegistry() {
    }

    public static Map<String, Coverage> entries() {
        return COVERAGE;
    }

    public static boolean complete() {
        return missingEventTypes().isEmpty() && unexpectedEventTypes().isEmpty();
    }

    public static Set<String> missingEventTypes() {
        LinkedHashMap<String, Boolean> missing = new LinkedHashMap<>();
        AuditEventCatalog.eventTypes().stream()
                .filter(eventType -> !COVERAGE.containsKey(eventType))
                .forEach(eventType -> missing.put(eventType, Boolean.TRUE));
        return Collections.unmodifiableSet(missing.keySet());
    }

    public static Set<String> unexpectedEventTypes() {
        LinkedHashMap<String, Boolean> unexpected = new LinkedHashMap<>();
        COVERAGE.keySet().stream()
                .filter(eventType -> !AuditEventCatalog.eventTypes().contains(eventType))
                .forEach(eventType -> unexpected.put(eventType, Boolean.TRUE));
        return Collections.unmodifiableSet(unexpected.keySet());
    }

    private static Map<String, Coverage> build() {
        LinkedHashMap<String, Coverage> result = new LinkedHashMap<>();

        add(result, "auth-controller", "IAM/Security", "PROD-AUTH-001,PROD-AUTH-003",
                "auth.login.succeeded", "auth.reauthentication.succeeded", "auth.logout.completed");
        add(result, "auth-durable-outbox", "IAM/Security", "PROD-AUTH-002,PRI-005",
                "auth.login.failed", "auth.login.throttled");
        add(result, "authorization-denial-hook", "IAM/Security", "SEC-002,PROD-AUTH-002",
                "authorization.request.denied");

        add(result, "iam-transactional-producer", "IAM", "PROD-IAM-001,PROD-IAM-002,PROD-IAM-003,PROD-IAM-005,TX-001",
                "access.bootstrap.completed", "access.user.created", "access.user.profile_updated",
                "access.user.status_changed", "access.user.permissions_replaced",
                "access.user.temporary_password_reset", "access.user.password_changed",
                "access.user.sessions_revoked", "access.role.permissions_replaced",
                "access.project.membership_granted", "access.project.membership_revoked",
                "access.recovery.completed");

        add(result, "agent-runtime-projection", "Agent Runtime", "PROD-AGT-001,PROD-AGT-002,PROD-AGT-003,PROD-AGT-006,PROD-AGT-007,PROD-AGT-008,PROD-AGT-009",
                "agent.run.requested", "agent.run.started", "agent.run.completed",
                "agent.run.cancelled", "agent.run.failed", "agent.run.timed_out",
                "agent.delegation.started", "agent.delegation.completed", "agent.delegation.failed",
                "agent.approval.requested", "agent.approval.approved", "agent.approval.rejected",
                "agent.side_effect.completed", "agent.side_effect.failed");
        add(result, "assistant-turn-projection", "Assistant Runtime", "PROD-ASST-001,DIAG-001",
                "assistant.turn.failed");

        add(result, "settings-durable-outbox", "Platform Operations", "PROD-SYS-001",
                "system.settings.updated");
        add(result, "schedule-projection", "Platform Operations", "PROD-SYS-002,PROD-AGT-004",
                "system.scheduler.job_started", "system.scheduler.job_completed",
                "system.scheduler.job_failed");

        add(result, "integration-durable-outbox", "Integrations", "PROD-INT-001,PROD-INT-002",
                "integration.configuration.updated", "integration.delivery.completed", "integration.delivery.failed");

        add(result, "audit-export-service", "Audit/Security", "PROD-AUD-001,EXP-006,SEC-009",
                "audit.export.requested", "audit.export.completed", "audit.export.downloaded", "audit.export.failed");
        add(result, "audit-sensitive-view-service", "Audit/Security", "PROD-AUD-002,SEC-007,SEC-008",
                "audit.event.sensitive_viewed");
        add(result, "audit-retention-receipt-projector", "Audit/Operations", "PROD-AUD-002,RET-003",
                "audit.retention.completed");

        add(result, "pushquality-boundary", "Push Quality",
                "PCQG-E1-14,PCQG-E2-16,AC-FUNC-02,AC-FUNC-17,AC-SEC-06,AC-SEC-12,AC-OPS-02",
                "pushquality.upload.completed",
                "pushquality.preflight.completed",
                "pushquality.preflight.failed",
                "pushquality.evaluation.started",
                "pushquality.corrected_run.admitted",
                "pushquality.row_evaluation.started",
                "pushquality.row_evaluation.retry_requested",
                "pushquality.row_evaluation.cancelled",
                "pushquality.row_evaluation.completed",
                "pushquality.row_evaluation.failed",
                "pushquality.export.requested",
                "pushquality.export.completed",
                "pushquality.evaluator_feedback.created",
                "pushquality.evaluator_feedback.superseded",
                "pushquality.dataset.created",
                "pushquality.dataset.updated",
                "pushquality.dataset.archived",
                "pushquality.dataset.restored",
                "pushquality.dataset.deleted",
                "pushquality.dataset.item.created",
                "pushquality.dataset.item.updated",
                "pushquality.dataset.item.archived",
                "pushquality.dataset.item.restored",
                "pushquality.dataset.item.deleted",
                "pushquality.dataset.item.labeled",
                "pushquality.dataset.item.reviewed",
                "pushquality.dataset.item.adjudicated",
                "pushquality.dataset.ready.published",
                "pushquality.dataset.revision.created");

        validate(result);
        return Collections.unmodifiableMap(result);
    }

    private static void add(
            Map<String, Coverage> target,
            String producerId,
            String ownerRole,
            String acceptanceEvidence,
            String... eventTypes
    ) {
        for (String eventType : eventTypes) {
            Coverage duplicate = target.putIfAbsent(
                    eventType,
                    new Coverage(eventType, producerId, ownerRole, List.of(acceptanceEvidence.split(",")))
            );
            if (duplicate != null) {
                throw new IllegalStateException("Duplicate Audit producer coverage: " + eventType);
            }
        }
    }

    private static void validate(Map<String, Coverage> entries) {
        Set<String> catalog = AuditEventCatalog.eventTypes();
        if (!entries.keySet().equals(catalog)) {
            Set<String> missing = catalog.stream().filter(eventType -> !entries.containsKey(eventType))
                    .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
            Set<String> unexpected = entries.keySet().stream().filter(eventType -> !catalog.contains(eventType))
                    .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
            throw new IllegalStateException(
                    "Audit producer coverage must exactly match the catalog; missing=" + missing
                            + ", unexpected=" + unexpected
            );
        }
    }

    public record Coverage(
            String eventType,
            String producerId,
            String ownerRole,
            List<String> acceptanceEvidence
    ) {
        public Coverage {
            eventType = require(eventType, "eventType");
            producerId = require(producerId, "producerId");
            ownerRole = require(ownerRole, "ownerRole");
            acceptanceEvidence = List.copyOf(acceptanceEvidence);
            if (acceptanceEvidence.isEmpty() || acceptanceEvidence.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("acceptanceEvidence must be non-empty");
            }
        }

        private static String require(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " must be non-blank");
            }
            return value;
        }
    }
}
