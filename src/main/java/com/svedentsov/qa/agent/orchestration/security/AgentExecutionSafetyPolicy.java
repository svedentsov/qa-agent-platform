package com.svedentsov.qa.agent.orchestration.security;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@Component
public class AgentExecutionSafetyPolicy {

    private static final String AGENT_MODE = "AGENT";
    private static final Set<String> WRITE_PERMISSION_HINTS = Set.of(
            "WRITE",
            "CREATE",
            "UPDATE",
            "DELETE",
            "ADMIN",
            "EXECUTE",
            "COMMIT",
            "PUSH",
            "DEPLOY",
            "SYNC",
            "WEBHOOK",
            "MUTATE"
    );

    public Optional<String> approvalRequiredReason(
            String agentName,
            AgentDefinition definition,
            AgentContext context,
            boolean resumedAfterApproval
    ) {
        if (!isAgentMode(context) || isDryRun(context) || resumedAfterApproval) {
            return Optional.empty();
        }
        if (definition == null || !requiresControlledExecution(definition)) {
            return Optional.empty();
        }
        return Optional.of("Агент '" + agentName + "' требует подтверждения или режима dryRun перед выполнением в агентском режиме чата.");
    }

    public boolean requiresControlledExecution(AgentDefinition definition) {
        if (definition == null) {
            return false;
        }
        AgentPolicy policy = definition.policy();
        return definition.requiresApproval()
                || policy.requiresApproval()
                || !policy.writeScopes().isEmpty()
                || !policy.externalIntegrations().isEmpty()
                || hasWritePermissionHint(policy.permissions())
                || hasWritePermissionHint(definition.permissions());
    }

    public boolean isAgentMode(AgentContext context) {
        if (context == null || context.payload() == null) {
            return false;
        }
        Object mode = context.payload().get("mode");
        return mode != null && AGENT_MODE.equalsIgnoreCase(String.valueOf(mode));
    }

    private boolean isDryRun(AgentContext context) {
        if (context == null || context.payload() == null) {
            return false;
        }
        Object dryRun = context.payload().get("dryRun");
        return dryRun instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(dryRun));
    }

    private boolean hasWritePermissionHint(Iterable<String> permissions) {
        for (String permission : permissions) {
            String normalized = permission == null ? "" : permission.toUpperCase(Locale.ROOT);
            for (String hint : WRITE_PERMISSION_HINTS) {
                if (normalized.contains(hint)) {
                    return true;
                }
            }
        }
        return false;
    }
}
