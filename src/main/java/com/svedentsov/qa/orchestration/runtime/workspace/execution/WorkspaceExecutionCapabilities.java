package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;

import java.util.Locale;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType.TOOL_AGENT;

/** Capabilities accepted by durable execution, including non-route system work. */
public final class WorkspaceExecutionCapabilities {

    public static final RequiredCapability CONTEXT_CAPTURE =
            new RequiredCapability("qa.context.capture", 1, TOOL_AGENT, false, false);

    private WorkspaceExecutionCapabilities() {
    }

    public static Optional<RequiredCapability> find(String id) {
        String normalized = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        return WorkspaceRouteCapabilities.find(normalized)
                .or(() -> CONTEXT_CAPTURE.id().equals(normalized)
                        ? Optional.of(CONTEXT_CAPTURE)
                        : Optional.empty());
    }
}
