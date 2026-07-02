package com.svedentsov.qa.orchestration.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали трассы безопасной границы проектных инструкций, примененной к контексту агентской среды.
 */
final record AgentProjectInstructionBoundaryTraceDetails(
        String trustedRoot,
        boolean gitRootFound,
        int acceptedCount,
        int rejectedCount,
        boolean hasBlockedInstructions
) {

    AgentProjectInstructionBoundaryTraceDetails {
        trustedRoot = AgentRuntimeRedactor.redactText(trustedRoot == null ? "" : trustedRoot);
    }

    static AgentProjectInstructionBoundaryTraceDetails from(
            AgentProjectInstructionBoundaryService.ProjectInstructionBoundary boundary
    ) {
        return new AgentProjectInstructionBoundaryTraceDetails(
                boundary == null ? "" : boundary.trustedRoot(),
                boundary != null && boundary.gitRootFound(),
                boundary == null ? 0 : boundary.accepted().size(),
                boundary == null ? 0 : boundary.rejected().size(),
                boundary != null && boundary.hasBlockedInstructions()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("trustedRoot", trustedRoot);
        details.put("gitRootFound", gitRootFound);
        details.put("acceptedCount", acceptedCount);
        details.put("rejectedCount", rejectedCount);
        details.put("hasBlockedInstructions", hasBlockedInstructions);
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
