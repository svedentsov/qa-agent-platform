package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventCatalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Closed manifest of source boundaries that independently register runtime expectations.
 *
 * <p>This is breadth metadata only. It must never be used as runtime expected/actual evidence.</p>
 */
public final class AuditRuntimeExpectationCoverageRegistry {

    private static final Map<String, InstrumentedProducer> PRODUCERS = build();
    private static final Set<String> EVENT_TYPES = eventTypes(PRODUCERS);

    private AuditRuntimeExpectationCoverageRegistry() {
    }

    public static Map<String, InstrumentedProducer> producers() {
        return PRODUCERS;
    }

    public static Set<String> instrumentedEventTypes() {
        return EVENT_TYPES;
    }

    public static int catalogEventTypeCount() {
        return AuditEventCatalog.eventTypes().size();
    }

    public static boolean complete() {
        return EVENT_TYPES.equals(AuditEventCatalog.eventTypes());
    }

    private static Map<String, InstrumentedProducer> build() {
        LinkedHashMap<String, InstrumentedProducer> producers = new LinkedHashMap<>();
        add(producers, new InstrumentedProducer(
                "iam-transactional-producer",
                "iam",
                "producer-runtime:iam",
                Set.of(
                        "access.bootstrap.completed",
                        "access.user.created",
                        "access.user.profile_updated",
                        "access.user.status_changed",
                        "access.user.permissions_replaced",
                        "access.user.temporary_password_reset",
                        "access.user.password_changed",
                        "access.user.sessions_revoked",
                        "access.role.permissions_replaced",
                        "access.project.membership_granted",
                        "access.project.membership_revoked",
                        "access.recovery.completed"
                )
        ));
        add(producers, new InstrumentedProducer(
                "schedule-projection",
                "scheduler",
                "producer-runtime:scheduler",
                Set.of(
                        "system.scheduler.job_started",
                        "system.scheduler.job_completed",
                        "system.scheduler.job_failed"
                )
        ));
        add(producers, new InstrumentedProducer(
                "audit-retention-receipt-projector",
                "retention",
                "producer-runtime:retention",
                Set.of("audit.retention.completed")
        ));
        add(producers, new InstrumentedProducer(
                "audit-export-service",
                "export",
                "producer-runtime:export",
                Set.of(
                        "audit.export.requested",
                        "audit.export.completed",
                        "audit.export.failed",
                        "audit.export.downloaded"
                )
        ));
        add(producers, new InstrumentedProducer(
                "agent-runtime-projection",
                "agent",
                "producer-runtime:agent",
                Set.of(
                        "agent.run.requested",
                        "agent.run.started",
                        "agent.run.completed",
                        "agent.run.cancelled",
                        "agent.run.failed",
                        "agent.run.timed_out",
                        "agent.delegation.started",
                        "agent.delegation.completed",
                        "agent.delegation.failed",
                        "agent.approval.requested",
                        "agent.approval.approved",
                        "agent.approval.rejected",
                        "agent.side_effect.completed",
                        "agent.side_effect.failed"
                )
        ));
        add(producers, new InstrumentedProducer(
                "assistant-turn-projection",
                "assistant",
                "producer-runtime:assistant",
                Set.of("assistant.turn.failed")
        ));
        add(producers, new InstrumentedProducer(
                "authentication-boundary",
                "authentication",
                "producer-runtime:authentication",
                Set.of(
                        "auth.login.succeeded",
                        "auth.login.failed",
                        "auth.login.throttled",
                        "auth.reauthentication.succeeded",
                        "auth.logout.completed"
                )
        ));
        add(producers, new InstrumentedProducer(
                "authorization-boundary",
                "authorization",
                "producer-runtime:authorization",
                Set.of("authorization.request.denied")
        ));
        add(producers, new InstrumentedProducer(
                "system-settings-boundary",
                "settings",
                "producer-runtime:settings",
                Set.of("system.settings.updated")
        ));
        add(producers, new InstrumentedProducer(
                "integration-boundary",
                "integration",
                "producer-runtime:integration",
                Set.of(
                        "integration.configuration.updated",
                        "integration.delivery.completed",
                        "integration.delivery.failed"
                )
        ));
        add(producers, new InstrumentedProducer(
                "audit-sensitive-view-boundary",
                "sensitive-view",
                "producer-runtime:sensitive-view",
                Set.of("audit.event.sensitive_viewed")
        ));
        add(producers, new InstrumentedProducer(
                "pushquality-boundary",
                "pushquality",
                "producer-runtime:pushquality",
                Set.of(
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
                        "pushquality.dataset.revision.created"
                )
        ));
        return Collections.unmodifiableMap(producers);
    }

    private static void add(
            Map<String, InstrumentedProducer> producers,
            InstrumentedProducer producer
    ) {
        if (producers.putIfAbsent(producer.producerId(), producer) != null) {
            throw new IllegalStateException("Duplicate runtime expectation producer: " + producer.producerId());
        }
    }

    private static Set<String> eventTypes(Map<String, InstrumentedProducer> producers) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (InstrumentedProducer producer : producers.values()) {
            for (String eventType : producer.eventTypes()) {
                if (!AuditEventCatalog.eventTypes().contains(eventType)) {
                    throw new IllegalStateException("Unknown runtime expectation event type: " + eventType);
                }
                if (!result.add(eventType)) {
                    throw new IllegalStateException("Runtime expectation event type is multiply owned: " + eventType);
                }
            }
        }
        return Collections.unmodifiableSet(result);
    }

    public record InstrumentedProducer(
            String producerId,
            String metricSourceClass,
            String healthSource,
            Set<String> eventTypes
    ) {
        public InstrumentedProducer {
            producerId = required(producerId, "producerId");
            metricSourceClass = required(metricSourceClass, "metricSourceClass");
            healthSource = required(healthSource, "healthSource");
            eventTypes = Set.copyOf(eventTypes == null ? Set.of() : eventTypes);
            if (eventTypes.isEmpty()) {
                throw new IllegalArgumentException("eventTypes must be non-empty");
            }
        }

        private static String required(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " must be non-blank");
            }
            return value;
        }
    }
}
