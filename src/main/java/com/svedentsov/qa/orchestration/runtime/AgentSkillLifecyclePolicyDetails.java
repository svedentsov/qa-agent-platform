package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали решения политики жизненного цикла навыков.
 *
 * <p>Политика остается только через предложение и с приоритетом очистки: полезная нагрузка изменения
 * навыка не попадает в trace, а внешний map-контракт сохраняется только в
 * {@link #toMap()}.</p>
 */
record AgentSkillLifecyclePolicyDetails(
        String targetRef,
        boolean skillWriteBlocked,
        String reason,
        AgentSkillLifecycleAuditEvent auditEvent
) {

    private static final String POLICY = "progressive_disclosure";

    AgentSkillLifecyclePolicyDetails {
        targetRef = safeTarget(targetRef);
        reason = AgentRuntimeRedactor.redactText(reason == null ? "" : reason.trim());
        auditEvent = auditEvent == null
                ? AgentSkillLifecycleAuditEvent.proposalRequired(reason, targetRef)
                : auditEvent;
    }

    static AgentSkillLifecyclePolicyDetails blocked(String reason, String targetRef) {
        return new AgentSkillLifecyclePolicyDetails(
                targetRef,
                true,
                reason,
                AgentSkillLifecycleAuditEvent.blocked(reason, targetRef)
        );
    }

    static AgentSkillLifecyclePolicyDetails proposalRequired(String targetRef) {
        return new AgentSkillLifecyclePolicyDetails(
                targetRef,
                false,
                "proposal_required",
                AgentSkillLifecycleAuditEvent.proposalRequired("proposal_required", targetRef)
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("skillLifecyclePolicy", POLICY);
        details.put("targetRef", targetRef);
        details.put("metadataOnlyBeforeView", true);
        details.put("explicitSkillViewRequired", true);
        details.put("proposalRequired", true);
        details.put("approvalRequired", true);
        details.put("directSkillWriteAllowed", false);
        details.put("protectedPinnedGuard", true);
        details.put("platformGateChecked", true);
        details.put("payloadRedacted", true);
        details.put("backupRequired", true);
        details.put("rollbackMetadataRequired", true);
        details.put("skillWriteBlocked", skillWriteBlocked);
        details.put("reason", reason);
        details.put("auditEvent", auditEvent.toMap());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String safeTarget(String value) {
        return value == null || value.isBlank() ? "skill:new" : AgentRuntimeRedactor.redactText(value.trim());
    }
}

/**
 * Хранит компактный набор данных Agent Skill Lifecycle Audit Event, передаваемый внутри контура agent runtime.
 */
record AgentSkillLifecycleAuditEvent(
        String decision,
        String reason,
        String targetRef
) {

    private static final String EVENT_TYPE = "SKILL_UPDATE_POLICY";

    AgentSkillLifecycleAuditEvent {
        decision = AgentRuntimeRedactor.redactText(decision == null ? "" : decision.trim());
        reason = AgentRuntimeRedactor.redactText(reason == null ? "" : reason.trim());
        targetRef = targetRef == null || targetRef.isBlank()
                ? "skill:new"
                : AgentRuntimeRedactor.redactText(targetRef.trim());
    }

    static AgentSkillLifecycleAuditEvent blocked(String reason, String targetRef) {
        return new AgentSkillLifecycleAuditEvent("BLOCKED", reason, targetRef);
    }

    static AgentSkillLifecycleAuditEvent proposalRequired(String reason, String targetRef) {
        return new AgentSkillLifecycleAuditEvent("PROPOSAL_REQUIRED", reason, targetRef);
    }

    Map<String, Object> toMap() {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventType", EVENT_TYPE);
        event.put("decision", decision);
        event.put("reason", reason);
        event.put("targetRef", targetRef);
        event.put("rawPayloadIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(event);
    }
}
