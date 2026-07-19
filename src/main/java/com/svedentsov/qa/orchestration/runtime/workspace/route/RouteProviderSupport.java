package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRouteRole;

import java.util.List;

/** Общие короткие фабрики для встроенных определений маршрутов. */
final class RouteProviderSupport {

    private RouteProviderSupport() {
    }

    static RequiredEvidence evidence(String id, String descriptionRu) {
        return new RequiredEvidence(id, 1, "application/json", descriptionRu, true);
    }

    static RouteStepDefinition step(
        String id,
        String parent,
        String agent,
        AgentTaskWorkspaceRouteRole role,
        String title,
        String reason,
        RequiredCapability capability,
        RequiredEvidence... evidence
    ) {
        return new RouteStepDefinition(
            id,
            parent,
            agent,
            role,
            title,
            reason,
            List.of(capability),
            List.of(evidence)
        );
    }

    static CompletionGate gate(
        boolean approvalRequired,
        boolean receiptRequired,
        RequiredEvidence... requiredEvidence
    ) {
        return new CompletionGate(
            1,
            java.util.Arrays.stream(requiredEvidence).map(RequiredEvidence::id).toList(),
            true,
            approvalRequired,
            receiptRequired,
            true
        );
    }
}
