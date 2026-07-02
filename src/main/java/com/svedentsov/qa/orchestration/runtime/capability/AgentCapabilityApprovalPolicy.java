package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.registry.model.AgentDefinition;

/**
 * Единая проверка необходимости подтверждения для описаний агентов и конвейеров.
 */
final class AgentCapabilityApprovalPolicy {

    private AgentCapabilityApprovalPolicy() {
    }

    static boolean requiresApproval(AgentDefinition definition) {
        return definition.requiresApproval()
                || (definition.policy() != null && definition.policy().requiresApproval());
    }
}
